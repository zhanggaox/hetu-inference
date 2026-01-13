//package org.dromara.ai.runtime;
//
//import ai.Ai;
//import com.google.protobuf.ByteString;
//import com.google.protobuf.util.JsonFormat;
//import lombok.extern.slf4j.Slf4j;
//import org.dromara.ai.domain.vo.CameraVo;
//import org.dromara.ai.event.AiVideoNotificationEvent;
//import org.dromara.ai.service.ICameraService;
//import org.dromara.ai.service.impl.MergeDrawResultService;
//import org.dromara.common.core.utils.SpringUtils;
//import org.dromara.common.redis.utils.RedisUtils;
//import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
//
//import javax.imageio.ImageIO;
//import java.awt.*;
//import java.awt.image.BufferedImage;
//import java.io.ByteArrayInputStream;
//import java.io.ByteArrayOutputStream;
//import java.io.InputStream;
//import java.time.Duration;
//import java.time.LocalDateTime;
//import java.time.format.DateTimeFormatter;
//import java.util.ArrayList;
//import java.util.Base64;
//import java.util.List;
//import java.util.concurrent.*;
//import java.util.concurrent.atomic.AtomicInteger;
//
///**
// * 视频管道编排器
// *
// * @author zhanggaoxue
// * @since 2025-12-22  18:10:34
// */
//@Slf4j
//public class VideoPipelineOrchestrator {
//    private final ICameraService cameraService;
//    private final FrameAggregator frameAggregator;
//    private final int redisProcessedTtl;
//    private final int baseTakeEveryN;
//    private final int ffmpegFps;
//    private final int analysisBatchSize;
//    private final ThreadPoolTaskExecutor taskExecutor;
//    private final MergeDrawResultService mergeDrawResultService;
//
//    // 视频帧计数器
//    private final ConcurrentHashMap<Long, AtomicInteger> frameCounters = new ConcurrentHashMap<>();
//
//    public VideoPipelineOrchestrator(ICameraService cameraService,
//                                     FrameAggregator frameAggregator,
//                                     int redisProcessedTtl,
//                                     int baseTakeEveryN,
//                                     int ffmpegFps,
//                                     int analysisBatchSize,
//                                     MergeDrawResultService mergeDrawResultService) {
//        this.cameraService = cameraService;
//        this.frameAggregator = frameAggregator;
//        this.redisProcessedTtl = redisProcessedTtl;
//        this.baseTakeEveryN = baseTakeEveryN;
//        this.ffmpegFps = ffmpegFps;
//        this.analysisBatchSize = analysisBatchSize;
//        this.mergeDrawResultService = mergeDrawResultService;
//
//        // 初始化线程池
//        this.taskExecutor = new ThreadPoolTaskExecutor();
//        this.taskExecutor.setCorePoolSize(10);
//        this.taskExecutor.setMaxPoolSize(20);
//        this.taskExecutor.setQueueCapacity(100);
//        this.taskExecutor.setThreadNamePrefix("VideoPipeline-");
//        this.taskExecutor.initialize();
//    }
//
//    /**
//     * 启动抽帧阶段
//     */
//    public void startFrameDecoder(GpuVideoTask task, String videoStreamUrl) {
//        task.getTaskExecutor().submit(() -> {
//            decodeStage(task, videoStreamUrl);
//        });
//    }
//
//    /**
//     * 启动分析阶段
//     */
//    public void startFrameAnalyzer(GpuVideoTask task) {
//        task.getTaskExecutor().submit(() -> {
//            analyzeStage(task);
//        });
//    }
//
//    /**
//     * 启动推流阶段
//     */
//    public void startStreamPusher(GpuVideoTask task, String pushUrl) {
//        if (!task.isBoundToChannel()) {
//            return;
//        }
//
//        log.info("启动推流阶段: taskId={}, pushUrl={}", task.getTaskId(), maskSensitiveInfo(pushUrl));
//
//        if (!task.safeStartPushStream()) {
//            log.warn("推流已在运行，跳过启动: taskId={}", task.getTaskId());
//            return;
//        }
//
//        try {
//            // 先启动推流写入器线程（从pushWriterQueue转移到pushStreamQueue）
//            Thread pushWriterThread = new Thread(() -> {
//                startPushFrameWriter(task);
//            });
//            pushWriterThread.setDaemon(true);
//            pushWriterThread.setName("PushWriter-" + task.getTaskId());
//            pushWriterThread.start();
//
//            // 等待2秒，让写入器积累一些帧
//            sleepQuiet(2000);
//
//            // 启动推流编码器线程
//            Thread pushEncoderThread = new Thread(() -> {
//                pushEncoderStage(task, pushUrl);
//            });
//            pushEncoderThread.setDaemon(true);
//            pushEncoderThread.setName("PushEncoder-" + task.getTaskId());
//            pushEncoderThread.start();
//
//            log.info("推流阶段线程已启动: taskId={}, 写入器线程={}, 编码器线程={}",
//                task.getTaskId(), pushWriterThread.getName(), pushEncoderThread.getName());
//
//        } catch (Exception e) {
//            task.safeStopPushStream();
//            log.error("启动推流管线失败: taskId={}", task.getTaskId(), e);
//            throw e;
//        }
//    }
//
//    /**
//     * 推流写入器线程
//     */
//    private void startPushFrameWriter(GpuVideoTask task) {
//        log.info("启动推流写入器: taskId={}, 写入队列大小={}, 推流队列大小={}",
//            task.getTaskId(),
//            task.getPushWriterQueue() != null ? task.getPushWriterQueue().size() : 0,
//            task.getPushStreamQueue() != null ? task.getPushStreamQueue().size() : 0);
//
//        long lastWriteTime = System.currentTimeMillis();
//        int transferredFrames = 0;
//
//        try {
//            while (task.isRunning() && task.isPushStreamActive()) {
//                try {
//                    // 从写入器队列获取帧
//                    FrameBytes fb = task.pollFromPushWriter(100, TimeUnit.MILLISECONDS);
//                    if (fb == null) {
//                        Thread.sleep(10);
//                        continue;
//                    }
//
//                    // 检查推流不能超过AI分析（最多等待3秒）
//                    int analyzedFrame = task.getLastAnalyzedFrameNumber().get();
//                    if (fb.getFrameIndex() > analyzedFrame) {
//                        // 如果推流帧号超过已分析帧号，等待
//                        int waitCount = 0;
//                        while (fb.getFrameIndex() > task.getLastAnalyzedFrameNumber().get() &&
//                            waitCount < 30 && task.isRunning() && task.isPushStreamActive()) {
//                            Thread.sleep(100);
//                            waitCount++;
//                        }
//
//                        if (fb.getFrameIndex() > task.getLastAnalyzedFrameNumber().get()) {
//                            log.warn("推流帧超过AI分析帧，丢弃帧: frame={}, analyzed={}, taskId={}",
//                                fb.getFrameIndex(), task.getLastAnalyzedFrameNumber().get(), task.getTaskId());
//                            continue;
//                        }
//                    }
//
//                    // 放入推流队列
//                    boolean offered = task.offerToPushStream(fb);
//                    if (offered) {
//                        transferredFrames++;
//                        if (transferredFrames % 100 == 0) {
//                            log.info("推流写入器已转移 {} 帧: taskId={}, 推流队列大小={}",
//                                transferredFrames, task.getTaskId(), task.getPushStreamQueueSize());
//                        }
//                    } else {
//                        task.getTotalDroppedFrames().incrementAndGet();
//                        if (task.getTotalDroppedFrames().get() % 50 == 0) {
//                            log.warn("推流队列满，丢弃帧 idx={} (总丢弃: {}), taskId={}",
//                                fb.getFrameIndex(), task.getTotalDroppedFrames().get(), task.getTaskId());
//                        }
//                    }
//
//                    // 控制转移速率（大约25fps）
//                    long now = System.currentTimeMillis();
//                    long interval = now - lastWriteTime;
//                    if (interval < 40) { // 25fps = 40ms/frame
//                        Thread.sleep(40 - interval);
//                    }
//                    lastWriteTime = System.currentTimeMillis();
//
//                } catch (InterruptedException ie) {
//                    Thread.currentThread().interrupt();
//                    break;
//                } catch (Exception e) {
//                    log.error("推流写入器异常: taskId={}", task.getTaskId(), e);
//                    Thread.sleep(100);
//                }
//            }
//        } catch (Exception e) {
//            log.error("推流写入器线程异常退出: taskId={}", task.getTaskId(), e);
//        } finally {
//            log.info("推流写入器退出: taskId={}, 总转移帧数={}, 总丢弃帧数={}",
//                task.getTaskId(), transferredFrames, task.getTotalDroppedFrames().get());
//        }
//    }
//
//    /**
//     * 解码阶段：模拟抽帧并分发到AI队列和推流队列
//     */
//    private void decodeStage(GpuVideoTask task, String videoStreamUrl) {
//        log.info("启动抽帧阶段: taskId={}, streamUrl={}", task.getTaskId(), videoStreamUrl);
//
//        frameCounters.put(task.getTaskId(), new AtomicInteger(0));
//
//        try {
//            // FFmpeg抽帧过程
//            List<String> ffmpegCmd = buildDecoderCmd(videoStreamUrl);
//            log.info("启动FFmpeg抽帧: cmd={}", String.join(" ", ffmpegCmd));
//
//            ProcessBuilder pb = new ProcessBuilder(ffmpegCmd);
//            pb.redirectErrorStream(true);
//            Process process = pb.start();
//            task.setGrabProcess(process);
//
//            InputStream in = process.getInputStream();
//            ByteArrayOutputStream buffer = new ByteArrayOutputStream(256 * 1024);
//            byte[] tmp = new byte[8192];
//            int r;
//
//            while (task.isRunning() && !Thread.currentThread().isInterrupted() && (r = in.read(tmp)) != -1) {
//                if (r > 0) buffer.write(tmp, 0, r);
//                byte[] soFar = buffer.toByteArray();
//                int start = 0;
//
//                // 解析JPEG帧
//                for (int i = 1; i < soFar.length; i++) {
//                    if (((soFar[i - 1] & 0xFF) == 0xFF) && ((soFar[i] & 0xFF) == 0xD9)) {
//                        int frameEnd = i + 1;
//                        byte[] jpeg = java.util.Arrays.copyOfRange(soFar, start, frameEnd);
//                        start = frameEnd;
//
//                        // 检查是否为有效JPEG帧
//                        if (jpeg.length < 2 || jpeg[0] != (byte) 0xFF || jpeg[1] != (byte) 0xD8) {
//                            continue; // 跳过音频帧
//                        }
//
//                        int frameIndex = task.getFrameIndex().incrementAndGet();
//                        FrameBytes frame = new FrameBytes(frameIndex, jpeg);
//
//                        // 更新最新入队帧号
//                        task.getLastQueuedFrameNumber().set(frameIndex);
//
//                        // AI分析队列（固定每baseTakeEveryN帧分析一次）
//                        if (task.shouldProcessFrame(frameIndex)) {
//                            boolean offered = task.getAiQueue().offer(frame, 100, TimeUnit.MILLISECONDS);
//                            if (!offered) {
//                                log.warn("AI队列满，丢弃帧 idx={} taskId={}", frameIndex, task.getTaskId());
//                            }
//                        }
//
//                        // 推流写入器队列（所有帧都放入，供推流使用）
//                        if (task.isBoundToChannel() && task.getPushWriterQueue() != null) {
//                            boolean offered = task.offerToPushWriter(frame);
//                            if (!offered) {
//                                log.warn("推流写入队列满，丢弃帧 idx={} taskId={}",
//                                    frameIndex, task.getTaskId());
//                            }
//                        }
//                    }
//                }
//
//                // 缓冲区管理
//                if (start == 0) {
//                    buffer.reset();
//                    buffer.write(soFar, 0, soFar.length);
//                } else if (start < soFar.length) {
//                    buffer.reset();
//                    buffer.write(soFar, start, soFar.length - start);
//                } else {
//                    buffer.reset();
//                }
//
//                // 检查任务是否已停止
//                if (!task.isRunning()) {
//                    log.info("任务已停止，退出解码阶段: taskId={}", task.getTaskId());
//                    break;
//                }
//            }
//
//        } catch (Exception e) {
//            log.error("抽帧阶段异常: taskId={}", task.getTaskId(), e);
//
//            // 如果FFmpeg失败，使用模拟抽帧作为降级方案
//            log.info("使用模拟抽帧作为降级方案: taskId={}", task.getTaskId());
//            fallbackDecodeStage(task);
//        }
//    }
//
//    /**
//     * 降级帧抓取
//     */
//    private void fallbackDecodeStage(GpuVideoTask task) {
//        try {
//            while (task.isRunning()) {
//                FrameBytes frame = simulateFrameGrab(task);
//                if (frame == null) {
//                    Thread.sleep(33);
//                    continue;
//                }
//
//                // 更新最新入队帧号
//                task.getLastQueuedFrameNumber().set(frame.getFrameIndex());
//
//                // AI分析队列
//                if (task.shouldProcessFrame(frame.getFrameIndex())) {
//                    boolean offered = task.getAiQueue().offer(frame, 100, TimeUnit.MILLISECONDS);
//                    if (!offered) {
//                        log.warn("AI队列满，丢弃帧 idx={} taskId={}",
//                            frame.getFrameIndex(), task.getTaskId());
//                    }
//                }
//
//                // 推流写入器队列
//                if (task.isBoundToChannel() && task.getPushWriterQueue() != null) {
//                    boolean offered = task.offerToPushWriter(frame);
//                    if (!offered) {
//                        log.warn("推流写入队列满，丢弃帧 idx={} taskId={}",
//                            frame.getFrameIndex(), task.getTaskId());
//                    }
//                }
//
//                Thread.sleep(33);
//            }
//        } catch (InterruptedException e) {
//            Thread.currentThread().interrupt();
//            log.info("模拟抽帧线程被中断: taskId={}", task.getTaskId());
//        } catch (Exception e) {
//            log.error("模拟抽帧阶段异常: taskId={}", task.getTaskId(), e);
//        }
//    }
//
//    /**
//     * 分析阶段：批量处理AI分析
//     */
//    private void analyzeStage(GpuVideoTask task) {
//        log.info("启动分析阶段: taskId={}", task.getTaskId());
//
//        try {
//            CameraVo camera = cameraService.getCameraById(task.getCameraId());
//
//            while (task.isRunning() && !Thread.currentThread().isInterrupted()) {
//                // 收集一批帧（最多analysisBatchSize个）
//                List<FrameBytes> batchFrames = new ArrayList<>();
//                for (int i = 0; i < analysisBatchSize; i++) {
//                    FrameBytes frame = task.getAiQueue().poll(500, TimeUnit.MILLISECONDS);
//                    if (frame == null) {
//                        if (i == 0) {
//                            Thread.sleep(50); // 队列为空，短暂等待
//                        }
//                        break;
//                    }
//                    batchFrames.add(frame);
//                }
//
//                if (batchFrames.isEmpty()) {
//                    continue;
//                }
//
//                // 并行处理每帧
//                batchFrames.forEach(frame -> {
//                    task.getFrameAnalysisExecutor().submit(() -> {
//                        processSingleFrame(task, camera, frame);
//                    });
//                });
//
//                // 检查任务是否已停止
//                if (!task.isRunning()) {
//                    log.info("任务已停止，退出分析阶段: taskId={}", task.getTaskId());
//                    break;
//                }
//            }
//        } catch (InterruptedException e) {
//            log.info("分析线程被中断: taskId={}", task.getTaskId());
//            Thread.currentThread().interrupt();
//        } catch (Exception e) {
//            log.error("分析阶段异常: taskId={}", task.getTaskId(), e);
//        }
//    }
//
//    /**
//     * 推流阶段：编码并推送视频流
//     */
//    private void pushStage(GpuVideoTask task, String pushUrl) {
//        log.info("启动推流阶段: taskId={}, pushUrl={}", task.getTaskId(),
//            maskSensitiveInfo(pushUrl));
//
//        if (!task.safeStartPushStream()) {
//            log.warn("推流已在运行，跳过启动: taskId={}", task.getTaskId());
//            return;
//        }
//
//        // 启动推流编码器
//        task.getTaskExecutor().submit(() -> {
//            pushEncoderStage(task, pushUrl);
//        });
//    }
//
//    /**
//     * 推流编码器阶段
//     */
//    private void pushEncoderStage(GpuVideoTask task, String pushUrl) {
//        while (task.isRunning() && task.isPushStreamActive() && !Thread.currentThread().isInterrupted()) {
//            Process pushProcess = null;
//
//            try {
//                // 检查队列是否初始化
//                if (task.getPushStreamQueue() == null) {
//                    log.error("推流队列未初始化，无法启动推流编码器: taskId={}", task.getTaskId());
//                    Thread.sleep(1000);
//                    continue;
//                }
//
//                log.info("启动推流编码器: taskId={}, 推流队列大小={}",
//                    task.getTaskId(), task.getPushStreamQueueSize());
//
//                // 构建并启动FFmpeg命令
//                List<String> cmd = buildPushFFmpegCmd(pushUrl);
//                ProcessBuilder pb = new ProcessBuilder(cmd);
//                pb.redirectErrorStream(true);
//                pushProcess = pb.start();
//                task.setPushEncoderProcess(pushProcess);
//
//                Thread.sleep(200);
//                if (!pushProcess.isAlive()) {
//                    int exitCode = pushProcess.exitValue();
//                    log.error("FFmpeg进程立即退出，退出码: {} taskId={}", exitCode, task.getTaskId());
//                    continue;
//                }
//
//                // 启动日志读取线程
//                startFfmpegLogReader(task, pushProcess);
//
//                // 推流主循环
//                pushStreamEncodingLoop(task, pushProcess);
//
//                // 检查任务是否已停止
//                if (!task.isRunning()) {
//                    log.info("任务已停止，退出推流编码阶段: taskId={}", task.getTaskId());
//                    break;
//                }
//
//            } catch (Exception e) {
//                log.error("推流编码器异常: taskId={}", task.getTaskId(), e);
//            } finally {
//                if (pushProcess != null) {
//                    try {
//                        pushProcess.destroyForcibly();
//                        pushProcess.waitFor(1, TimeUnit.SECONDS);
//                    } catch (Exception ignored) {
//                    }
//                }
//
//                if (task.isRunning() && task.isPushStreamActive() && !Thread.currentThread().isInterrupted()) {
//                    log.info("推流编码器异常退出，3秒后重启: taskId={}", task.getTaskId());
//                    sleepQuiet(3000);
//                }
//            }
//        }
//
//        log.info("推流编码器退出: taskId={}", task.getTaskId());
//    }
//
//    /**
//     * 推流编码主循环
//     */
//    private void pushStreamEncodingLoop(GpuVideoTask task, Process pushProcess) {
//        log.info("推流编码循环启动: taskId={}, 推流队列大小={}",
//            task.getTaskId(), task.getPushStreamQueueSize());
//
//        int outCount = 0;
//        long lastFrameTime = System.currentTimeMillis();
//        long lastStatusTime = System.currentTimeMillis();
//
//        try (var ffmpegInput = pushProcess.getOutputStream()) {
//            while (task.isRunning() && task.isPushStreamActive()) {
//                try {
//                    // 检查队列是否可用
//                    if (task.getPushStreamQueue() == null) {
//                        log.error("推流队列为null，等待恢复: taskId={}", task.getTaskId());
//                        Thread.sleep(1000);
//                        continue;
//                    }
//
//                    // 当队列积压超过200帧，主动丢掉最旧的，避免推流延迟
//                    if (task.getPushStreamQueueSize() > 200) {
//                        FrameBytes discarded = task.pollFromPushStream(10, TimeUnit.MILLISECONDS);
//                        if (discarded != null) {
//                            log.warn("推流队列积压过多，丢弃旧帧 idx={}, taskId={}",
//                                discarded.getFrameIndex(), task.getTaskId());
//                        }
//                    }
//
//                    FrameBytes fb = task.pollFromPushStream(100, TimeUnit.MILLISECONDS);
//                    if (fb == null) {
//                        // 如果队列为空，可能是写入器还没启动或故障
//                        if (outCount == 0) {
//                            log.info("推流队列为空，等待写入器提供帧: taskId={}", task.getTaskId());
//                        }
//                        Thread.sleep(10);
//                        continue;
//                    }
//
//                    byte[] toPush = fb.getJpegBytes();
//
//                    // 每baseTakeEveryN帧从Redis获取一次分析结果
//                    if (fb.getFrameIndex() % baseTakeEveryN == 0) {
//                        String redisKey = String.format("frame:%d:%d", task.getTaskId(), fb.getFrameIndex());
//                        try {
//                            if (RedisUtils.hasKey(redisKey)) {
//                                Object obj = RedisUtils.getCacheObject(redisKey);
//                                if (obj instanceof String) {
//                                    String base64Image = (String) obj;
//                                    byte[] decodedBytes = Base64.getDecoder().decode(base64Image);
//                                    toPush = decodedBytes;
//                                }
//                                log.debug("Redis 命中: key={}, frameIndex={}", redisKey, fb.getFrameIndex());
//                            } else {
//                                log.debug("Redis 未命中: key={}, frameIndex={}", redisKey, fb.getFrameIndex());
//                            }
//                        } catch (Exception e) {
//                            // 静默处理
//                        }
//                    }
//
//                    // 写入FFmpeg
//                    ffmpegInput.write(toPush);
//                    ffmpegInput.flush();
//                    outCount++;
//                    task.getTotalPushedFrames().incrementAndGet();
//
//                    task.getLastPushedFrameNumber().set(fb.getFrameIndex());
//
//                    // 固定帧率控制（25fps）
//                    long currentTime = System.currentTimeMillis();
//                    long elapsed = currentTime - lastFrameTime;
//                    long targetFrameInterval = 33; // 30fps
//                    long sleepTime = targetFrameInterval - elapsed;
//
//                    if (sleepTime > 0) {
//                        sleepQuiet(sleepTime);
//                    }
//
//                    lastFrameTime = System.currentTimeMillis();
//
//                    // 状态报告
//                    if (currentTime - lastStatusTime > 3000) {
//                        int queueSize = task.getPushStreamQueueSize();
//                        int pushDelay = task.getLastQueuedFrameNumber().get() - task.getLastPushedFrameNumber().get();
//                        int aiDelay = task.getLastQueuedFrameNumber().get() - task.getLastAnalyzedFrameNumber().get();
//
//                        log.info("推流状态: 已推送={}, 队列={}, 推流延迟={}帧, AI延迟={}帧, taskId={}",
//                            outCount, queueSize, pushDelay, aiDelay, task.getTaskId());
//                        lastStatusTime = currentTime;
//                    }
//
//                } catch (InterruptedException ie) {
//                    Thread.currentThread().interrupt();
//                    break;
//                } catch (Exception e) {
//                    log.error("推流编码循环异常: taskId={}", task.getTaskId(), e);
//                    break;
//                }
//            }
//        } catch (Exception e) {
//            log.error("获取FFmpeg输出流失败: taskId={}", task.getTaskId(), e);
//        }
//
//        log.info("推流编码循环退出: taskId={}, 总推送帧数={}", task.getTaskId(), outCount);
//    }
//
//    /**
//     * 处理单帧分析结果
//     */
//    private void processSingleFrame(GpuVideoTask task, CameraVo camera, FrameBytes frame) {
//        try {
//            // 使用帧聚合器处理单帧（超时30秒）
//            FrameResult frameResult = frameAggregator.processFrame(
//                camera, task.getTaskId(), frame).get(30, TimeUnit.SECONDS);
//
//            if (frameResult == null || frameResult.getNewResult() == null) {
//                return;
//            }
//
//            // 更新最后分析帧号
//            task.getLastAnalyzedFrameNumber().set(frame.getFrameIndex());
//
//            // 写入Redis缓存
//            if (!frameResult.getNewResult().getBoxes().isEmpty()) {
//                String redisKey = String.format("frame:%d:%d", task.getTaskId(), frame.getFrameIndex());
//                try {
//                    // 将处理后的图像转换为base64
//                    byte[] processedImage = frame.getJpegBytes();
//                    // 图像服务绘制
//                    processedImage = mergeDrawResultService.processFrameBytesDirectly(processedImage, frameResult.getNewResult());
//                    String base64Image = Base64.getEncoder().encodeToString(processedImage);
//                    RedisUtils.setCacheObject(redisKey, base64Image, Duration.ofSeconds(redisProcessedTtl));
//
//                    // 发布帧事件日志记录及消息通知
//                    SpringUtils.context().publishEvent(new AiVideoNotificationEvent(
//                            camera.getCameraId(), task.getTaskId(), frameResult.getOriginalResp(), frameResult.getNewResult(),
//                            frameResult.getFrameBytes().getJpegBytes(), processedImage, frame.getFrameIndex()));
//
//                    log.debug("Redis 写入成功: key={}, frameIndex={}", redisKey, frame.getFrameIndex());
//                } catch (Exception e) {
//                    log.warn("Redis 写入失败: key={}, err={}", redisKey, e.getMessage());
//                }
//            }
//
//            // 更新最后处理帧号
//            task.getLastProcessedFrameNumber().set(frame.getFrameIndex());
//
//        } catch (TimeoutException e) {
//            log.warn("单帧处理超时: frame={}, taskId={}", frame.getFrameIndex(), task.getTaskId());
//        } catch (Exception e) {
//            log.error("处理单帧失败: frame={}, taskId={}",
//                frame.getFrameIndex(), task.getTaskId(), e);
//        }
//    }
//
//    /**
//     * 帧抓取
//     */
//    private FrameBytes simulateFrameGrab(GpuVideoTask task) {
//        try {
//            int frameIndex = task.getFrameIndex().incrementAndGet();
//
//            // 生成带时间戳的测试图像
//            BufferedImage image = createTestImage(frameIndex);
//
//            // 转换为JPEG字节
//            ByteArrayOutputStream baos = new ByteArrayOutputStream();
//            ImageIO.write(image, "jpg", baos);
//            byte[] jpegBytes = baos.toByteArray();
//
//            // 记录帧统计
//            AtomicInteger counter = frameCounters.get(task.getTaskId());
//            if (counter != null) {
//                counter.incrementAndGet();
//            }
//
//            return new FrameBytes(frameIndex, jpegBytes);
//        } catch (Exception e) {
//            log.error("模拟帧抓取失败: taskId={}", task.getTaskId(), e);
//            return null;
//        }
//    }
//
//    /**
//     * 创建测试图像
//     */
//    private BufferedImage createTestImage(int frameIndex) {
//        int width = 640;
//        int height = 480;
//        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
//
//        Graphics2D g2d = image.createGraphics();
//
//        // 背景色
//        g2d.setColor(Color.BLACK);
//        g2d.fillRect(0, 0, width, height);
//
//        // 绘制帧信息
//        g2d.setColor(Color.WHITE);
//        g2d.setFont(new Font("Arial", Font.BOLD, 20));
//
//        String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss.SSS"));
//        String text = String.format("Frame: %d | Time: %s", frameIndex, time);
//        g2d.drawString(text, 20, 40);
//
//        // 绘制随机矩形模拟物体检测
//        g2d.setColor(Color.GREEN);
//        for (int i = 0; i < 3; i++) {
//            int x = 50 + i * 150;
//            int y = 100;
//            int w = 80;
//            int h = 60;
//            g2d.drawRect(x, y, w, h);
//            g2d.drawString("Object " + i, x, y - 5);
//        }
//
//        g2d.dispose();
//        return image;
//    }
//
//    /**
//     * 构建解码器命令
//     */
//    private List<String> buildDecoderCmd(String videoStreamUrl) {
//        List<String> cmd = new ArrayList<>();
//        cmd.add("ffmpeg");
//        cmd.add("-hide_banner");
//        cmd.add("-loglevel");
//        cmd.add("error");
//        cmd.add("-rw_timeout");
//        cmd.add("5000000");
//
//        if (videoStreamUrl.toLowerCase().startsWith("rtsp://")) {
//            cmd.add("-rtsp_transport");
//            cmd.add("tcp");
//        }
//
//        cmd.add("-i");
//        cmd.add(videoStreamUrl);
//
//        // 固定帧率
//        cmd.addAll(List.of("-vf", "fps=" + ffmpegFps));
//        cmd.addAll(List.of("-f", "image2pipe", "-vcodec", "mjpeg", "-q:v", "3", "-"));
//
//        return cmd;
//    }
//
//    /**
//     * 构建推流FFmpeg命令
//     */
//    private List<String> buildPushFFmpegCmd(String pushUrl) {
//        List<String> cmd = new ArrayList<>();
//        cmd.add("ffmpeg");
//        cmd.add("-hide_banner");
//        cmd.add("-loglevel");
//        cmd.add("warning");
//
//        cmd.addAll(List.of("-f", "image2pipe", "-vcodec", "mjpeg", "-i", "-"));
//        cmd.addAll(List.of("-avioflags", "direct", "-r", String.valueOf(ffmpegFps), "-pix_fmt", "yuv420p"));
//
//        // 尝试使用硬件编码
//        if (checkNvencAvailable()) {
//            cmd.addAll(List.of("-c:v", "h264_nvenc", "-preset", "p3", "-b:v", "1.5M"));
//        } else {
//            cmd.addAll(List.of("-c:v", "libx264", "-preset", "veryfast", "-b:v", "1.5M"));
//        }
//
//        cmd.addAll(List.of("-f", "flv", "-flush_packets", "1", pushUrl));
//
//        return cmd;
//    }
//
//    /**
//     * 启动FFmpeg日志读取器
//     */
//    private void startFfmpegLogReader(GpuVideoTask task, Process pushProcess) {
//        Thread logReader = new Thread(() -> {
//            try (var reader = new java.io.BufferedReader(
//                new java.io.InputStreamReader(pushProcess.getInputStream()))) {
//                String line;
//                while ((line = reader.readLine()) != null &&
//                    task.isRunning() && task.isPushStreamActive()) {
//                    if (line.contains("error") || line.contains("Error") || line.contains("failed")) {
//                        log.error("[FFmpegPush] taskId={}, {}", task.getTaskId(), line);
//                    }
//                }
//            } catch (Exception e) {
//                // 静默处理
//            }
//        });
//        logReader.setDaemon(true);
//        logReader.setName("FFmpeg-Log-" + task.getTaskId());
//        logReader.start();
//    }
//
//    /**
//     * 检查NVENC可用性
//     */
//    private boolean checkNvencAvailable() {
//        try {
//            Process p = new ProcessBuilder("ffmpeg", "-encoders").start();
//            try (java.io.BufferedReader br = new java.io.BufferedReader(
//                new java.io.InputStreamReader(p.getInputStream()))) {
//                String line;
//                while ((line = br.readLine()) != null) {
//                    if (line.contains("h264_nvenc")) return true;
//                }
//            }
//            p.waitFor(1, TimeUnit.SECONDS);
//        } catch (Exception ignored) {
//        }
//        return false;
//    }
//
//    /**
//     * 休眠
//     */
//    private void sleepQuiet(long ms) {
//        try {
//            Thread.sleep(ms);
//        } catch (InterruptedException ignored) {
//            Thread.currentThread().interrupt();
//        }
//    }
//
//    /**
//     * 掩码敏感信息
//     */
//    private String maskSensitiveInfo(String url) {
//        if (url == null) return "null";
//        return url.replaceAll("secret=[^&]*", "secret=***")
//            .replaceAll("password=[^&]*", "password=***")
//            .replaceAll("token=[^&]*", "token=***");
//    }
//
//    /**
//     * 取消指定任务
//     */
//    public void cancelTask(Long taskId) {
//        log.info("取消流水线任务: taskId={}", taskId);
//
//        // 从帧计数器中移除
//        frameCounters.remove(taskId);
//
//        // 中断可能正在进行的处理
//        taskExecutor.submit(() -> {
//            // 查找并中断与该任务相关的线程
//            Thread[] threads = new Thread[Thread.activeCount()];
//            Thread.enumerate(threads);
//
//            int interruptedCount = 0;
//            for (Thread thread : threads) {
//                if (thread != null && thread.getName() != null &&
//                    thread.getName().contains(String.valueOf(taskId))) {
//                    try {
//                        if (thread.isAlive() && !thread.isInterrupted()) {
//                            thread.interrupt();
//                            interruptedCount++;
//                            log.info("中断流水线线程: {}", thread.getName());
//                        }
//                    } catch (Exception e) {
//                        log.warn("中断流水线线程失败: {}", thread.getName(), e);
//                    }
//                }
//            }
//
//            if (interruptedCount > 0) {
//                log.info("已中断 {} 个流水线线程: taskId={}", interruptedCount, taskId);
//            }
//        });
//    }
//}
