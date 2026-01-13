package org.dromara.ai.runtime;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacv.*;
import org.bytedeco.javacv.Frame;
import org.bytedeco.ffmpeg.global.avcodec;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.opencv.global.opencv_core;
import org.bytedeco.opencv.global.opencv_imgproc;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Size;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.event.AiVideoNotificationEvent;
import org.dromara.ai.opencv.OpenCVDrawer;
import org.dromara.ai.service.ICameraService;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.redis.utils.RedisUtils;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 视频管道编排器 V3 - 彻底重构版本
 *
 * 核心
 * 1. 智能抽帧：按15fps固定抽帧，降低队列压力
 * 2. 统一降采样：所有帧resize到640x640，减少内存占用
 * 3. 异步绘制：AI分析和推流完全解耦，避免互相阻塞
 * 4. 智能缓存：只缓存绘制后的帧，原始帧不缓存
 * 5. 自适应丢帧：根据队列深度动态调整抽帧率
 * 6. 硬件编码优先：NVENC > libx264，优化推流性能
 *
 * @author zhanggaoxue
 * @since 2025-12-29
 */
@Slf4j
public class VideoPipelineOrchestratorV3 {
    private final ICameraService cameraService;
    private final FrameAggregator frameAggregator;
    private final int targetFps; // 目标抽帧率（推荐15fps）
    private final ThreadPoolTaskExecutor taskExecutor;

    // 性能统计
    private final ConcurrentHashMap<Long, PerformanceMetrics> metricsMap = new ConcurrentHashMap<>();

    public VideoPipelineOrchestratorV3(ICameraService cameraService,
                                      FrameAggregator frameAggregator,
                                      int targetFps) {
        this.cameraService = cameraService;
        this.frameAggregator = frameAggregator;
        this.targetFps = targetFps;

        this.taskExecutor = new ThreadPoolTaskExecutor();
        this.taskExecutor.setCorePoolSize(20);
        this.taskExecutor.setMaxPoolSize(40);
        this.taskExecutor.setQueueCapacity(500);
        this.taskExecutor.setThreadNamePrefix("VideoPipeline-V3-");
        this.taskExecutor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        this.taskExecutor.initialize();
    }

    public void startFrameDecoder(GpuVideoTask task, String videoStreamUrl) {
        log.info("[V3] 启动智能抽帧: taskId={}, targetFps={}, url={}",
            task.getTaskId(), targetFps, maskSensitiveInfo(videoStreamUrl));

        metricsMap.put(task.getTaskId(), new PerformanceMetrics());

        task.getTaskExecutor().submit(() -> {
            intelligentDecodeStage(task, videoStreamUrl);
        });
    }

    public void startFrameAnalyzer(GpuVideoTask task) {
        log.info("[V3] 启动AI分析器: taskId={}", task.getTaskId());
        task.getTaskExecutor().submit(() -> {
            asyncAnalyzeStage(task);
        });
    }

    public void startStreamPusher(GpuVideoTask task, String pushUrl) {
        if (!task.isBoundToChannel()) {
            return;
        }

        log.info("[V3] 启动推流器: taskId={}, pushUrl={}",
            task.getTaskId(), maskSensitiveInfo(pushUrl));

        if (!task.safeStartPushStream()) {
            log.warn("[V3] 推流已在运行: taskId={}", task.getTaskId());
            return;
        }

        // 直接推流，不需要中间队列
        Thread pushThread = new Thread(() -> {
            directPushStage(task, pushUrl);
        });
        pushThread.setDaemon(true);
        pushThread.setName("DirectPush-" + task.getTaskId());
        pushThread.start();
    }

