package org.dromara.ai.service.impl;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Java2DFrameConverter;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_videoio.VideoCapture;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.MinioStorage;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.domain.vo.VideoProcessingTaskVo;
import org.dromara.ai.enumeration.BatchTaskStatus;
import org.dromara.ai.enumeration.ImageTaskStatus;
import org.dromara.ai.event.AiImageNotificationMessage;
import org.dromara.ai.event.AiVideoNotificationMessage;
import org.dromara.ai.onnx.OnnxInferenceEngine;
import org.dromara.ai.opencv.OpenCVDrawer;
import org.dromara.ai.plugin.PluginManager;
import org.dromara.ai.runtime.FrameAggregator;
import org.dromara.ai.runtime.FrameBytes;
import org.dromara.ai.runtime.FrameResult;
import org.dromara.ai.runtime.VideoInferenceTask;
import org.dromara.ai.runtime.VideoPipelineOrchestrator;
import org.dromara.ai.service.*;
import org.dromara.ai.util.MinioUrlParserUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.m7s.service.M7sStreamService;
import org.dromara.common.oss.constant.InferenceConstant;
import org.dromara.common.redis.utils.RedisUtils;
import org.redisson.api.RBlockingQueue;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * AlgorithmServiceImpl
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlgorithmServiceImpl implements IAlgorithmService {

    private final OnnxInferenceEngine onnxInferenceEngine;
    private final ICameraService cameraService;
    private final IMinioService minioService;
    private final ISceneService sceneService;
    private final IModelVersionService modelVersionService;
    private final ILabelService labelService;
    private final IServerService serverService;
    private final M7sStreamService m7sStreamService;
    private final IChannelService channelService;
    private final PluginManager pluginManager;
    private final IVideoProcessingTaskService videoProcessingTaskService;
    private final IBatchStaticAnalysisService batchStaticAnalysisService;

    // 组件
    private FrameAggregator frameAggregator;
    private VideoPipelineOrchestrator pipelineOrchestrator;

    @Value("${algorithm.live-enable:false}")
    private Boolean liveEnable;

    @Value("${algorithm.batch-analysts:5}")
    private int batchAnalysts; // 并发分析线程数

    @Value("${algorithm.runtime.idle-stop.enabled:true}")
    private boolean idleStopEnabled;

    @Value("${algorithm.runtime.idle-stop.timeout-ms:300000}")
    private long idleStopTimeoutMs;

    @Value("${algorithm.runtime.idle-stop.check-interval-ms:30000}")
    private long idleStopCheckIntervalMs;

    // 源流URL失效（连续打开/重连失败）自动停止
    @Value("${algorithm.runtime.idle-stop.open-fail.enabled:true}")
    private boolean openFailStopEnabled;

    @Value("${algorithm.runtime.idle-stop.open-fail.max-failures:5}")
    private int openFailMaxFailures;

    @Value("${algorithm.runtime.idle-stop.open-fail.check-interval-ms:2000}")
    private long openFailCheckIntervalMs;

    @Value("${algorithm.runtime.notify.redis.image-queue-key}")
    private String imageQueueKey;

    @Value("${algorithm.runtime.notify.redis.video-queue-key}")
    private String videoQueueKey;

    @Value("${algorithm.runtime.sample.interval-frames:6}")
    private int sampleIntervalFrames;


    // 任务管理
    private final Map<Long, VideoInferenceTask> inferenceTasks = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        // 初始化组件
        this.frameAggregator = new FrameAggregator(
            sceneService, pluginManager,
            modelVersionService, labelService, serverService, onnxInferenceEngine);

        this.pipelineOrchestrator = new VideoPipelineOrchestrator(cameraService, frameAggregator);
        log.info("AlgorithmService初始化完成");
    }

    @Override
    public void processVideoStream(Long taskId, String cameraId, String videoStreamUrl) {
        log.info("开始视频处理: {}, 相机ID: {}", videoStreamUrl, cameraId);

        try {
            // 若存在旧任务，先完整停止
            if (inferenceTasks.containsKey(taskId)) {
                log.warn("旧任务存在，先停止: taskId={}", taskId);
                stopProcessVideo(taskId);
            }

            // 创建新任务
            boolean isBoundToChannel = Boolean.TRUE.equals(liveEnable) && channelService.isCameraBoundToChannel(cameraId);
            VideoInferenceTask task = createVideoInferenceTask(taskId, cameraId, isBoundToChannel);

            // 启动三阶段流水线
            startVideoPipeline(task, videoStreamUrl);
            log.info("视频处理任务启动成功: taskId={}, cameraId={}", taskId, cameraId);

        } catch (Exception e) {
            log.error("processVideo 出错: taskId={}", taskId, e);
            stopProcessVideo(taskId);
            throw new RuntimeException("视频处理启动失败: " + e.getMessage(), e);
        }
    }

    @Override
    public void stopProcessVideo(Long taskId) {
        log.info("停止视频处理: taskId={}", taskId);

        VideoInferenceTask task = inferenceTasks.remove(taskId);
        if (task == null) {
            log.warn("未找到要停止的任务: taskId={}", taskId);
            return;
        }

        try {
            // 停止帧聚合器/流水线内部资源
            if (frameAggregator != null) {
                frameAggregator.cancelTask(taskId);
            }
            if (pipelineOrchestrator != null) {
                pipelineOrchestrator.cleanup(task);
            }

            // 清理Redis中该任务的缓存
            cleanupTaskRedisKeys(taskId);

        } catch (Exception e) {
            log.warn("停止流水线组件时发生异常: taskId={}", taskId, e);
        } finally {
            // 停止GPU任务（线程池/队列/推流线程等）
            try {
                task.stop();
            } catch (Exception e) {
                log.warn("停止任务失败: taskId={}", taskId, e);
            }
        }

        log.info("视频处理任务已停止: taskId={}", taskId);
    }

    /**
     * 清理Redis中该任务的缓存
     */
    private void cleanupTaskRedisKeys(Long taskId) {
        try {
            String pattern = String.format("frame:%d:*", taskId);
            Collection<String> keys = RedisUtils.keys(pattern);
            if (keys != null && !keys.isEmpty()) {
                RedisUtils.deleteObject(keys);
                log.debug("清理Redis缓存: taskId={}, 清理数量={}", taskId, keys.size());
            }
        } catch (Exception e) {
            log.warn("清理Redis缓存失败: taskId={}", taskId, e);
        }
    }

    @Override
    public void changePushByTask(Long vTaskId, boolean push) {
        VideoInferenceTask task = inferenceTasks.get(vTaskId);
        if (task == null) {
            log.warn("任务不存在: {}", vTaskId);
            return;
        }

        if (push) {
            startPushByTask(vTaskId);
        } else {
            stopPushByTask(vTaskId);
        }
    }

    @Override
    public int processImage(CameraVo camera, ImageProcessingTask task, byte[] jpegBytes) {
        try {
            log.info("开始处理图片: taskId={}, cameraId={}", task.getTaskId(), task.getCameraId());

            // 使用帧聚合器做推理（统一走 onnx/grpc + 多场景聚合逻辑）
            FrameBytes frame = new FrameBytes(1, jpegBytes);
            FrameResult frameResult = frameAggregator.processFrame(camera, task.getTaskId(), frame)
                .get(30, TimeUnit.SECONDS);

            if (frameResult == null || frameResult.getAnalysisResult() == null) {
                log.warn("图片处理结果为空: taskId={}", task.getTaskId());
                return 0;
            }

            AnalysisResultVo analysisResult = frameResult.getAnalysisResult();
            if (analysisResult == null) {
                log.warn("图片处理结果为空: taskId={}", task.getTaskId());
                return 0;
            }

            // 没有任何可视化元素就不生成溯源图
            boolean hasBoxes = analysisResult.getBoxes() != null && !analysisResult.getBoxes().isEmpty();
            boolean hasPolys = analysisResult.getPolys() != null && !analysisResult.getPolys().isEmpty();
            boolean hasMask = analysisResult.getMaskArea() != null;
            if (!hasBoxes && !hasPolys && !hasMask) {
                log.info("图片无目标/无可视化元素: taskId={}", task.getTaskId());
                return 0;
            }

            analysisResult.setCameraId(task.getCameraId());

            // 绘制：OpenCV 画框 + AWT 画中文（OpenCVDrawer 内部实现）
            Mat srcMat = null;
            try {
                FrameBytes outFrame = frameResult.getFrameBytes();
                if (outFrame != null) {
                    srcMat = outFrame.getMat();
                }
                if (srcMat == null) {
                    srcMat = frame.getMat();
                }
                if (srcMat == null || srcMat.isNull() || srcMat.empty()) {
                    srcMat = OpenCVDrawer.jpegBytesToMat(jpegBytes);
                }

                Mat drawMat = srcMat.clone();
                try {
                    drawForImage(camera, analysisResult, drawMat);
                    byte[] traceabilityJpeg = OpenCVDrawer.matToJpegBytes(drawMat);

//                    String traceId = StringUtils.isNotBlank(analysisResult.getTraceId()) ? analysisResult.getTraceId() : String.valueOf(task.getTaskId());
                    String frameId = StringUtils.isNotBlank(analysisResult.getFrameId()) ? analysisResult.getFrameId() : "1";

//                    String processedFileName = traceId + "_" + frameId + "_traceability.jpg";
//                    String traceabilityImageUrl = uploadJpegToMinio(
//                        InferenceConstant.TRACEABILITY_MINIO_KEY,
//                        traceabilityJpeg,
//                        camera.getCameraId(),
//                        "images",
//                        processedFileName);

//                    // 发布事件（下游可通过 traceabilityUrl 展示溯源图）
//                    SpringUtils.context().publishEvent(new AiImageNotificationEvent(
//                        camera.getCameraId(),
//                        task.getTaskId(),
//                        analysisResult,
//                        jpegBytes,
//                        task.getLocalImageUrl(),
//                        task.getComparisonLocalImageUrl(),
//                        traceabilityImageUrl));

                    AiImageNotificationMessage msg = new AiImageNotificationMessage(
                        camera.getCameraId(), task.getTaskId(), analysisResult,
                        jpegBytes, traceabilityJpeg, Integer.parseInt(frameId)
                    );

                    String payload = JsonUtils.toJsonString(msg);
                    RBlockingQueue<String> q = RedisUtils.getClient().getBlockingQueue(imageQueueKey);
                    q.offer(payload);

                    log.info("图像告警消息入队成功: taskId={}, frameId={}, queueKey={}", task.getTaskId(), frameId, imageQueueKey);

                } finally {
                    try {
                        drawMat.release();
                    } catch (Throwable ignore) {
                    }
                }

            } finally {
                // srcMat 可能来自 frameBytes 缓存，通常不建议在这里 release；仅在我们自行解码创建时由上游/GC处理即可。
            }

        } catch (Exception e) {
            log.error("图片处理失败: taskId={}", task.getTaskId(), e);
            throw new RuntimeException("图片处理失败: " + e.getMessage(), e);
        }
        return 1;
    }

    @Override
    public AnalysisResultVo doProcessImageForPlugin(CameraVo camera, Long taskId, FrameBytes frameBytes, Mat mat, Long sceneId) {
        log.info("处理插件图片: taskId={}, sceneId={}", taskId, sceneId);

        Set<Long> modelVersionIds = sceneService.getModelVersionIdsBySceneIds(Collections.singletonList(sceneId));
        if (modelVersionIds == null || modelVersionIds.isEmpty()) {
            log.warn("场景未找到可用模型: sceneId={}", sceneId);
            return new AnalysisResultVo();
        }

        // 处理服务场景
        SceneVo scene = sceneService.queryById(sceneId);
        if (scene == null) {
            log.error("场景不存在: sceneId={}", sceneId);
            return new AnalysisResultVo();
        }

        return frameAggregator.processServiceScene(camera, taskId, frameBytes, scene, mat);
    }

    @Override
    public void processComparisonImage(CameraVo camera, ImageProcessingTask task,
                                       byte[] originalImageBytes, byte[] comparisonImageBytes) {
        try {
            log.info("开始处理对比图像: taskId={}, cameraId={}", task.getTaskId(), task.getCameraId());

            // 目前对比任务：以“对比图”作为推理与可视化目标图（原图用于溯源/留存）
            FrameBytes frame = new FrameBytes(1, comparisonImageBytes);
            FrameResult frameResult = frameAggregator.processFrame(camera, task.getTaskId(), frame)
                .get(30, TimeUnit.SECONDS);

            if (frameResult == null || frameResult.getAnalysisResult() == null) {
                log.warn("对比图像处理结果为空: taskId={}", task.getTaskId());
                return;
            }

            AnalysisResultVo resp = frameResult.getAnalysisResult();
            boolean hasBoxes = resp.getBoxes() != null && !resp.getBoxes().isEmpty();
            boolean hasPolys = resp.getPolys() != null && !resp.getPolys().isEmpty();
            boolean hasMask = resp.getMaskArea() != null;

            if (!hasBoxes && !hasPolys && !hasMask) {
                log.info("对比图无目标/无可视化元素: taskId={}", task.getTaskId());
                return;
            }

            resp.setCameraId(task.getCameraId());

            Mat srcMat = null;
            try {
                FrameBytes outFrame = frameResult.getFrameBytes();
                if (outFrame != null) {
                    srcMat = outFrame.getMat();
                }
                if (srcMat == null) {
                    srcMat = frame.getMat();
                }
                if (srcMat == null || srcMat.isNull() || srcMat.empty()) {
                    srcMat = OpenCVDrawer.jpegBytesToMat(comparisonImageBytes);
                }

                Mat drawMat = srcMat.clone();
                try {
                    // 对比任务默认也绘制多边形（若存在），mask 按相机配置
                    drawForImage(camera, resp, drawMat);
                    byte[] traceabilityJpeg = OpenCVDrawer.matToJpegBytes(drawMat);

//                    String traceId = StringUtils.isNotBlank(resp.getTraceId()) ? resp.getTraceId() : String.valueOf(task.getTaskId());
                    String frameId = StringUtils.isNotBlank(resp.getFrameId()) ? resp.getFrameId() : "1";

//                    String processedFileName = traceId + "_" + frameId + "_traceability.jpg";
//                    String traceabilityImageUrl = uploadJpegToMinio(
//                        InferenceConstant.TRACEABILITY_MINIO_KEY,
//                        traceabilityJpeg,
//                        camera.getCameraId(),
//                        "images",
//                        processedFileName);


                    AiImageNotificationMessage msg = new AiImageNotificationMessage(
                        camera.getCameraId(), task.getTaskId(), resp,
                        originalImageBytes, traceabilityJpeg, Integer.parseInt(frameId)
                    );

                    String payload = JsonUtils.toJsonString(msg);
                    RBlockingQueue<String> q = RedisUtils.getClient().getBlockingQueue(imageQueueKey);
                    q.offer(payload);

                    log.info("图像对比告警消息入队成功: taskId={}, frameId={}, queueKey={}", task.getTaskId(), frameId, imageQueueKey);

                } finally {
                    try {
                        drawMat.release();
                    } catch (Throwable ignore) {
                    }
                }

            } finally {
                // 同上：srcMat 可能来自 frameBytes 缓存，通常不在这里 release
            }

        } catch (Exception e) {
            log.error("处理对比图像时发生未知错误: {}", e.getMessage(), e);
            throw new RuntimeException("处理对比图像时发生未知错误: " + e.getMessage(), e);
        }
    }


    @Async
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void processVideoFile(Long taskId, String cameraId, String videoFileUrl, Long batchTaskItemId) {
        log.info("开始处理视频文件：taskId={}, cameraId={}, videoFileUrl={}", taskId, cameraId, videoFileUrl);

        File videoFile = null;
        FFmpegFrameGrabber grabber = null;
        Java2DFrameConverter converter = null;

        try {
            // 下载视频文件到临时目录
            videoFile = minioService.downloadToTempFile(videoFileUrl, ".mp4");
            if (videoFile == null || !videoFile.exists()) {
                log.error("视频文件下载失败或不存在：taskId={}, videoFileUrl={}", taskId, videoFileUrl);
                return;
            }

            log.info("视频文件下载完成：{}, 大小：{} bytes", videoFile.getAbsolutePath(), videoFile.length());

            // 使用 FFmpegFrameGrabber 打开视频文件
            grabber = new FFmpegFrameGrabber(videoFile.getAbsolutePath());
            grabber.setFormat("mp4"); // 明确指定格式

            // 配置 FFmpeg 参数
            grabber.start();

            converter = new Java2DFrameConverter();

            // 获取视频信息
            int frameCount = grabber.getLengthInFrames();
            double fps = grabber.getFrameRate();
            int width = grabber.getImageWidth();
            int height = grabber.getImageHeight();

            log.info("视频信息：总帧数={}, FPS={}x{}, 时长约={}秒",
                frameCount, fps, width + "x" + height,
                fps > 0 ? frameCount / fps : 0);

            // 获取相机配置
            CameraVo camera = cameraService.getCameraById(cameraId);
            if (camera == null) {
                log.error("相机不存在：cameraId={}", cameraId);
                return;
            }

            // 创建任务（复用视频流任务结构）
            VideoInferenceTask task = createVideoInferenceTask(taskId, cameraId, false);

            // 计算抽帧间隔，使用配置文件中的采样间隔帧数
            int frameInterval = sampleIntervalFrames;
            log.info("抽帧间隔：每{}帧抽取 1 帧", frameInterval);

            int processedCount = 0;
            int frameNumber = 0;

            while (true) {
                // 读取帧（FFmpeg 返回的是 Frame 对象）
                org.bytedeco.javacv.Frame frame = grabber.grabImage();
                if (frame == null) {
                    log.info("视频读取结束：taskId={}, 总帧数={}, 处理帧数={}", taskId, frameCount, processedCount);
                    break;
                }

                // 检查任务是否被停止
                if (!task.isRunning()) {
                    log.info("任务已被停止：taskId={}", taskId);
                    break;
                }

                // 按间隔抽帧处理
                if (frameNumber % frameInterval == 0) {
                    try {
                        // 将 Frame 转换为 BufferedImage
                        java.awt.image.BufferedImage bufferedImage = converter.getBufferedImage(frame);

                        // 调试：读取原始像素数据
                        if (log.isDebugEnabled()) {
                            byte[] pixels = (byte[]) bufferedImage.getRaster().getDataElements(0, 0,
                                Math.min(10, bufferedImage.getWidth()),
                                Math.min(10, bufferedImage.getHeight()), null);
                            log.debug("左上角原始像素数据 [0-9]: B={}, G={}, R={}, B={}, G={}, R={}, B={}, G={}, R={}, B={}",
                                pixels[0] & 0xFF, pixels[1] & 0xFF, pixels[2] & 0xFF,
                                pixels[3] & 0xFF, pixels[4] & 0xFF, pixels[5] & 0xFF,
                                pixels[6] & 0xFF, pixels[7] & 0xFF, pixels[8] & 0xFF,
                                pixels[9] & 0xFF);
                        }

                        // 将 BufferedImage 转换为 JPEG 字节数组
                        byte[] jpegBytes;
                        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                            ImageIO.write(bufferedImage, "jpg", baos);
                            jpegBytes = baos.toByteArray();
                        }

                        if (jpegBytes != null && jpegBytes.length > 0) {
                            // 创建 FrameBytes 对象
                            FrameBytes frameBytes = new FrameBytes(frameNumber, jpegBytes);

                            // 如果需要 Mat 对象，可以从 BufferedImage 转换
                            frameBytes.setMat(OpenCVDrawer.bufferedImageToMat(bufferedImage));

                            // 使用帧聚合器处理（同步调用，等待推理完成）
                            try {
                                FrameResult frameResult = frameAggregator.processFrame(camera, taskId, frameBytes)
                                    .get(30, TimeUnit.SECONDS);

                                if (frameResult != null && frameResult.getAnalysisResult() != null) {
                                    AnalysisResultVo analysisResult = frameResult.getAnalysisResult();

                                    // 只有当有检测结果时才处理
                                    boolean hasBoxes = analysisResult.getBoxes() != null && !analysisResult.getBoxes().isEmpty();
                                    boolean hasPolys = analysisResult.getPolys() != null && !analysisResult.getPolys().isEmpty();
                                    boolean hasMask = analysisResult.getMaskArea() != null;

                                    if (hasBoxes || hasPolys || hasMask) {
                                        log.info("检测到目标：taskId={}, frame={}, boxes={}, polys={}, mask={}",
                                            taskId, frameNumber,
                                            analysisResult.getBoxes() != null ? analysisResult.getBoxes().size() : 0,
                                            analysisResult.getPolys() != null ? analysisResult.getPolys().size() : 0,
                                            hasMask ? "yes" : "no");

                                        analysisResult.setCameraId(cameraId);

                                        // 设置原图尺寸信息（用于坐标缩放计算）
                                        analysisResult.setOriginalWidth(bufferedImage.getWidth());
                                        analysisResult.setOriginalHeight(bufferedImage.getHeight());
                                        analysisResult.setScaleRatio(1.0); // 视频文件处理不需要缩放

                                        // 绘制结果
                                        Mat srcMat = null;
                                        try {
                                            // BufferedImage 转 Mat
                                            srcMat = OpenCVDrawer.bufferedImageToMat(bufferedImage);

                                            // 克隆 Mat 用于绘制
                                            Mat drawMat = srcMat.clone();
                                            try {
                                                // 在 Mat 上绘制
                                                drawForImage(camera, analysisResult, drawMat);

                                                // 直接使用 OpenCVDrawer.matToJpegBytes 转换（与 processImage 保持一致）
                                                byte[] traceabilityJpeg = OpenCVDrawer.matToJpegBytes(drawMat);

                                                // 构建消息并发送到队列
                                                AiVideoNotificationMessage msg = new AiVideoNotificationMessage(
                                                    cameraId,
                                                    taskId,
                                                    analysisResult,
                                                    jpegBytes,
                                                    traceabilityJpeg,
                                                    frameNumber
                                                );

                                                String payload = JsonUtils.toJsonString(msg);
                                                RBlockingQueue<String> q = RedisUtils.getClient().getBlockingQueue(videoQueueKey);
                                                q.offer(payload);

                                                log.debug("视频帧告警消息入队成功：taskId={}, frameId={}", taskId, frameNumber);

                                            } finally {
                                                if (drawMat != null) {
                                                    drawMat.release();
                                                }
                                            }

                                        } finally {
                                            if (srcMat != null) {
                                                srcMat.release();
                                            }
                                        }
                                    }
                                }

                                processedCount++;

                                // 每处理 100 帧记录一次日志
                                if (processedCount % 100 == 0) {
                                    log.info("视频处理进度：{}/{} ({}%)",
                                        processedCount, frameCount / frameInterval,
                                        (processedCount * 100.0) / (frameCount / frameInterval));
                                }

                            } catch (Exception e) {
                                log.error("处理视频帧失败：taskId={}, frame={}", taskId, frameNumber, e);
                            }
                        }
                    } catch (Exception e) {
                        log.error("转换视频帧为 JPEG 失败：taskId={}, frame={}", taskId, frameNumber, e);
                    }
                }

                frameNumber++;
            }

            log.info("视频文件处理完成：taskId={}, 总帧数={}, 处理帧数={}", taskId, frameCount, processedCount);

            // 处理任务删除
            videoProcessingTaskService.deleteTasksById(taskId);

            // 更新静态任务状态
            batchStaticAnalysisService.updateBatchItemStatus(batchTaskItemId, BatchTaskStatus.COMPLETED);

        } catch (Exception e) {
            log.error("处理视频文件失败：taskId={}", taskId, e);
            // 更新静态任务状态
            batchStaticAnalysisService.updateBatchItemStatus(batchTaskItemId, BatchTaskStatus.FAILED);
        } finally {
            // 释放 FFmpeg 资源
            if (grabber != null) {
                try {
                    grabber.stop();
                    grabber.release();
                    log.debug("FFmpeg grabber 已释放：taskId={}", taskId);
                } catch (Exception e) {
                    log.warn("释放 FFmpeg grabber 失败：{}", e.getMessage());
                }
            }

            // 关闭转换器
            if (converter != null) {
                try {
                    converter.close();
                } catch (Exception e) {
                    log.warn("关闭转换器失败：{}", e.getMessage());
                }
            }

            // 删除临时文件
            if (videoFile != null && videoFile.exists()) {
                try {
                    if (videoFile.delete()) {
                        log.debug("临时视频文件已删除：{}", videoFile.getAbsolutePath());
                    } else {
                        log.warn("临时视频文件删除失败：{}", videoFile.getAbsolutePath());
                    }
                } catch (Exception e) {
                    log.warn("删除临时视频文件失败：{}", e.getMessage());
                }
            }
        }
    }

    // --------------- 私有方法 ---------------

    /**
     * 创建视频分析任务
     */
    private VideoInferenceTask createVideoInferenceTask(Long taskId, String cameraId, boolean isBoundToChannel) {
        VideoInferenceTask task = new VideoInferenceTask(taskId, cameraId, isBoundToChannel, batchAnalysts);
        inferenceTasks.put(taskId, task);
        return task;
    }

    /**
     * 启动视频处理管道
     */
    private void startVideoPipeline(VideoInferenceTask task, String videoStreamUrl) {
        log.info("启动视频管道: taskId={}, cameraId={}, boundToChannel={}",
            task.getTaskId(), task.getCameraId(), task.isBoundToChannel());

        pipelineOrchestrator.startFrameDecoder(task, videoStreamUrl);
        pipelineOrchestrator.startFrameAnalyzer(task);

        // 源流长期无有效帧自动停止（默认5分钟）
        startIdleStopMonitor(task);

        if (task.isBoundToChannel()) {
            String pushUrl = getValidPushUrl(task.getCameraId());
            if (pushUrl != null) {
                task.getScheduledTaskExecutor().schedule(() -> {
                    log.info("延迟5秒后启动推流: taskId={}", task.getTaskId());
                    pipelineOrchestrator.startStreamPusher(task, pushUrl);
                }, 5, TimeUnit.SECONDS);
            }
        }
    }

    /**
     * 对比图像处理
     */
    private Map<String, Object> doComparisonProcess(CameraVo camera, String traceId,
                                                    byte[] originalImageBytes, byte[] comparisonImageBytes) {
        List<Long> sceneIdList = camera.getSceneIdList();

//        List<Ai.AnalysisResult> results = new ArrayList<>();
//
//        for (Long sceneId : sceneIdList) {
//            Set<Long> modelVersionIds = sceneService.getModelVersionIdsBySceneIds(Collections.singletonList(sceneId));
//            if (modelVersionIds == null || modelVersionIds.isEmpty()) {
//                log.error("场景：{} 未找到可用模型，请检查场景配置", sceneId);
//                continue;
//            }
//
//            List<Ai.AnalysisResult> respList = new ArrayList<>();
//
//            // 并行处理所有模型
//            List<CompletableFuture<Ai.AnalysisResult>> futures = modelVersionIds.stream()
//                .map(modelVersionId -> CompletableFuture.supplyAsync(() ->
//                    reqComparisonImageProcess(camera, traceId, originalImageBytes, comparisonImageBytes, modelVersionId)))
//                .collect(Collectors.toList());
//
//            // 等待所有模型完成
//            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
//
//            futures.forEach(future -> {
//                try {
//                    respList.add(future.get());
//                } catch (Exception e) {
//                    log.error("获取模型结果失败", e);
//                }
//            });
//
//            results.add(mergeDrawResultService.mergeImageResults(camera.getCameraId(), respList, sceneId).build());
//        }
//
//        if (results.isEmpty()) {
//            return null;
//        }
//
//        Ai.AnalysisResult.Builder originalResp = mergeDrawResultService.mergeImageResults(camera.getCameraId(), results);
//        AnalysisResultVo newResult = mergeDrawResultService.mergeImageResultsByServer(camera.getCameraId(), results);
//
//        Map<String, Object> map = new HashMap<>();
//        map.put("originalResp", originalResp.build());
//        map.put("newResult", newResult);

        Map<String, Object> map = new HashMap<>();
        map.put("originalResp", null);
        map.put("newResult", null);

        return map;
    }

