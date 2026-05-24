package org.dromara.train.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.Java2DFrameConverter;
import org.dromara.train.domain.dto.VideoFrameConfig;
import org.dromara.train.domain.dto.VideoFrameProgress;
import org.dromara.train.domain.dto.VideoFrameResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * 视频抽帧服务
 *
 * @author hetu
 */
@Slf4j
@Service
public class VideoFrameService {

    private final ProgressTrackerService progressTrackerService;
    private final TaskStatusManager taskStatusManager;
    private final java.util.concurrent.Executor videoFrameTaskExecutor;

    public VideoFrameService(ProgressTrackerService progressTrackerService, TaskStatusManager taskStatusManager, java.util.concurrent.Executor videoFrameTaskExecutor) {
        this.progressTrackerService = progressTrackerService;
        this.taskStatusManager = taskStatusManager;
        this.videoFrameTaskExecutor = videoFrameTaskExecutor;
    }

    /**
     * 读取文件夹内所有视频文件
     *
     * @param folderPath 文件夹路径
     * @return 视频文件列表-
     */
    public List<String> listVideoFiles(String folderPath) {
        List<String> videoFiles = new ArrayList<>();
        File folder = new File(folderPath);

        if (!folder.exists() || !folder.isDirectory()) {
            throw new IllegalArgumentException("文件夹不存在或不是有效目录: " + folderPath);
        }

        try (Stream<Path> paths = Files.walk(Paths.get(folderPath))) {
            paths.filter(Files::isRegularFile)
                .filter(path -> {
                    String fileName = path.toString().toLowerCase();
                    return fileName.endsWith(".mp4") || fileName.endsWith(".avi") ||
                           fileName.endsWith(".mov") || fileName.endsWith(".flv") ||
                           fileName.endsWith(".wmv") || fileName.endsWith(".mkv");
                })
                .forEach(path -> videoFiles.add(path.toString()));
        } catch (IOException e) {
            log.error("读取文件夹失败: {}", folderPath, e);
            throw new RuntimeException("读取文件夹失败: " + e.getMessage());
        }

        log.info("在文件夹 {} 中找到 {} 个视频文件", folderPath, videoFiles.size());
        return videoFiles;
    }