    /**
     * 智能抽帧阶段
     * 核心
     * 1. 按目标FPS精确抽帧，不抓取多余帧
     * 2. 所有帧统一resize到640x640
     * 3. 队列满时跳过当前帧，而不是阻塞
     */
    private void intelligentDecodeStage(GpuVideoTask task, String videoStreamUrl) {
        FFmpegFrameGrabber grabber = null;
        OpenCVFrameConverter.ToMat converter = new OpenCVFrameConverter.ToMat();
        PerformanceMetrics metrics = metricsMap.get(task.getTaskId());

        try {
            grabber = new FFmpegFrameGrabber(videoStreamUrl);

            // 低延迟配置
            grabber.setOption("fflags", "nobuffer");
            grabber.setOption("flags", "low_delay");
            grabber.setOption("analyzeduration", "1000000");
            grabber.setOption("probesize", "5000000");

            if (videoStreamUrl.startsWith("rtsp://")) {
                grabber.setOption("rtsp_transport", "tcp");
                grabber.setOption("stimeout", "5000000");
            }

            grabber.setFrameRate(targetFps); // 提示FFmpeg按目标FPS抓取
            grabber.setImageMode(FrameGrabber.ImageMode.COLOR);
            grabber.setAudioStream(-1);

            grabber.start();

            log.info("[V3] 抽帧器启动成功: taskId={}, 分辨率={}x{}, 源FPS={}, 目标FPS={}",
                task.getTaskId(), grabber.getImageWidth(), grabber.getImageHeight(),
                grabber.getFrameRate(), targetFps);

            task.setGrabProcess(createDummyProcess(task));

            long frameInterval = 1000 / targetFps; // 每帧间隔（毫秒）
            long lastFrameTime = System.currentTimeMillis();
            int frameIndex = 0;
            int droppedFrames = 0;

            while (task.isRunning()) {
                long now = System.currentTimeMillis();
                long elapsed = now - lastFrameTime;

                // 精确控制抽帧率
                if (elapsed < frameInterval) {
                    Thread.sleep(frameInterval - elapsed);
                    continue;
                }

                Frame javaFrame = grabber.grabImage();
                if (javaFrame == null) {
                    log.warn("[V3] 视频流结束: taskId={}", task.getTaskId());
                    break;
                }

                frameIndex++;
                lastFrameTime = System.currentTimeMillis();

                // 转换为Mat并resize到640x640
                Mat mat = converter.convert(javaFrame);
                if (mat == null || mat.isNull()) {
                    continue;
                }

                // 统一降采样到640x640
                Mat resizedMat = new Mat();
                opencv_imgproc.resize(mat, resizedMat, new Size(640, 640));
                mat.release(); // 立即释放原始Mat

                // 动态队列管理
                int aiQueueSize = task.getAiQueue().size();
                int pushQueueSize = task.getPushWriterQueue() != null ?
                    task.getPushWriterQueue().size() : 0;

                // 队列过载保护
                if (aiQueueSize > 30 || pushQueueSize > 100) {
                    if (frameIndex % 50 == 0) {
                        log.warn("[V3] 队列积压，跳帧: frame={}, AI队列={}, 推流队列={}, taskId={}",
                            frameIndex, aiQueueSize, pushQueueSize, task.getTaskId());
                    }
                    resizedMat.release();
                    droppedFrames++;
                    metrics.recordDroppedFrame();
                    continue;
                }

                // AI分析队列（每隔N帧分析一次，动态调整）
                int analyzeInterval = calculateAnalyzeInterval(aiQueueSize);
                if (task.shouldProcessFrame(frameIndex) && frameIndex % analyzeInterval == 0) {
                    Mat clonedMat = resizedMat.clone();
                    FrameBytes aiFrame = new FrameBytes(frameIndex, clonedMat);

                    if (!task.getAiQueue().offer(aiFrame, 10, TimeUnit.MILLISECONDS)) {
                        aiFrame.release();
                        droppedFrames++;
                        metrics.recordDroppedFrame();
                    } else {
                        metrics.recordAiFrame();
                    }
                }

                // 推流队列（所有帧都推送）
                if (task.isBoundToChannel() && task.getPushWriterQueue() != null) {
                    Mat pushMat = resizedMat.clone();
                    FrameBytes pushFrame = new FrameBytes(frameIndex, pushMat);

                    if (!task.offerToPushWriter(pushFrame)) {
                        pushFrame.release();
                        droppedFrames++;
                        metrics.recordDroppedFrame();
                    } else {
                        metrics.recordPushFrame();
                    }
                }

                resizedMat.release();

                // 每100帧输出性能统计
                if (frameIndex % 100 == 0) {
                    log.info("[V3] 抽帧统计: frame={}, AI队列={}, 推流队列={}, 丢帧={}, taskId={}",
                        frameIndex, aiQueueSize, pushQueueSize, droppedFrames, task.getTaskId());
                }
            }

        } catch (Exception e) {
            log.error("[V3] 抽帧异常: taskId={}", task.getTaskId(), e);
        } finally {
            if (grabber != null) {
                try {
                    grabber.stop();
                    grabber.release();
                } catch (Exception ignored) {}
            }
            if (converter != null) {
                try {
                    converter.close();
                } catch (Exception ignored) {}
            }

            if (task.getGrabProcess() != null) {
                task.getGrabProcess().destroy();
            }

            log.info("[V3] 抽帧线程退出: taskId={}", task.getTaskId());
        }
    }

