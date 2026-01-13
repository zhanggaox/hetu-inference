package org.dromara.ai.runtime;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacv.*;
import org.bytedeco.javacv.Frame;
import org.bytedeco.ffmpeg.global.avcodec;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.opencv.opencv_core.Mat;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.event.AiVideoNotificationEvent;
import org.dromara.ai.opencv.OpenCVDrawer;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.impl.MergeDrawResultService;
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

/**
 * 视频管道编排器 - 优化版本
 * 使用JavaCV OpenCV进行高效视频处理
 *
 * @author zhanggaoxue
 * @since 2025-12-25
 */
@Slf4j
public class VideoPipelineOrchestratorV2 {
    private final ICameraService cameraService;
    private final FrameAggregator frameAggregator;
    private final int redisProcessedTtl;
    private final int baseTakeEveryN;
    private final int ffmpegFps;
    private final int analysisBatchSize;
    private final ThreadPoolTaskExecutor taskExecutor;
    private final MergeDrawResultService mergeDrawResultService;

    private final ConcurrentHashMap<Long, AtomicInteger> frameCounters = new ConcurrentHashMap<>();

    public VideoPipelineOrchestratorV2(ICameraService cameraService,
                                     FrameAggregator frameAggregator,
                                     int redisProcessedTtl,
                                     int baseTakeEveryN,
                                     int ffmpegFps,
                                     int analysisBatchSize,
                                     MergeDrawResultService mergeDrawResultService) {
        this.cameraService = cameraService;
        this.frameAggregator = frameAggregator;
        this.redisProcessedTtl = redisProcessedTtl;
        this.baseTakeEveryN = baseTakeEveryN;
        this.ffmpegFps = ffmpegFps;
        this.analysisBatchSize = analysisBatchSize;
        this.mergeDrawResultService = mergeDrawResultService;

        this.taskExecutor = new ThreadPoolTaskExecutor();
        this.taskExecutor.setCorePoolSize(15);
        this.taskExecutor.setMaxPoolSize(30);
        this.taskExecutor.setQueueCapacity(200);
        this.taskExecutor.setThreadNamePrefix("VideoPipeline-");
        this.taskExecutor.initialize();
    }

    public void startFrameDecoder(GpuVideoTask task, String videoStreamUrl) {
        log.info("准备提交抽帧任务: taskId={}, url={}", task.getTaskId(), videoStreamUrl);
        try {
            Future<?> future = task.getTaskExecutor().submit(() -> {
                log.info("抽帧线程已启动: taskId={}", task.getTaskId());
                try {
                    decodeStageWithJavaCV(task, videoStreamUrl);
                } catch (Throwable t) {
                    log.error("抽帧方法执行失败: taskId={}", task.getTaskId(), t);
                    throw t;
                }
            });
            log.info("抽帧任务提交成功: taskId={}, future={}", task.getTaskId(), future);
        } catch (Exception e) {
            log.error("提交抽帧任务失败: taskId={}", task.getTaskId(), e);
            throw e;
        }
    }

    public void startFrameAnalyzer(GpuVideoTask task) {
        task.getTaskExecutor().submit(() -> {
            analyzeStage(task);
        });
    }

    public void startStreamPusher(GpuVideoTask task, String pushUrl) {
        if (!task.isBoundToChannel()) {
            return;
        }

        log.info("启动推流阶段: taskId={}, pushUrl={}", task.getTaskId(), maskSensitiveInfo(pushUrl));

        if (!task.safeStartPushStream()) {
            log.warn("推流已在运行，跳过启动: taskId={}", task.getTaskId());
            return;
        }

        try {
            Thread pushWriterThread = new Thread(() -> {
                startPushFrameWriter(task);
            });
            pushWriterThread.setDaemon(true);
            pushWriterThread.setName("PushWriter-" + task.getTaskId());
            pushWriterThread.start();

            sleepQuiet(1000);

            Thread pushEncoderThread = new Thread(() -> {
                pushEncoderStage(task, pushUrl);
            });
            pushEncoderThread.setDaemon(true);
            pushEncoderThread.setName("PushEncoder-" + task.getTaskId());
            pushEncoderThread.start();

            log.info("推流阶段线程已启动: taskId={}", task.getTaskId());

        } catch (Exception e) {
            task.safeStopPushStream();
            log.error("启动推流管线失败: taskId={}", task.getTaskId(), e);
            throw e;
        }
    }