    /**
     * 对单个视频进行抽帧(支持多个时间段)
     *
     * @param config 视频配置
     * @return 抽帧结果
     */
    public VideoFrameResponse extractFrames(VideoFrameConfig config) {
        long startTime = System.currentTimeMillis();
        VideoFrameResponse response = VideoFrameResponse.builder()
            .videoPath(config.getVideoPath())
            .savePath(config.getSavePath())
            .build();

        try {
            // 验证并排序时间段
            validateAndSortTimeSegments(config);
        } catch (IllegalArgumentException e) {
            log.error("时间段验证失败: {}", e.getMessage());
            response.setStatus("failed");
            response.setErrorMessage(e.getMessage());
            response.setProcessingTime(System.currentTimeMillis() - startTime);
            return response;
        }

        FFmpegFrameGrabber grabber = null;
        Java2DFrameConverter converter = new Java2DFrameConverter();

        try {
            // 验证视频文件是否存在
            File videoFile = new File(config.getVideoPath());
            if (!videoFile.exists()) {
                throw new IllegalArgumentException("视频文件不存在: " + config.getVideoPath());
            }

            // 根据视频文件名创建子目录
            String videoFileName = videoFile.getName();
            String videoNameWithoutExt = videoFileName.substring(0, videoFileName.lastIndexOf('.'));

            // 创建保存目录: savePath/videoName/
            File saveDir = new File(config.getSavePath(), videoNameWithoutExt);
            if (!saveDir.exists()) {
                saveDir.mkdirs();
            }

            String actualSavePath = saveDir.getAbsolutePath();

            // 初始化FFmpeg抓取器
            grabber = new FFmpegFrameGrabber(config.getVideoPath());
            grabber.start();

            // 获取视频信息
            double frameRate = grabber.getFrameRate();
            long lengthInTime = grabber.getLengthInTime();
            double duration = lengthInTime / 1000000.0;

            log.info("视频信息 - 路径: {}, 帧率: {}, 时长: {}秒, 时间段数量: {}",
                config.getVideoPath(), frameRate, duration, config.getTimeSegments().size());

            int totalFrameCount = 0;
            int segmentIndex = 0;

            // 处理每个时间段
            for (VideoFrameConfig.TimeSegment segment : config.getTimeSegments()) {
                segmentIndex++;

                // 验证时间参数
                if (segment.getStartTime() < 0 || segment.getEndTime() > duration ||
                    segment.getStartTime() >= segment.getEndTime()) {
                    log.warn("时间段 {} 参数无效: 开始时间={}, 结束时间={}, 视频时长={}",
                        segmentIndex, segment.getStartTime(), segment.getEndTime(), duration);
                    continue;
                }

                // 计算需要抽取的帧
                int startFrame = (int) (segment.getStartTime() * frameRate);
                int endFrame = (int) (segment.getEndTime() * frameRate);
                int frameInterval = (int) (frameRate / config.getFramesPerSecond());

                log.info("处理时间段 {}/{} - 开始帧: {}, 结束帧: {}, 帧间隔: {}",
                    segmentIndex, config.getTimeSegments().size(), startFrame, endFrame, frameInterval);

                // 跳转到开始帧
                grabber.setFrameNumber(startFrame);

                int segmentFrameCount = 0;
                Frame frame;

                // 逐帧读取并抽取
                while ((frame = grabber.grabImage()) != null) {
                    int currentFrame = grabber.getFrameNumber();

                    // 超过结束帧则停止
                    if (currentFrame > endFrame) {
                        break;
                    }

                    // 按照间隔抽取帧
                    if ((currentFrame - startFrame) % frameInterval == 0) {
                        BufferedImage bufferedImage = converter.convert(frame);
                        if (bufferedImage != null) {
                            // 生成图片文件名: 包含时间段标识和时间信息,确保唯一性
                            String segmentPrefix;
                            if (segment.getSegmentId() != null && !segment.getSegmentId().isEmpty()) {
                                // 使用自定义标识 + 时间段起止时间,确保唯一
                                segmentPrefix = String.format("%s_%.0f-%.0f",
                                    segment.getSegmentId(),
                                    segment.getStartTime(),
                                    segment.getEndTime());
                            } else {
                                // 自动生成: seg01_0-10
                                segmentPrefix = String.format("seg%02d_%.0f-%.0f",
                                    segmentIndex,
                                    segment.getStartTime(),
                                    segment.getEndTime());
                            }
                            String imageName = String.format("%s_frame_%06d.jpg", segmentPrefix, segmentFrameCount);
                            File outputFile = new File(saveDir, imageName);

                            // 保存图片
                            ImageIO.write(bufferedImage, "jpg", outputFile);
                            segmentFrameCount++;
                            totalFrameCount++;
                        }
                    }
                }

                log.info("时间段 {}/{} 完成 - 抽取帧数: {}", segmentIndex, config.getTimeSegments().size(), segmentFrameCount);
            }

            long processingTime = System.currentTimeMillis() - startTime;

            response.setFrameCount(totalFrameCount);
            response.setSavePath(actualSavePath);
            response.setStatus("success");
            response.setProcessingTime(processingTime);

            log.info("视频抽帧完成 - 视频: {}, 总抽取帧数: {}, 保存路径: {}, 耗时: {}ms",
                config.getVideoPath(), totalFrameCount, actualSavePath, processingTime);

        } catch (Exception e) {
            log.error("视频抽帧失败: {}", config.getVideoPath(), e);
            response.setStatus("failed");
            response.setErrorMessage(e.getMessage());
            response.setProcessingTime(System.currentTimeMillis() - startTime);
        } finally {
            // 释放资源
            if (grabber != null) {
                try {
                    grabber.stop();
                    grabber.close();
                } catch (Exception e) {
                    log.error("关闭grabber失败", e);
                }
            }
            converter.close();
        }

        return response;
    }