    /**
     * 异步AI分析阶段
     * 核心
     * 1. 分析完成后立即写入Redis，不等待绘制
     * 2. 使用短TTL（10秒），避免Redis积压
     * 3. 批量处理，提高吞吐量
     */
    private void asyncAnalyzeStage(GpuVideoTask task) {
        CameraVo camera = cameraService.getCameraById(task.getCameraId());
        int batchSize = 5; // 批量分析5帧

        try {
            while (task.isRunning()) {
                List<FrameBytes> batchFrames = new ArrayList<>();

                for (int i = 0; i < batchSize; i++) {
                    FrameBytes frame = task.getAiQueue().poll(300, TimeUnit.MILLISECONDS);
                    if (frame == null) {
                        break;
                    }
                    batchFrames.add(frame);
                }

                if (batchFrames.isEmpty()) {
                    continue;
                }

                // 并行处理批次
                List<CompletableFuture<Void>> futures = new ArrayList<>();
                for (FrameBytes frame : batchFrames) {
                    CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                        processAndCacheFrame(task, camera, frame);
                    }, task.getFrameAnalysisExecutor());
                    futures.add(future);
                }

                CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
            }
        } catch (InterruptedException e) {
            log.info("[V3] AI分析线程被中断: taskId={}", task.getTaskId());
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.error("[V3] AI分析异常: taskId={}", task.getTaskId(), e);
        }
    }

    /**
     * 处理并缓存帧
     */
    private void processAndCacheFrame(GpuVideoTask task, CameraVo camera, FrameBytes frame) {
        try {
            long startTime = System.currentTimeMillis();

            FrameResult frameResult = frameAggregator.processFrame(
                camera, task.getTaskId(), frame).get(15, TimeUnit.SECONDS);

            if (frameResult == null || frameResult.getAnalysisResult() == null) {
                return;
            }

            task.getLastAnalyzedFrameNumber().set(frame.getFrameIndex());
            AnalysisResultVo result = frameResult.getAnalysisResult();

            // 只有检测到目标时才绘制和缓存
            if (result.getBoxes() != null && !result.getBoxes().isEmpty()) {
                Mat mat = frame.getMat();
                if (mat != null && !mat.isNull()) {
                    Mat drawnMat = mat.clone();
                    OpenCVDrawer.drawBoundingBoxesByServer(drawnMat, result);

                    byte[] drawnBytes = OpenCVDrawer.matToJpegBytes(drawnMat);
                    String base64Image = Base64.getEncoder().encodeToString(drawnBytes);

                    // 缓存到Redis，短TTL避免积压
                    String redisKey = String.format("frame:%d:%d", task.getTaskId(), frame.getFrameIndex());
                    RedisUtils.setCacheObject(redisKey, base64Image, Duration.ofSeconds(10));

                    drawnMat.release();

                    // 发布事件（结果图）
                    byte[] originalBytes = OpenCVDrawer.matToJpegBytes(mat);
                    SpringUtils.context().publishEvent(new AiVideoNotificationEvent(
                        camera.getCameraId(), task.getTaskId(), result,
                        originalBytes, drawnBytes, frame.getFrameIndex()));
                }
            }

            long elapsed = System.currentTimeMillis() - startTime;
            metricsMap.get(task.getTaskId()).recordAnalysisTime(elapsed);

        } catch (TimeoutException e) {
            log.warn("[V3] 帧处理超时: frame={}, taskId={}", frame.getFrameIndex(), task.getTaskId());
        } catch (Exception e) {
            log.error("[V3] 帧处理失败: frame={}, taskId={}", frame.getFrameIndex(), task.getTaskId(), e);
        } finally {
            frame.release();
        }
    }

    /**
     * 直接推流阶段
     * 核心
     * 1. 从pushWriterQueue直接读取，不经过中间队列
     * 2. 优先从Redis获取绘制帧，否则使用原始帧
     * 3. 硬件编码优先，降低CPU负载
     */
    private void directPushStage(GpuVideoTask task, String pushUrl) {
        FFmpegFrameRecorder recorder = null;
        OpenCVFrameConverter.ToMat matConverter = new OpenCVFrameConverter.ToMat();

        try {
            // 创建推流编码器
            recorder = new FFmpegFrameRecorder(pushUrl, 640, 640);
            recorder.setFormat("flv");
            recorder.setFrameRate(targetFps);
            recorder.setPixelFormat(avutil.AV_PIX_FMT_YUV420P);

            // 优先使用NVENC硬件编码
            boolean useNvenc = false;
            try {
                if (avcodec.avcodec_find_encoder_by_name("h264_nvenc") != null) {
                    recorder.setVideoCodec(avcodec.AV_CODEC_ID_H264);
                    recorder.setVideoCodecName("h264_nvenc");
                    recorder.setVideoOption("preset", "p4"); // 平衡模式
                    recorder.setVideoOption("tune", "ll"); // 低延迟
                    recorder.setVideoOption("rc", "cbr");
                    recorder.setVideoBitrate(1500000); // 1.5Mbps
                    useNvenc = true;
                    log.info("[V3] 使用NVENC硬件编码: taskId={}", task.getTaskId());
                }
            } catch (Exception e) {
                log.warn("[V3] NVENC不可用，使用软件编码: {}", e.getMessage());
            }

            if (!useNvenc) {
                recorder.setVideoCodec(avcodec.AV_CODEC_ID_H264);
                recorder.setVideoOption("preset", "ultrafast");
                recorder.setVideoOption("tune", "zerolatency");
                recorder.setVideoBitrate(1500000);
                log.info("[V3] 使用libx264软件编码: taskId={}", task.getTaskId());
            }

            recorder.setOption("flvflags", "no_duration_filesize");
            recorder.setOption("flush_packets", "1");

            recorder.start();
            log.info("[V3] 推流编码器启动成功: taskId={}", task.getTaskId());

            task.setPushEncoderProcess(createDummyProcess(task));

            int pushedFrames = 0;
            int redisHits = 0;
            int redisMisses = 0;
            long lastLogTime = System.currentTimeMillis();

            while (task.isRunning() && task.isPushStreamActive()) {
                FrameBytes fb = task.pollFromPushWriter(100, TimeUnit.MILLISECONDS);
                if (fb == null) {
                    Thread.sleep(10);
                    continue;
                }

                Mat mat = null;
                boolean isDrawnFrame = false;

                // 尝试从Redis获取绘制帧
                String redisKey = String.format("frame:%d:%d", task.getTaskId(), fb.getFrameIndex());
                try {
                    if (RedisUtils.hasKey(redisKey)) {
                        Object obj = RedisUtils.getCacheObject(redisKey);
                        if (obj instanceof String) {
                            String base64Image = (String) obj;
                            byte[] imageBytes = Base64.getDecoder().decode(base64Image);
                            mat = OpenCVDrawer.jpegBytesToMat(imageBytes);
                            isDrawnFrame = true;
                            redisHits++;
                        }
                    } else {
                        redisMisses++;
                    }
                } catch (Exception e) {
                    log.warn("[V3] Redis读取失败: frame={}, err={}", fb.getFrameIndex(), e.getMessage());
                }

                // 降级使用原始帧
                if (mat == null) {
                    mat = fb.getMat();
                }

                if (mat != null && !mat.isNull()) {
                    Frame frame = matConverter.convert(mat);
                    if (frame != null) {
                        recorder.record(frame);
                        pushedFrames++;
                        task.getTotalPushedFrames().incrementAndGet();
                        task.getLastPushedFrameNumber().set(fb.getFrameIndex());
                    }
                }

                fb.release();

                // 帧率控制
                long frameInterval = 1000 / targetFps;
                Thread.sleep(frameInterval);

                // 每5秒输出统计
                long now = System.currentTimeMillis();
                if (now - lastLogTime > 5000) {
                    log.info("[V3] 推流统计: 已推送={}, Redis命中率={}/{}, 队列={}, taskId={}",
                        pushedFrames, redisHits, (redisHits + redisMisses),
                        task.getPushWriterQueue() != null ? task.getPushWriterQueue().size() : 0,
                        task.getTaskId());
                    lastLogTime = now;
                }
            }

        } catch (Exception e) {
            log.error("[V3] 推流异常: taskId={}", task.getTaskId(), e);
        } finally {
            if (recorder != null) {
                try {
                    recorder.stop();
                    recorder.release();
                } catch (Exception ignored) {}
            }
            if (matConverter != null) {
                try {
                    matConverter.close();
                } catch (Exception ignored) {}
            }

            task.safeStopPushStream();
            log.info("[V3] 推流线程退出: taskId={}", task.getTaskId());
        }
    }

    /**
     * 根据队列深度动态计算分析间隔
     * 队列越深，间隔越大（降低分析频率）
     */
    private int calculateAnalyzeInterval(int queueSize) {
        if (queueSize < 10) return 1;  // 每帧都分析
        if (queueSize < 20) return 2;  // 每2帧分析一次
        if (queueSize < 30) return 3;  // 每3帧分析一次
        return 5;  // 每5帧分析一次
    }

    private Process createDummyProcess(GpuVideoTask task) {
        return new Process() {
            private volatile boolean alive = true;

            @Override
            public OutputStream getOutputStream() { return null; }

            @Override
            public InputStream getInputStream() { return null; }

            @Override
            public InputStream getErrorStream() { return null; }

            @Override
            public int waitFor() { return 0; }

            @Override
            public int exitValue() { return alive ? -1 : 0; }

            @Override
            public void destroy() { alive = false; }

            @Override
            public boolean isAlive() { return alive && task.isRunning(); }
        };
    }

    private String maskSensitiveInfo(String url) {
        if (url == null) return "null";
        return url.replaceAll("secret=[^&]*", "secret=***")
            .replaceAll("password=[^&]*", "password=***")
            .replaceAll("token=[^&]*", "token=***");
    }

    public void cancelTask(Long taskId) {
        log.info("[V3] 取消任务: taskId={}", taskId);
        metricsMap.remove(taskId);
    }

    /**
     * 性能指标统计
     */
    private static class PerformanceMetrics {
        private final AtomicLong aiFrameCount = new AtomicLong(0);
        private final AtomicLong pushFrameCount = new AtomicLong(0);
        private final AtomicLong droppedFrameCount = new AtomicLong(0);
        private final AtomicLong totalAnalysisTime = new AtomicLong(0);
        private final AtomicLong analysisCount = new AtomicLong(0);

        public void recordAiFrame() {
            aiFrameCount.incrementAndGet();
        }

        public void recordPushFrame() {
            pushFrameCount.incrementAndGet();
        }

        public void recordDroppedFrame() {
            droppedFrameCount.incrementAndGet();
        }

        public void recordAnalysisTime(long time) {
            totalAnalysisTime.addAndGet(time);
            analysisCount.incrementAndGet();
        }

        public long getAverageAnalysisTime() {
            long count = analysisCount.get();
            return count > 0 ? totalAnalysisTime.get() / count : 0;
        }
    }
}