//    /**
//     * 请求对比图像处理
//     */
//    private Ai.AnalysisResult reqComparisonImageProcess(CameraVo camera, String traceId,
//                                                        byte[] originalImageBytes, byte[] comparisonImageBytes,
//                                                        Long modelVersionId) {
//        String key = String.join(":", "comparison_image_process_analysis",
//            camera.getCameraId(), traceId, String.valueOf(modelVersionId));
//
//        // 缓存检查
//        if (RedisUtils.hasKey(key)) {
//            try {
//                String strResp = (String) RedisUtils.getCacheObject(key);
//                Ai.AnalysisResult.Builder builder = Ai.AnalysisResult.newBuilder();
//                JsonFormat.parser().ignoringUnknownFields().merge(strResp, builder);
//                return builder.build();
//            } catch (Exception e) {
//                log.warn("解析缓存结果失败, key={}, msg:{}", key, e.getMessage());
//            }
//        }
//
//        ModelVersionVo modelVersion = modelVersionService.selectModelVersionById(modelVersionId);
//        ModelCondition condition = camera.getCondition();
//
//        Ai.PredictParams.Builder params = Ai.PredictParams.newBuilder()
//            .setModel(modelVersion.getVersion());
//
//        if (condition != null) {
//            Optional.ofNullable(condition.getImgsz()).ifPresent(params::setImgsz);
//            Optional.ofNullable(condition.getConf()).ifPresent(params::setConf);
//            Optional.ofNullable(condition.getIou()).ifPresent(params::setIou);
//            Optional.ofNullable(condition.getUseTrack())
//                .filter(Boolean::booleanValue)
//                .ifPresent(useTrack -> params.setUseTrack(true));
//            Optional.ofNullable(condition.getTracker()).ifPresent(params::setTracker);
//        }
//
//        Ai.ComparisonPredictRequest request = Ai.ComparisonPredictRequest.newBuilder()
//            .setTraceId(traceId)
//            .setImageBytes(ByteString.copyFrom(originalImageBytes))
//            .setComparisonImageBytes(ByteString.copyFrom(comparisonImageBytes))
//            .setViz(false)
//            .setIsMask(Boolean.TRUE.equals(camera.getIsMask()))
//            .setParams(params.build())
//            .build();
//
//        Ai.AnalysisResult resp = inferenceServiceBlockingStub.comparisonPredict(request);
//
//        log.debug(" AI对比单模型结果: mvId={}, traceId={}, status={}",
//            modelVersionId, traceId, resp.getStatusCode());
//
//        Ai.AnalysisResult newResult = buildNewAnalysisResult(resp, modelVersionId);
//
//        // 缓存结果
//        try {
//            String strResp = JsonFormat.printer()
//                .includingDefaultValueFields()
//                .preservingProtoFieldNames()
//                .print(newResult);
//
//            RedisUtils.setCacheObject(key, strResp, Duration.ofSeconds(60));
//            log.debug("缓存结果: cameraId={}, traceId={}, modelVersionId={}",
//                camera.getCameraId(), traceId, modelVersionId);
//
//        } catch (Exception e) {
//            log.warn("缓存结果失败, key={}, msg:{}", key, e.getMessage());
//        }
//
//        return newResult;
//    }