    /**
     * 批量处理视频抽帧(异步,带进度推送)
     */
    public CompletableFuture<String> batchExtractFramesAsync(String videoFolder, List<VideoFrameConfig> configs) {
        String taskId = UUID.randomUUID().toString();

        // 1. 立即在内存中创建任务状态
        taskStatusManager.createTask(taskId);
        log.info("任务已提交: {}, 视频数量: {}", taskId, configs.size());

        // 2. 将耗时任务提交到线程池，不阻塞当前线程返回
        CompletableFuture.runAsync(() -> {
            executeBatchExtraction(taskId, videoFolder, configs);
        }, videoFrameTaskExecutor);

        // 3. 立即返回 taskId
        return CompletableFuture.completedFuture(taskId);
    }

    /**
     * 实际执行批量抽帧的逻辑（在后台线程运行）
     */
    private void executeBatchExtraction(String taskId, String videoFolder, List<VideoFrameConfig> configs) {
        long taskStartTime = System.currentTimeMillis();

        try {
            int totalCount = configs.size();

            // 发送开始消息
            sendProgress(taskId, VideoFrameProgress.builder()
                .taskId(taskId)
                .currentIndex(0)
                .totalCount(totalCount)
                .progressPercent(0.0)
                .status("processing")
                .message("任务已启动，正在排队处理...")
                .elapsedTime(0L)
                .build());

            // 为每个配置执行抽帧
            for (int i = 0; i < configs.size(); i++) {
                VideoFrameConfig config = configs.get(i);
                long videoStartTime = System.currentTimeMillis();

                try {
                    // 发送当前视频开始处理的消息
                    sendProgress(taskId, VideoFrameProgress.builder()
                        .taskId(taskId)
                        .videoPath(config.getVideoPath())
                        .currentIndex(i + 1)
                        .totalCount(totalCount)
                        .currentFrameCount(0)
                        .expectedFrameCount(calculateExpectedFrames(config))
                        .progressPercent((double) i / totalCount * 100)
                        .status("processing")
                        .message(String.format("正在处理 %d/%d: %s", i + 1, totalCount,
                            new File(config.getVideoPath()).getName()))
                        .elapsedTime(System.currentTimeMillis() - taskStartTime)
                        .build());

                    // 执行抽帧(带进度回调)
                    VideoFrameResponse result = extractFramesWithProgress(taskId, config, i + 1, totalCount, taskStartTime);

                    // 发送完成消息
                    sendProgress(taskId, VideoFrameProgress.builder()
                        .taskId(taskId)
                        .videoPath(config.getVideoPath())
                        .currentIndex(i + 1)
                        .totalCount(totalCount)
                        .currentFrameCount(result.getFrameCount())
                        .expectedFrameCount(calculateExpectedFrames(config))
                        .progressPercent((double) (i + 1) / totalCount * 100)
                        .status("success")
                        .message(String.format("完成 %d/%d", i + 1, totalCount))
                        .savePath(result.getSavePath())
                        .elapsedTime(System.currentTimeMillis() - taskStartTime)
                        .build());

                } catch (Exception e) {
                    log.error("处理视频配置失败: {}", config.getVideoPath(), e);

                    // 发送错误消息
                    sendProgress(taskId, VideoFrameProgress.builder()
                        .taskId(taskId)
                        .videoPath(config.getVideoPath())
                        .currentIndex(i + 1)
                        .totalCount(totalCount)
                        .progressPercent((double) (i + 1) / totalCount * 100)
                        .status("failed")
                        .message(String.format("失败 %d/%d", i + 1, totalCount))
                        .errorMessage(e.getMessage())
                        .elapsedTime(System.currentTimeMillis() - taskStartTime)
                        .build());
                }
            }

            // 发送任务完成消息
            taskStatusManager.completeTask(taskId);
            sendProgress(taskId, VideoFrameProgress.builder()
                .taskId(taskId)
                .currentIndex(totalCount)
                .totalCount(totalCount)
                .progressPercent(100.0)
                .status("completed")
                .message("所有视频处理完成")
                .elapsedTime(System.currentTimeMillis() - taskStartTime)
                .build());

            log.info("异步批量抽帧任务完成: {}, 耗时: {}ms", taskId, System.currentTimeMillis() - taskStartTime);

        } catch (Exception e) {
            log.error("异步批量抽帧任务失败: {}", taskId, e);
            sendProgress(taskId, VideoFrameProgress.builder()
                .taskId(taskId)
                .status("error")
                .message("任务执行失败")
                .errorMessage(e.getMessage())
                .elapsedTime(System.currentTimeMillis() - taskStartTime)
                .build());
        }
    }