    private void decodeStageWithJavaCV(GpuVideoTask task, String videoStreamUrl) {
        log.info("启动JavaCV抽帧: taskId={}, streamUrl={}", task.getTaskId(), videoStreamUrl);

        frameCounters.put(task.getTaskId(), new AtomicInteger(0));
        FFmpegFrameGrabber grabber = null;
        OpenCVFrameConverter.ToMat converter = new OpenCVFrameConverter.ToMat();

        try {
            log.info("创建FFmpegFrameGrabber对象: taskId={}", task.getTaskId());
            grabber = new FFmpegFrameGrabber(videoStreamUrl);

            log.info("设置FFmpeg选项: taskId={}, 流URL={}", task.getTaskId(), videoStreamUrl);
            // 通用配置，适用于所有协议（RTSP/RTMP/HTTP-FLV/WebRTC等）
            grabber.setOption("analyzeduration", "1000000"); // 1秒分析时间
            grabber.setOption("probesize", "5000000"); // 5MB 探测大小
            grabber.setOption("fflags", "nobuffer"); // 低延迟
            grabber.setOption("flags", "low_delay");

            // RTSP特殊优化
            if (videoStreamUrl.startsWith("rtsp://")) {
                grabber.setOption("rtsp_transport", "tcp");
                grabber.setOption("stimeout", "5000000"); // 5秒超时
            }

            // 设置期望帧率（不是强制，仅作为提示）
            grabber.setFrameRate(ffmpegFps);
            // 强制设置图像模式为彩色，确保获取视频帧
            grabber.setImageMode(org.bytedeco.javacv.FrameGrabber.ImageMode.COLOR);
            // 只抓取视频流，不抓取音频流
            grabber.setAudioStream(-1);

            log.info("开始启动FFmpegFrameGrabber: taskId={}", task.getTaskId());
            grabber.start();

            int width = grabber.getImageWidth();
            int height = grabber.getImageHeight();
            double fps = grabber.getFrameRate();
            String format = grabber.getFormat();
            log.info("FFmpegFrameGrabber启动成功: taskId={}, 分辨率={}x{}, FPS={}, 格式={}",
                task.getTaskId(), width, height, fps, format);

            // 创建一个伪进程对象，用于标识抽帧线程正在运行
            Process dummyProcess = new Process() {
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

            task.setGrabProcess(dummyProcess);
            log.info("伪进程已设置: taskId={}", task.getTaskId());

            long frameStartTime = System.currentTimeMillis();
            int processedFrames = 0;
            int nullFrameCount = 0;
            final int MAX_NULL_FRAMES = 10;

            while (task.isRunning() && !Thread.currentThread().isInterrupted()) {
                try {
                    // 直接抽取视频帧，grabImage() 只返回视频帧，跳过音频帧
                    Frame frame = grabber.grabImage();

                    if (frame == null || frame.image == null) {
                        nullFrameCount++;
                        if (nullFrameCount % 20 == 0) {
                            log.warn("未抽取到视频帧: taskId={}, 连续失败次数={}", task.getTaskId(), nullFrameCount);
                        }
                        if (nullFrameCount > MAX_NULL_FRAMES) {
                            log.error("连续{}次未抽取到视频帧，可能流已结束或无视频流: taskId={}",
                                MAX_NULL_FRAMES, task.getTaskId());
                            break;
                        }
                        Thread.sleep(50); // 等待50ms再重试
                        continue;
                    }

                    // 成功抽到视频帧
                    if (nullFrameCount > 0) {
                        log.info("成功恢复视频帧抽取，之前失败{}次: taskId={}", nullFrameCount, task.getTaskId());
                    }
                    nullFrameCount = 0;

                    int frameIndex = task.getFrameIndex().incrementAndGet();
                    task.getLastQueuedFrameNumber().set(frameIndex);

                    Mat mat = converter.convert(frame);
                    if (mat == null || mat.isNull()) {
                        log.debug("Mat转换失败: taskId={}, frameIndex={}", task.getTaskId(), frameIndex);
                        continue;
                    }

                    try {
                        // 检查队列积压情况，避免内存溢出
                        int aiQueueSize = task.getAiQueue().size();
                        int pushQueueSize = task.getPushWriterQueue() != null ? task.getPushWriterQueue().size() : 0;

                        // 动态调整阈值：如果队列积压严重，跳过当前帧
                        // AI队列：保持50；推流队列：提高到200（因为推流编码较慢）
                        if (aiQueueSize > 50 || pushQueueSize > 200) {
                            if (frameIndex % 100 == 0) {
                                log.warn("队列积压严重，跳过帧 idx={}, aiQueue={}, pushQueue={}, taskId={}",
                                    frameIndex, aiQueueSize, pushQueueSize, task.getTaskId());
                            }
                            mat.release();
                            continue;
                        }

                        // AI处理队列
                        FrameBytes frameBytes = null;
                        if (task.shouldProcessFrame(frameIndex)) {
                            Mat clonedMat = mat.clone();
                            frameBytes = new FrameBytes(frameIndex, clonedMat);
                            boolean offered = task.getAiQueue().offer(frameBytes, 10, TimeUnit.MILLISECONDS);
                            if (!offered) {
                                if (frameIndex % 100 == 0) {
                                    log.warn("AI队列满，丢弃帧 idx={} taskId={}", frameIndex, task.getTaskId());
                                }
                                frameBytes.release();
                                frameBytes = null;
                            }
                        }

                        // 推流队列
                        FrameBytes pushFrame = null;
                        if (task.isBoundToChannel() && task.getPushWriterQueue() != null) {
                            Mat pushMat = mat.clone();
                            pushFrame = new FrameBytes(frameIndex, pushMat);
                            boolean offered = task.offerToPushWriter(pushFrame);
                            if (offered) {
                                // 成功加入推流队列
                                if (frameIndex % 100 == 0) {
                                    log.info("[抽帧→推流] 加入pushWriterQueue: frame={}, 队列大小={}, taskId={}",
                                        frameIndex, task.getPushWriterQueue().size(), task.getTaskId());
                                }
                            } else {
                                pushFrame.release();
                                pushFrame = null;
                                if (frameIndex % 100 == 0) {
                                    log.warn("推流写入队列满，丢弃帧 idx={} taskId={}", frameIndex, task.getTaskId());
                                }
                            }
                        }
                    } catch (OutOfMemoryError oom) {
                        log.error("内存溢出，跳过当前帧: taskId={}, frameIndex={}", task.getTaskId(), frameIndex);
                        // 强制GC尝试回收内存
                        System.gc();
                        Thread.sleep(100);
                    } finally {
                        mat.release();
                    }
                    processedFrames++;

                    if (processedFrames % 300 == 0) {
                        long elapsed = System.currentTimeMillis() - frameStartTime;
                        double currentFps = processedFrames * 1000.0 / elapsed;
                        log.info("抽帧性能: taskId={}, 已处理{}帧, 实际FPS={}",
                            task.getTaskId(), processedFrames, currentFps);
                    }

                    if (!task.isRunning()) {
                        log.info("任务已停止，退出解码: taskId={}", task.getTaskId());
                        break;
                    }
                } catch (Exception e) {
                    log.error("抽帧循环异常: taskId={}, frameIndex={}", task.getTaskId(), task.getFrameIndex().get(), e);
                    Thread.sleep(100);
                }
            }

        } catch (Exception e) {
            log.error("JavaCV抽帧初始化异常: taskId={}, 错误信息={}", task.getTaskId(), e.getMessage(), e);
            // 记录完整的堆栈跟踪
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            log.error("异常堆栈: {}", sw.toString());
        } finally {
            // 标记抽帧进程已停止
            if (task.getGrabProcess() != null) {
                task.getGrabProcess().destroy();
            }
            task.setGrabProcess(null);

            if (grabber != null) {
                try {
                    grabber.stop();
                    grabber.release();
                    log.info("FFmpegFrameGrabber已释放: taskId={}", task.getTaskId());
                } catch (Exception e) {
                    log.error("释放抓取器失败: taskId={}", task.getTaskId(), e);
                }
            }
            if (converter != null) {
                try {
                    converter.close();
                } catch (Exception ignored) {}
            }

            int totalFrames = task.getFrameIndex().get();
            log.info("JavaCV抽帧线程退出: taskId={}, 总处理帧数={}", task.getTaskId(), totalFrames);
        }
    }

    private void analyzeStage(GpuVideoTask task) {
        log.info("启动分析阶段: taskId={}, 并发数={}", task.getTaskId(), analysisBatchSize);

        try {
            CameraVo camera = cameraService.getCameraById(task.getCameraId());

            while (task.isRunning() && !Thread.currentThread().isInterrupted()) {
                List<FrameBytes> batchFrames = new ArrayList<>();
                for (int i = 0; i < analysisBatchSize; i++) {
                    FrameBytes frame = task.getAiQueue().poll(300, TimeUnit.MILLISECONDS);
                    if (frame == null) {
                        if (i == 0) {
                            Thread.sleep(30);
                        }
                        break;
                    }
                    batchFrames.add(frame);
                }

                if (batchFrames.isEmpty()) {
                    continue;
                }

                List<CompletableFuture<Void>> futures = new ArrayList<>();
                for (FrameBytes frame : batchFrames) {
                    CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                        processSingleFrameOptimized(task, camera, frame);
                    }, task.getFrameAnalysisExecutor());
                    futures.add(future);
                }

                CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

                if (!task.isRunning()) {
                    log.info("任务已停止，退出分析: taskId={}", task.getTaskId());
                    break;
                }
            }
        } catch (InterruptedException e) {
            log.info("分析线程被中断: taskId={}", task.getTaskId());
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.error("分析阶段异常: taskId={}", task.getTaskId(), e);
        }
    }

    public void processSingleFrameOptimized(GpuVideoTask task, CameraVo camera, FrameBytes frame) {
        try {
            FrameResult frameResult = frameAggregator.processFrame(
                camera, task.getTaskId(), frame).get(15, TimeUnit.SECONDS);

            if (frameResult == null || frameResult.getAnalysisResult() == null) {
                return;
            }

            task.getLastAnalyzedFrameNumber().set(frame.getFrameIndex());

            AnalysisResultVo result = frameResult.getAnalysisResult();

            // 总是尝试绘制和缓存，即使没有检测框（确保推流有内容）
            String redisKey = String.format("frame:%d:%d", task.getTaskId(), frame.getFrameIndex());
            try {
                Mat mat = frame.getMat();
                if (mat == null || mat.isNull()) {
                    log.warn("Mat为空，无法绘制: frame={}", frame.getFrameIndex());
                    return;
                }

                // 克隆 Mat 用于直播绘制，不影响原始图像
                Mat liveStreamMat = mat.clone();

                // 即使没有检测框也进行绘制（避免推流为空）
                if (result.getBoxes() != null && !result.getBoxes().isEmpty()) {
                    OpenCVDrawer.drawBoundingBoxesByServer(liveStreamMat, result);
                }

                byte[] processedBytes = OpenCVDrawer.matToJpegBytes(liveStreamMat);
                String base64Image = Base64.getEncoder().encodeToString(processedBytes);

                // 增加TTL到60秒，确保推流线程有足够时间读取
                RedisUtils.setCacheObject(redisKey, base64Image, Duration.ofSeconds(60));

                // 释放克隆的 Mat
                liveStreamMat.release();

                // 使用原始 Mat 转换为字节数组（结果图用）
                byte[] originalBytes = frame.getJpegBytes();
                if (originalBytes == null) {
                    originalBytes = OpenCVDrawer.matToJpegBytes(mat);
                }

                // 只有有检测结果时才发布事件
                if (result.getBoxes() != null && !result.getBoxes().isEmpty()) {
                    SpringUtils.context().publishEvent(new AiVideoNotificationEvent(
                            camera.getCameraId(), task.getTaskId(), result,
                            originalBytes, processedBytes, frame.getFrameIndex()));

                    log.debug("帧处理完成: frame={}, boxes={}, taskId={}",
                        frame.getFrameIndex(), result.getBoxes().size(), task.getTaskId());
                } else {
                    log.debug("帧处理完成(无检测框): frame={}, taskId={}",
                        frame.getFrameIndex(), task.getTaskId());
                }
            } catch (Exception e) {
                log.warn("Redis写入或绘制失败: key={}, err={}", redisKey, e.getMessage());
            }

            task.getLastProcessedFrameNumber().set(frame.getFrameIndex());

        } catch (TimeoutException e) {
            log.warn("单帧处理超时: frame={}, taskId={}", frame.getFrameIndex(), task.getTaskId());
        } catch (Exception e) {
            log.error("处理单帧失败: frame={}, taskId={}", frame.getFrameIndex(), task.getTaskId(), e);
        } finally {
            frame.release();
        }
    }

    private void startPushFrameWriter(GpuVideoTask task) {
        log.info("[推流写入器] 启动: taskId={}, pushWriterQueue初始大小={}, pushStreamQueue初始大小={}",
            task.getTaskId(),
            task.getPushWriterQueue() != null ? task.getPushWriterQueue().size() : -1,
            task.getPushStreamQueue() != null ? task.getPushStreamQueue().size() : -1);

        long lastWriteTime = System.currentTimeMillis();
        int transferredFrames = 0;
        long lastLogTime = System.currentTimeMillis();

        try {
            while (task.isRunning() && task.isPushStreamActive()) {
                try {
                    FrameBytes fb = task.pollFromPushWriter(100, TimeUnit.MILLISECONDS);
                    if (fb == null) {
                        // 每5秒输出一次等待日志
                        long now = System.currentTimeMillis();
                        if (now - lastLogTime > 5000) {
                            log.warn("[推流写入器] 队列为空，等待数据: taskId={}, pushWriterQueue大小={}",
                                task.getTaskId(), task.getPushWriterQueue() != null ? task.getPushWriterQueue().size() : -1);
                            lastLogTime = now;
                        }
                        Thread.sleep(10);
                        continue;
                    }

                    // 不再等待 AI 分析，直接推流原始帧或已分析的帧
                    // 如果 AI 分析完成，会从 Redis 获取绘制后的帧
                    // 如果 AI 还未完成，则推送原始帧

                    boolean offered = task.offerToPushStream(fb);
                    if (offered) {
                        transferredFrames++;
                        if (transferredFrames % 50 == 0) {
                            log.info("[推流写入器] 已转移 {} 帧: pushWriterQueue={}, pushStreamQueue={}, taskId={}",
                                transferredFrames,
                                task.getPushWriterQueue() != null ? task.getPushWriterQueue().size() : -1,
                                task.getPushStreamQueue() != null ? task.getPushStreamQueue().size() : -1,
                                task.getTaskId());
                        }
                    } else {
                        fb.release();
                        task.getTotalDroppedFrames().incrementAndGet();
                        log.warn("[推流写入器] pushStreamQueue满，丢弃帧: frame={}, taskId={}",
                            fb.getFrameIndex(), task.getTaskId());
                    }

                    long now = System.currentTimeMillis();
                    long interval = now - lastWriteTime;
                    if (interval < 33) {
                        Thread.sleep(33 - interval);
                    }
                    lastWriteTime = System.currentTimeMillis();

                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    log.error("推流写入器异常: taskId={}", task.getTaskId(), e);
                    Thread.sleep(100);
                }
            }
        } catch (Exception e) {
            log.error("推流写入器线程异常: taskId={}", task.getTaskId(), e);
        } finally {
            log.info("推流写入器退出: taskId={}, 总转移={}", task.getTaskId(), transferredFrames);
        }
    }

    private void pushEncoderStage(GpuVideoTask task, String pushUrl) {
        log.info("[推流编码器] 开始启动: taskId={}, pushUrl={}, isRunning={}, isPushStreamActive={}",
            task.getTaskId(), maskSensitiveInfo(pushUrl), task.isRunning(), task.isPushStreamActive());

        while (task.isRunning() && task.isPushStreamActive() && !Thread.currentThread().isInterrupted()) {
            FFmpegFrameRecorder recorder = null;

            try {
                if (task.getPushStreamQueue() == null) {
                    log.error("推流队列未初始化: taskId={}", task.getTaskId());
                    Thread.sleep(1000);
                    continue;
                }

                log.info("启动JavaCV推流编码器: taskId={}, 队列大小={}, pushUrl={}",
                    task.getTaskId(), task.getPushStreamQueueSize(), maskSensitiveInfo(pushUrl));

                // 创建JavaCV FFmpegFrameRecorder
                recorder = new FFmpegFrameRecorder(pushUrl, 1920, 1080);

                // 基本配置
                recorder.setFormat("flv");
                recorder.setFrameRate(ffmpegFps);
                recorder.setPixelFormat(avutil.AV_PIX_FMT_YUV420P);

                // 尝试使用NVENC硬件编码（降级版JavaCV 1.5.9兼容NVENC API 12.1）
                boolean useNvenc = false;
                try {
                    if (avcodec.avcodec_find_encoder_by_name("h264_nvenc") != null) {
                        recorder.setVideoCodec(avcodec.AV_CODEC_ID_H264);
                        recorder.setVideoCodecName("h264_nvenc");
                        // 使用较旧的preset命名（兼容API 12.1）
                        recorder.setVideoOption("preset", "llhp");  // low-latency high-performance
                        recorder.setVideoOption("rc", "cbr");
                        recorder.setVideoOption("zerolatency", "1");
                        recorder.setVideoBitrate(2000000);
                        useNvenc = true;
                        log.info("启用NVENC硬件编码(API 12.1): taskId={}", task.getTaskId());
                    }
                } catch (Exception e) {
                    log.warn("NVENC检测失败，回退到软件编码: {}", e.getMessage());
                }

                if (!useNvenc) {
                    recorder.setVideoCodec(avcodec.AV_CODEC_ID_H264);
                    recorder.setVideoOption("preset", "ultrafast");
                    recorder.setVideoOption("tune", "zerolatency");
                    recorder.setVideoBitrate(2000000);
                    log.info("使用libx264软件编码: taskId={}", task.getTaskId());
                }

                recorder.setOption("flvflags", "no_duration_filesize");
                recorder.setOption("flush_packets", "1");

                log.info("[关键] 开始启动FFmpegFrameRecorder: taskId={}, 队列={}",
                    task.getTaskId(), task.getPushStreamQueueSize());
                recorder.start();
                log.info("[关键] FFmpegFrameRecorder启动成功: taskId={}", task.getTaskId());

                Process dummyProcess = createDummyProcess(task);
                task.setPushEncoderProcess(dummyProcess);

                pushStreamEncodingLoopWithJavaCV(task, recorder);

                if (!task.isRunning()) {
                    log.info("任务已停止，退出推流: taskId={}", task.getTaskId());
                    break;
                }

            } catch (Exception e) {
                log.error("JavaCV推流编码器异常: taskId={}", task.getTaskId(), e);
            } finally {
                if (recorder != null) {
                    try {
                        recorder.stop();
                        recorder.release();
                        log.info("FFmpegFrameRecorder已释放: taskId={}", task.getTaskId());
                    } catch (Exception e) {
                        log.error("释放recorder失败: taskId={}", task.getTaskId(), e);
                    }
                }

                if (task.isRunning() && task.isPushStreamActive() && !Thread.currentThread().isInterrupted()) {
                    log.info("推流编码器异常退出，2秒后重启: taskId={}", task.getTaskId());
                    sleepQuiet(2000);
                }
            }
        }

        log.info("推流编码器退出: taskId={}", task.getTaskId());
    }

    private void pushStreamEncodingLoopWithJavaCV(GpuVideoTask task, FFmpegFrameRecorder recorder) {
        log.info("[编码循环] JavaCV推流编码循环启动: taskId={}, 队列大小={}",
            task.getTaskId(), task.getPushStreamQueueSize());

        int outCount = 0;
        long lastFrameTime = System.currentTimeMillis();
        long lastStatusTime = System.currentTimeMillis();
        int redisHitCount = 0;  // Redis命中计数
        int redisMissCount = 0; // Redis未命中计数

        OpenCVFrameConverter.ToMat matConverter = new OpenCVFrameConverter.ToMat();

        try {
            while (task.isRunning() && task.isPushStreamActive()) {
                try {
                    if (task.getPushStreamQueue() == null) {
                        log.error("推流队列为null: taskId={}", task.getTaskId());
                        Thread.sleep(1000);
                        continue;
                    }

                    // 优化队列积压处理：提高阈值到250，批量丢弃旧帧
                    int queueSize = task.getPushStreamQueueSize();
                    if (queueSize > 250) {
                        int discardCount = 0;
                        // 批量丢弃，保留最新的50帧
                        while (queueSize > 50 && discardCount < 200) {
                            FrameBytes discarded = task.pollFromPushStream(1, TimeUnit.MILLISECONDS);
                            if (discarded != null) {
                                discarded.release();
                                discardCount++;
                                queueSize--;
                            } else {
                                break;
                            }
                        }
                        if (discardCount > 0) {
                            log.warn("推流队列严重积压，批量丢弃{}帧，剩余{}帧: taskId={}",
                                discardCount, queueSize, task.getTaskId());
                        }
                    }

                    FrameBytes fb = task.pollFromPushStream(100, TimeUnit.MILLISECONDS);
                    if (fb == null) {
                        if (outCount == 0) {
                            log.warn("[推流] 队列为空，等待: taskId={}, 队列大小={}",
                                task.getTaskId(), task.getPushStreamQueueSize());
                        }
                        Thread.sleep(10);
                        continue;
                    }

                    Mat mat = null;
                    boolean isDrawnFrame = false;

                    // 尝试从Redis获取绘制帧（所有帧都尝试，AI处理过的才有）
                    String redisKey = String.format("frame:%d:%d", task.getTaskId(), fb.getFrameIndex());
                    try {
                        if (RedisUtils.hasKey(redisKey)) {
                            Object obj = RedisUtils.getCacheObject(redisKey);
                            if (obj instanceof String) {
                                String base64Image = (String) obj;
                                byte[] imageBytes = Base64.getDecoder().decode(base64Image);
                                mat = OpenCVDrawer.jpegBytesToMat(imageBytes);
                                isDrawnFrame = true;
                                redisHitCount++;
                                if (log.isDebugEnabled()) {
                                    log.debug("从Redis获取绘制帧成功: frame={}, taskId={}",
                                        fb.getFrameIndex(), task.getTaskId());
                                }
                            }
                        } else {
                            redisMissCount++;
                            if (log.isDebugEnabled()) {
                                log.debug("Redis中无绘制帧，使用原始帧: frame={}, taskId={}",
                                    fb.getFrameIndex(), task.getTaskId());
                            }
                        }
                    } catch (Exception e) {
                        log.warn("从Redis获取处理帧失败: frame={}, err={}",
                            fb.getFrameIndex(), e.getMessage());
                    }

                    // 降级使用原始帧
                    if (mat == null) {
                        mat = fb.getMat();
                    }

                    if (mat != null && !mat.isNull()) {
                        Frame frame = matConverter.convert(mat);

                        if (frame != null) {
                            recorder.record(frame);

                            outCount++;
                            task.getTotalPushedFrames().incrementAndGet();
                            task.getLastPushedFrameNumber().set(fb.getFrameIndex());

                            // 每推送10帧输出一次日志
                            if (outCount % 10 == 0) {
                                log.info("[推流进度] 已推送{}帧, Redis命中={}, 未命中={}, taskId={}",
                                    outCount, redisHitCount, redisMissCount, task.getTaskId());
                            }
                        }
                    } else {
                        log.warn("[推流] Mat为null或invalid, frame={}, taskId={}",
                            fb.getFrameIndex(), task.getTaskId());
                    }

                    fb.release();

                    long currentTime = System.currentTimeMillis();
                    long elapsed = currentTime - lastFrameTime;
                    long targetInterval = 1000 / ffmpegFps;
                    long sleepTime = targetInterval - elapsed;

                    if (sleepTime > 0) {
                        sleepQuiet(sleepTime);
                    }

                    lastFrameTime = System.currentTimeMillis();

                    if (currentTime - lastStatusTime > 5000) {
                        int pushQueueSize = task.getPushStreamQueueSize();
                        int pushDelay = task.getLastQueuedFrameNumber().get() - task.getLastPushedFrameNumber().get();

                        // 统计绘制帧比例（根据isDrawnFrame标记）
                        log.info("[推流状态] 已推送={}, 队列={}, 延迟={}帧, Redis命中率={}/{}, taskId={}",
                            outCount, pushQueueSize, pushDelay, redisHitCount, (redisHitCount + redisMissCount), task.getTaskId());
                        lastStatusTime = currentTime;
                    }

                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    log.error("JavaCV推流编码异常: taskId={}", task.getTaskId(), e);
                    break;
                }
            }
        } catch (Exception e) {
            log.error("JavaCV推流循环异常: taskId={}", task.getTaskId(), e);
        } finally {
            if (matConverter != null) {
                try {
                    matConverter.close();
                } catch (Exception ignored) {}
            }
        }

        log.info("JavaCV推流编码循环退出: taskId={}, 总推送={}", task.getTaskId(), outCount);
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
            public boolean isAlive() { return alive && task.isRunning() && task.isPushStreamActive(); }
        };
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
        return url.replaceAll("secret=[^&]*", "secret=***")
            .replaceAll("password=[^&]*", "password=***")
            .replaceAll("token=[^&]*", "token=***");
    }

    public void cancelTask(Long taskId) {
        log.info("取消流水线任务: taskId={}", taskId);
        frameCounters.remove(taskId);

        taskExecutor.submit(() -> {
            Thread[] threads = new Thread[Thread.activeCount()];
            Thread.enumerate(threads);

            int interruptedCount = 0;
            for (Thread thread : threads) {
                if (thread != null && thread.getName() != null &&
                    thread.getName().contains(String.valueOf(taskId))) {
                    try {
                        if (thread.isAlive() && !thread.isInterrupted()) {
                            thread.interrupt();
                            interruptedCount++;
                            log.info("中断流水线线程: {}", thread.getName());
                        }
                    } catch (Exception e) {
                        log.warn("中断流水线线程失败: {}", thread.getName(), e);
                    }
                }
            }

            if (interruptedCount > 0) {
                log.info("已中断 {} 个流水线线程: taskId={}", interruptedCount, taskId);
            }
        });
    }
}