//    /**
//     * 构建新的分析结果
//     */
//    private Ai.AnalysisResult buildNewAnalysisResult(Ai.AnalysisResult resp, Long modelVersionId) {
//        ModelVersionVo modelVersionVo = modelVersionService.selectModelVersionById(modelVersionId);
//        Float mvConf = modelVersionVo.getConf();
//        Map<Integer, Float> labelConfMap = labelService.getLabelListConfByModelId(modelVersionVo.getModelId());
//
//        Ai.AnalysisResult.Builder builder = resp.toBuilder();
//
//        // 过滤boxes
//        List<Ai.BBox> boxesList = new ArrayList<>(resp.getBoxesList());
//        boxesList.removeIf(bBox -> {
//            if (labelConfMap.containsKey(bBox.getClassId())) {
//                return bBox.getConfidence() < labelConfMap.get(bBox.getClassId());
//            }
//            return bBox.getConfidence() < mvConf;
//        });
//        builder.clearBoxes();
//        if (!boxesList.isEmpty()) {
//            builder.addAllBoxes(boxesList);
//        }
//
//        // 过滤polygons
//        List<Ai.Polygon> polygonList = new ArrayList<>(resp.getPolysList());
//        polygonList.removeIf(polygon -> {
//            if (labelConfMap.containsKey(polygon.getClassId())) {
//                return polygon.getConfidence() < labelConfMap.get(polygon.getClassId());
//            }
//            return polygon.getConfidence() < mvConf;
//        });
//        builder.clearPolys();
//        if (!polygonList.isEmpty()) {
//            builder.addAllPolys(polygonList);
//        }
//
//        // 处理mask area
//        Set<Integer> classIds = polygonList.stream()
//            .map(Ai.Polygon::getClassId)
//            .collect(Collectors.toSet());
//
//        List<Ai.PerClassRatiosInfo> perClassRatiosList = resp.getMaskArea().getPerClassRatiosList();
//        List<Ai.PerClassRatiosInfo> newPerClassRatiosList = new ArrayList<>();
//
//        for (Ai.PerClassRatiosInfo perClassRatio : perClassRatiosList) {
//            if (classIds.contains(perClassRatio.getClassId())) {
//                Ai.PerClassRatiosInfo newPerClassRatio = Ai.PerClassRatiosInfo.newBuilder()
//                    .setClassId(perClassRatio.getClassId())
//                    .setClassName(perClassRatio.getClassName())
//                    .setRatio(perClassRatio.getRatio())
//                    .setModel(StringUtils.isNotBlank(perClassRatio.getModel()) ?
//                        perClassRatio.getModel() : modelVersionVo.getVersion())
//                    .build();
//                newPerClassRatiosList.add(newPerClassRatio);
//            }
//        }
//
//        Ai.MaskAreaInfo.Builder maskAreaBuilder = Ai.MaskAreaInfo.newBuilder();
//        maskAreaBuilder.setOverallRatio((float) newPerClassRatiosList.stream()
//            .mapToDouble(Ai.PerClassRatiosInfo::getRatio)
//            .filter(ratio -> !Double.isNaN(ratio))
//            .sum());
//        maskAreaBuilder.addAllPerClassRatios(newPerClassRatiosList);
//        maskAreaBuilder.addAllPerInstanceRatios(resp.getMaskArea().getPerInstanceRatiosList());
//        builder.setMaskArea(maskAreaBuilder.build());
//
//        return builder.build();
//    }

    // --------------- 工具方法 ---------------


    // ======================== 源流无有效帧自动停止 ========================

    /**
     * 若源流连续指定时长未获取到任何有效帧，则自动停止该任务并尝试关闭摄像头。
     * 注意：停止动作在独立线程触发，避免在 ScheduledExecutor 自身线程内调用 task.stop() 引发自等待。
     */
    private void startIdleStopMonitor(VideoInferenceTask task) {
        if (task == null) return;

        // 两类自动停止：
        // 1) 源流URL失效/重连失败：连续 N 次打开失败 => 立刻停止
        // 2) 源流URL有效但长期无有效帧：连续 timeoutMs 无有效帧 => 停止
        if (!idleStopEnabled && !openFailStopEnabled) {
            return;
        }

        final long taskId = task.getTaskId();
        final String cameraId = task.getCameraId();

        // 统一调度周期：优先满足‘URL失效’快速释放资源
        long intervalMs = idleStopCheckIntervalMs;
        if (openFailStopEnabled) {
            intervalMs = Math.min(intervalMs, openFailCheckIntervalMs);
        }
        if (intervalMs < 500) intervalMs = 500;

        // 任务刚启动时尽快开始监控（尤其是URL失效场景）
        long initialDelayMs = Math.min(1000, intervalMs);

        task.getScheduledTaskExecutor().scheduleAtFixedRate(() -> {
            try {
                if (!task.isRunning()) {
                    return;
                }

                // --- 1) URL失效/重连失败：连续打开失败次数达到阈值 => 停止 ---
                int openFailCount = -1;
                if (openFailStopEnabled) {
                    openFailCount = pipelineOrchestrator.getConsecutiveOpenFailureCount(taskId);
                    if (openFailCount >= openFailMaxFailures) {
                        boolean first = pipelineOrchestrator.markAutoStopTriggered(taskId);
                        if (!first) {
                            return;
                        }
                        log.warn("[AUTO_STOP][URL_INVALID] taskId={}, cameraId={}, openFailCount={}>= {}, 将停止任务并关闭摄像头", taskId, cameraId, openFailCount, openFailMaxFailures);
                        new Thread(() -> {
                            try {
                                stopProcessVideo(taskId);
                            } catch (Exception e) {
                                log.error("[AUTO_STOP][URL_INVALID] 停止任务失败: taskId={}, {}", taskId, e.getMessage(), e);
                            }
                            try {
                                tryCloseCamera(cameraId);
                            } catch (Exception e) {
                                log.warn("[AUTO_STOP][URL_INVALID] 关闭摄像头失败: cameraId={}, {}", cameraId, e.getMessage());
                            }
                        }, "AutoStop-UrlFail-" + taskId).start();
                        return;
                    }
                }

                // --- 2) URL有效但长期无有效帧：连续 timeoutMs 无有效帧 => 停止 ---
                if (idleStopEnabled) {
                    long noValidFrameMs = pipelineOrchestrator.getNoValidFrameDurationMs(taskId);
                    if (noValidFrameMs >= idleStopTimeoutMs) {
                        // 要求“URL有效”：至少成功连接过一次，并且当前不是‘连续打开失败’状态
                        long lastConnectOk = pipelineOrchestrator.getLastConnectOkEpochMs(taskId);
                        boolean urlLooksValid = lastConnectOk > 0 && (!openFailStopEnabled || openFailCount <= 0);

                        if (!urlLooksValid) {
                            // 尚未成功连接（或正在持续打开失败），交给URL失效逻辑处理
                            return;
                        }

                        boolean first = pipelineOrchestrator.markAutoStopTriggered(taskId);
                        if (!first) {
                            return;
                        }
                        log.warn("[AUTO_STOP][NO_FRAME] taskId={}, cameraId={}, noValidFrameMs={}>= {}, 将停止任务并关闭摄像头", taskId, cameraId, noValidFrameMs, idleStopTimeoutMs);
                        new Thread(() -> {
//                            try {
//                                stopProcessVideo(taskId);
//                            } catch (Exception e) {
//                                log.error("[AUTO_STOP][NO_FRAME] 停止任务失败: taskId={}, {}", taskId, e.getMessage(), e);
//                            }
                            try {
                                tryCloseCamera(cameraId);
                            } catch (Exception e) {
                                log.warn("[AUTO_STOP][NO_FRAME] 关闭摄像头失败: cameraId={}, {}", cameraId, e.getMessage());
                            }
                        }, "AutoStop-NoFrame-" + taskId).start();
                    }
                }
            } catch (Exception e) {
                log.debug("[AUTO_STOP] monitor tick error: taskId={}, {}", taskId, e.getMessage());
            }
        }, initialDelayMs, intervalMs, TimeUnit.MILLISECONDS);

        log.info("[AUTO_STOP] monitor started: taskId={}, cameraId={}, idleEnabled={}, idleTimeoutMs={}, openFailEnabled={}, openFailMax={}, intervalMs={}",
            taskId, cameraId, idleStopEnabled, idleStopTimeoutMs, openFailStopEnabled, openFailMaxFailures, intervalMs);
    }

    /**
     * 尝试通过 cameraService 关闭/停用摄像头。由于不同版本接口方法名可能不同，采用反射兼容。
     */
    private void tryCloseCamera(String cameraId) {
        if (cameraId == null) return;

        cameraService.updateCameraEnable(cameraId, false);
    }


    /**
     * 图片任务绘制：OpenCV 画框/多边形/Mask；中文标签由 OpenCVDrawer 内部使用 AWT 绘制。
     */
    private void drawForImage(CameraVo camera, AnalysisResultVo result, Mat image) {
        if (image == null || image.isNull() || image.empty()) {
            return;
        }

        boolean hasBoxes = result != null && result.getBoxes() != null && !result.getBoxes().isEmpty();
        boolean hasPolys = result != null && result.getPolys() != null && !result.getPolys().isEmpty();
        boolean hasMask = result != null && result.getMaskArea() != null;

        if (hasBoxes) {
            boolean hasServerName = false;
            try {
                for (AnalysisResultVo.BBox b : result.getBoxes()) {
                    if (b != null && StringUtils.isNotBlank(b.getServerName())) {
                        hasServerName = true;
                        break;
                    }
                }
            } catch (Exception ignore) {
            }

            if (hasServerName) {
                OpenCVDrawer.drawBoundingBoxesByServerChinese(image, result);
            } else {
                OpenCVDrawer.drawBoundingBoxes(image, result);
            }
        }

        // 多边形：相机开启 poly 且结果存在 poly
        if (Boolean.TRUE.equals(camera.getIsPoly()) && hasPolys) {
            OpenCVDrawer.drawPolygons(image, result);
        }

        // mask：相机开启 mask 且结果存在 maskArea
        if (Boolean.TRUE.equals(camera.getIsMask()) && hasMask) {
            OpenCVDrawer.drawMaskArea(image, result);
        }
    }

    /**
     * 直接上传 JPG bytes 到 MinIO（避免 Mat->BufferedImage->JPG 的额外转换）。
     */
    private String uploadJpegToMinio(String configKey, byte[] jpgBytes, String cameraId,
                                     String accessTypePrefix, String fileName) {
        if (jpgBytes == null || jpgBytes.length == 0) {
            return null;
        }
        try (ByteArrayInputStream bais = new ByteArrayInputStream(jpgBytes)) {
            MinioStorage storage = minioService.uploadInputStream(configKey, bais, accessTypePrefix, cameraId, fileName);
            if (storage != null) {
                return MinioUrlParserUtils.buildUrl(InferenceConstant.ORIGINAL_MINIO_KEY,
                    storage.getBucketName(), storage.getObjectName());
            }
        } catch (Exception e) {
            log.warn("MinIO JPG上传失败: {}", e.getMessage());
        }
        return null;
    }

    private void startPushByTask(Long vTaskId) {
        VideoInferenceTask task = inferenceTasks.get(vTaskId);
        if (task == null) {
            log.warn("startPushByTask 未找到: {}", vTaskId);
            return;
        }
        if (!task.isBoundToChannel()) {
            log.error("非推流任务尝试启动推流: taskId={}", vTaskId);
            return;
        }
        String pushUrl = getValidPushUrl(task.getCameraId());
        if (pushUrl != null) {
            pipelineOrchestrator.startStreamPusher(task, pushUrl);
            log.info("推流启动成功: taskId={}, pushUrl={}", vTaskId, maskSensitiveInfo(pushUrl));
        } else {
            log.error("推流地址无效，无法启动推流: taskId={}", vTaskId);
        }
    }

    private void stopPushByTask(Long vTaskId) {
        VideoInferenceTask task = inferenceTasks.get(vTaskId);
        if (task == null) {
            log.warn("stopPushByTask 未找到: {}", vTaskId);
            return;
        }
        if (task.isBoundToChannel()) {
            task.safeStopPushStream();
            log.info("推流已停止: taskId={}", vTaskId);
        }
    }

    private BufferedImage createBlankImage(int w, int h) {
        return new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    }

    private String getValidPushUrl(String cameraId) {
        try {
            String originalUrl = m7sStreamService.getPushStreamUrl("video/" + channelService.getChannelByCameraId(cameraId).getCameraId());
            if (originalUrl == null) {
                log.error("无法获取推流URL: cameraId={}", cameraId);
                return null;
            }
            return fixRtmpUrl(originalUrl);
        } catch (Exception e) {
            log.error("获取推流URL失败: cameraId={}", cameraId, e);
            return null;
        }
    }

    private String fixRtmpUrl(String originalUrl) {
        if (originalUrl == null || !originalUrl.startsWith("rtmp://")) {
            return originalUrl;
        }
        try {
            int queryStart = originalUrl.indexOf('?');
            if (queryStart == -1) {
                return originalUrl;
            }
            String baseUrl = originalUrl.substring(0, queryStart);
            String queryParams = originalUrl.substring(queryStart + 1);
            return baseUrl + "?" + queryParams;
        } catch (Exception e) {
            log.error("修复RTMP URL失败: {}", originalUrl, e);
            return originalUrl;
        }
    }

    private String uploadImageToMinio(String configKey, BufferedImage bufferedImage, String cameraId,
                                      String accessTypePrefix, String fileName) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            ImageIO.write(bufferedImage, "jpg", baos);
            byte[] bytes = baos.toByteArray();
            ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
            MinioStorage storage = minioService.uploadInputStream(configKey, bais, accessTypePrefix, cameraId, fileName);
            if (storage != null) {
                return MinioUrlParserUtils.buildUrl(InferenceConstant.ORIGINAL_MINIO_KEY,
                    storage.getBucketName(), storage.getObjectName());
            }
        } catch (Exception e) {
            log.warn("MinIO 内存上传失败: {}", e.getMessage());
        }
        return null;
    }

    private void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private String maskSensitiveInfo(String url) {
        if (url == null) return "null";
        try {
            return url.replaceAll("secret=[^&]*", "secret=***")
                .replaceAll("password=[^&]*", "password=***")
                .replaceAll("token=[^&]*", "token=***");
        } catch (Exception e) {
            return url;
        }
    }
}