    /**
     * 计算预期抽取的帧数(支持多个时间段)
     */
    private int calculateExpectedFrames(VideoFrameConfig config) {
        int totalFrames = 0;
        for (VideoFrameConfig.TimeSegment segment : config.getTimeSegments()) {
            double duration = segment.getEndTime() - segment.getStartTime();
            totalFrames += (int) (duration * config.getFramesPerSecond());
        }
        return totalFrames;
    }

    /**
     * 验证并排序时间段
     * 1. 校验开始时间小于结束时间
     * 2. 校验时间段不重叠
     * 3. 如果顺序不正确，先排序后执行
     *
     * @param config 视频配置
     * @throws IllegalArgumentException 如果时间段配置无效
     */
    private void validateAndSortTimeSegments(VideoFrameConfig config) {
        List<VideoFrameConfig.TimeSegment> segments = config.getTimeSegments();
        
        if (segments == null || segments.isEmpty()) {
            throw new IllegalArgumentException("时间段列表不能为空");
        }

        // 1. 校验每个时间段的开始时间小于结束时间
        for (int i = 0; i < segments.size(); i++) {
            VideoFrameConfig.TimeSegment segment = segments.get(i);
            if (segment.getStartTime() == null || segment.getEndTime() == null) {
                throw new IllegalArgumentException(String.format(
                    "时间段 %d 的开始时间或结束时间为空", i + 1));
            }
            if (segment.getStartTime() < 0) {
                throw new IllegalArgumentException(String.format(
                    "时间段 %d 的开始时间不能为负数: %.2f秒", i + 1, segment.getStartTime()));
            }
            if (segment.getEndTime() <= segment.getStartTime()) {
                throw new IllegalArgumentException(String.format(
                    "时间段 %d 的结束时间必须大于开始时间: 开始=%.2f秒, 结束=%.2f秒",
                    i + 1, segment.getStartTime(), segment.getEndTime()));
            }
        }

        // 2. 按开始时间排序（如果顺序不正确）
        boolean needSort = false;
        for (int i = 1; i < segments.size(); i++) {
            if (segments.get(i).getStartTime() < segments.get(i - 1).getStartTime()) {
                needSort = true;
                break;
            }
        }

        if (needSort) {
            log.info("时间段顺序不正确，将进行排序");
            segments.sort((s1, s2) -> Double.compare(s1.getStartTime(), s2.getStartTime()));
            log.info("时间段排序完成");
        }

        // 3. 校验时间段不重叠
        for (int i = 1; i < segments.size(); i++) {
            VideoFrameConfig.TimeSegment prevSegment = segments.get(i - 1);
            VideoFrameConfig.TimeSegment currentSegment = segments.get(i);
            
            if (currentSegment.getStartTime() < prevSegment.getEndTime()) {
                throw new IllegalArgumentException(String.format(
                    "时间段 %d 与时间段 %d 重叠: 时间段%d [%.2f-%.2f] 与 时间段%d [%.2f-%.2f]",
                    i + 1, i, i, prevSegment.getStartTime(), prevSegment.getEndTime(),
                    i + 1, currentSegment.getStartTime(), currentSegment.getEndTime()));
            }
        }

        log.info("时间段验证通过，共 {} 个时间段", segments.size());
    }

    /**
     * 发送进度更新（委托给状态管理器）
     */
    private void sendProgress(String taskId, VideoFrameProgress progress) {
        taskStatusManager.updateProgress(taskId, progress);
    }

    /**
     * 对单个视频进行抽帧(带进度推送,支持多个时间段)
     */
    private VideoFrameResponse extractFramesWithProgress(String taskId, VideoFrameConfig config,
                                                          int currentIndex, int totalCount, long taskStartTime) {
        long startTime = System.currentTimeMillis();
        VideoFrameResponse response = VideoFrameResponse.builder()
            .videoPath(config.getVideoPath())
            .savePath(config.getSavePath())
            .build();

        try {
            // 验证并排序时间段
            validateAndSortTimeSegments(config);
        } catch (IllegalArgumentException e) {
            log.error("时间段验证失败: {}", e.getMessage());
            response.setStatus("failed");
            response.setErrorMessage(e.getMessage());
            response.setProcessingTime(System.currentTimeMillis() - startTime);
            return response;
        }

        FFmpegFrameGrabber grabber = null;
        Java2DFrameConverter converter = new Java2DFrameConverter();

        try {
            // 验证视频文件是否存在
            File videoFile = new File(config.getVideoPath());
            if (!videoFile.exists()) {
                throw new IllegalArgumentException("视频文件不存在: " + config.getVideoPath());
            }

            // 根据视频文件名创建子目录
            String videoFileName = videoFile.getName();
            String videoNameWithoutExt = videoFileName.substring(0, videoFileName.lastIndexOf('.'));

            File saveDir = new File(config.getSavePath(), videoNameWithoutExt);
            if (!saveDir.exists()) {
                saveDir.mkdirs();
            }

            String actualSavePath = saveDir.getAbsolutePath();

            // 初始化FFmpeg抓取器
            grabber = new FFmpegFrameGrabber(config.getVideoPath());
            grabber.start();

            // 获取视频信息
            double frameRate = grabber.getFrameRate();
            long lengthInTime = grabber.getLengthInTime();
            double duration = lengthInTime / 1000000.0;

            log.info("视频信息 - 路径: {}, 帧率: {}, 时长: {}秒, 时间段数量: {}",
                config.getVideoPath(), frameRate, duration, config.getTimeSegments().size());

            int totalFrameCount = 0;
            int segmentIndex = 0;

            // 处理每个时间段
            for (VideoFrameConfig.TimeSegment segment : config.getTimeSegments()) {
                segmentIndex++;

                // 验证时间参数
                if (segment.getStartTime() < 0 || segment.getEndTime() > duration ||
                    segment.getStartTime() >= segment.getEndTime()) {
                    log.warn("时间段 {} 参数无效", segmentIndex);
                    continue;
                }

                // 计算需要抽取的帧
                int startFrame = (int) (segment.getStartTime() * frameRate);
                int endFrame = (int) (segment.getEndTime() * frameRate);
                int frameInterval = (int) (frameRate / config.getFramesPerSecond());

                log.info("处理时间段 {}/{}", segmentIndex, config.getTimeSegments().size());

                // 跳转到开始帧
                grabber.setFrameNumber(startFrame);

                int segmentFrameCount = 0;
                Frame frame;

                // 逐帧读取并抽取
                while ((frame = grabber.grabImage()) != null) {
                    int currentFrame = grabber.getFrameNumber();

                    if (currentFrame > endFrame) {
                        break;
                    }

                    if ((currentFrame - startFrame) % frameInterval == 0) {
                        BufferedImage bufferedImage = converter.convert(frame);
                        if (bufferedImage != null) {
                            // 生成图片文件名: 包含时间段标识和时间信息,确保唯一性
                            String segmentPrefix;
                            if (segment.getSegmentId() != null && !segment.getSegmentId().isEmpty()) {
                                // 使用自定义标识 + 时间段起止时间,确保唯一
                                segmentPrefix = String.format("%s_%.0f-%.0f",
                                    segment.getSegmentId(),
                                    segment.getStartTime(),
                                    segment.getEndTime());
                            } else {
                                // 自动生成: seg01_0-10
                                segmentPrefix = String.format("seg%02d_%.0f-%.0f",
                                    segmentIndex,
                                    segment.getStartTime(),
                                    segment.getEndTime());
                            }
                            String imageName = String.format("%s_frame_%06d.jpg", segmentPrefix, segmentFrameCount);
                            File outputFile = new File(saveDir, imageName);
                            ImageIO.write(bufferedImage, "jpg", outputFile);
                            segmentFrameCount++;
                            totalFrameCount++;

                            // 每抽取10帧发送一次进度
                            if (totalFrameCount % 10 == 0) {
                                sendProgress(taskId, VideoFrameProgress.builder()
                                    .taskId(taskId)
                                    .videoPath(config.getVideoPath())
                                    .currentIndex(currentIndex)
                                    .totalCount(totalCount)
                                    .currentFrameCount(totalFrameCount)
                                    .expectedFrameCount(calculateExpectedFrames(config))
                                    .progressPercent((double) (currentIndex - 1) / totalCount * 100 +
                                        (double) totalFrameCount / calculateExpectedFrames(config) / totalCount * 100)
                                    .status("processing")
                                    .message(String.format("已抽取 %d 帧 (时间段 %d/%d)", totalFrameCount, segmentIndex, config.getTimeSegments().size()))
                                    .elapsedTime(System.currentTimeMillis() - taskStartTime)
                                    .build());
                            }
                        }
                    }
                }

                log.info("时间段 {}/{} 完成 - 抽取帧数: {}", segmentIndex, config.getTimeSegments().size(), segmentFrameCount);
            }

            long processingTime = System.currentTimeMillis() - startTime;

            response.setFrameCount(totalFrameCount);
            response.setSavePath(actualSavePath);
            response.setStatus("success");
            response.setProcessingTime(processingTime);

            log.info("视频抽帧完成 - 视频: {}, 总抽取帧数: {}, 保存路径: {}, 耗时: {}ms",
                config.getVideoPath(), totalFrameCount, actualSavePath, processingTime);

        } catch (Exception e) {
            log.error("视频抽帧失败: {}", config.getVideoPath(), e);
            response.setStatus("failed");
            response.setErrorMessage(e.getMessage());
            response.setProcessingTime(System.currentTimeMillis() - startTime);
        } finally {
            if (grabber != null) {
                try {
                    grabber.stop();
                    grabber.close();
                } catch (Exception e) {
                    log.error("关闭grabber失败", e);
                }
            }
            converter.close();
        }

        return response;
    }

    /**
     * 批量处理视频抽帧(同步,不带进度)
     *
     * @param videoFolder 视频文件夹路径
     * @param configs     视频配置列表
     * @return 抽帧结果列表
     */
    public List<VideoFrameResponse> batchExtractFrames(String videoFolder, List<VideoFrameConfig> configs) {
        List<VideoFrameResponse> results = new ArrayList<>();

        // 读取文件夹内所有视频文件
        List<String> videoFiles = listVideoFiles(videoFolder);

        if (videoFiles.isEmpty()) {
            log.warn("文件夹内未找到视频文件: {}", videoFolder);
            return results;
        }

        // 为每个配置执行抽帧
        for (VideoFrameConfig config : configs) {
            try {
                VideoFrameResponse result = extractFrames(config);
                results.add(result);
            } catch (Exception e) {
                log.error("处理视频配置失败: {}", config.getVideoPath(), e);
                results.add(VideoFrameResponse.builder()
                    .videoPath(config.getVideoPath())
                    .savePath(config.getSavePath())
                    .status("failed")
                    .errorMessage(e.getMessage())
                    .build());
            }
        }

        log.info("批量抽帧完成, 共处理 {} 个视频", results.size());
        return results;
    }
}
