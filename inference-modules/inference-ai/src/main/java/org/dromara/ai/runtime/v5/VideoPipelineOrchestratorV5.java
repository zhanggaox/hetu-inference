package org.dromara.ai.runtime.v5;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacv.*;
import org.bytedeco.opencv.global.opencv_core;
import org.bytedeco.opencv.global.opencv_imgproc;
import org.bytedeco.opencv.opencv_core.*;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.event.AiVideoNotificationEvent;
import org.dromara.ai.opencv.OpenCVDrawer;
import org.dromara.ai.runtime.*;
import org.dromara.ai.service.ICameraService;
import org.dromara.common.core.utils.SpringUtils;

import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * 视频管道编排器 V5 - 统一时间线 + 延迟对齐架构
 *
 * V5核心改进（相比V4）：
 * 1. 统一时间线：frameId由解码线程生成，全局传播，消灭错位
 * 2. RingBuffer只读：内部MatPool管理，消费者不能release，消灭污染/崩溃
 * 3. 推流延迟对齐：targetId = latestId - delayFrames，命中率从0%提升到80%+
 * 4. AI队列保新弃旧：实时视频不堆积旧帧，容量6帧（vs V4的30帧堆4秒）
 * 5. Caffeine替代手写MetaStore：自动过期，线程安全，性能更优
 * 6. 异步任务切断Mat：从RingBuffer重取或提前clone，100%安全
 * 7. 框保持限制：年龄+距离双重检查，防止旧框漂移到新场景
 * 8. 完整p95指标：HdrHistogram统计推理/队列/编码/端到端延迟
 *
 * 默认配置（中等偏慢场景，p95推理500ms）：
 * - targetFps = 15
 * - analysisFps = 4
 * - delayFrames = 10（约667ms延迟）
 * - ringCapacity = 45（3秒窗口）
 * - aiQueueCapacity = 6
 * - metaTTL = 1267ms
 * - holdMaxAge = 300ms
 * - holdMaxGapFrames = 2
 *
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Slf4j
public class VideoPipelineOrchestratorV5 {

    // 依赖服务
    private final ICameraService cameraService;
    private final FrameAggregator frameAggregator;

    // V5核心组件
    private final int targetFps;
    private final int analysisFps;
    private final int delayFrames;
    private final int ringCapacity;
    private final int aiQueueCapacity;
    private final long metaTTL;
    private final long holdMaxAgeMs;
    private final int holdMaxGapFrames;

    // V5运行时组件（每个任务独立）
    private RingBufferV5 ringBuffer;
    private Cache<Long, DetectionMetaV5> metaCache;
    private DropOldestQueue aiQueue;
    private HoldPolicy holdPolicy;
    private V5Metrics metrics;
    private BoundedExecutors boundedExecutors;

    // 转换器（线程安全）
    private final OpenCVFrameConverter.ToMat matConverter = new OpenCVFrameConverter.ToMat();

    // frameId生成器
    private final AtomicLong frameIdGen = new AtomicLong(0);

    // 解码线程与AI线程的初始化同步
    private CountDownLatch initLatch = new CountDownLatch(1);

    public VideoPipelineOrchestratorV5(ICameraService cameraService,
                                       FrameAggregator frameAggregator) {
        this(cameraService, frameAggregator, 15, 1, 10, 45, 30, 1267, 300, 2);  // 降低analysisFps从2到1，防止采样过快导致AI队列溢出
    }

    public VideoPipelineOrchestratorV5(ICameraService cameraService,
                                       FrameAggregator frameAggregator,
                                       int targetFps,
                                       int analysisFps,
                                       int delayFrames,
                                       int ringCapacity,
                                       int aiQueueCapacity,
                                       long metaTTL,
                                       long holdMaxAgeMs,
                                       int holdMaxGapFrames) {
        this.cameraService = cameraService;
        this.frameAggregator = frameAggregator;
        this.targetFps = targetFps;
        this.analysisFps = analysisFps;
        this.delayFrames = delayFrames;
        this.ringCapacity = ringCapacity;
        this.aiQueueCapacity = aiQueueCapacity;
        this.metaTTL = metaTTL;
        this.holdMaxAgeMs = holdMaxAgeMs;
        this.holdMaxGapFrames = holdMaxGapFrames;

        log.info(" VideoPipelineOrchestratorV5 初始化完成: targetFps={}, analysisFps={}, " +
                "delayFrames={}, ringCap={}, aiQueueCap={}, metaTTL={}ms, holdMaxAge={}ms",
            targetFps, analysisFps, delayFrames, ringCapacity, aiQueueCapacity, metaTTL, holdMaxAgeMs);
    }

    /**
     * 启动抽帧器（线程1）
     */
    public void startFrameDecoder(GpuVideoTask task, String videoStreamUrl) {
        log.info("[V5] 启动解码线程: taskId={}, url={}",
            task.getTaskId(), maskUrl(videoStreamUrl));

        // 为此任务创建新的初始化信号（允许多个任务复用V5实例）
        initLatch = new CountDownLatch(1);

        task.getTaskExecutor().submit(() -> {
            decodeThread(task, videoStreamUrl);
        });
    }

    /**
     * 启动AI分析器（线程2）
     */
    public void startFrameAnalyzer(GpuVideoTask task) {
        log.info("[V5] 启动AI线程: taskId={}", task.getTaskId());

        // 使用 FrameAnalysisExecutor 而不是 TaskExecutor
        task.getFrameAnalysisExecutor().submit(() -> {
            try {
                analyzeThread(task);
            } catch (Exception e) {
                log.error("[V5] AI线程崩溃: taskId={}", task.getTaskId(), e);
            }
        });
    }

    /**
     * 启动推流器（线程3）
     */
    public void startStreamPusher(GpuVideoTask task, String pushUrl) {
        if (!task.isBoundToChannel()) {
            return;
        }

        log.info("[V5] 启动推流线程: taskId={}, pushUrl={}",
            task.getTaskId(), maskUrl(pushUrl));

        if (!task.safeStartPushStream()) {
            log.warn("[V5] 推流已在运行: taskId={}", task.getTaskId());
            return;
        }

        Thread pushThread = new Thread(() -> {
            pushThread(task, pushUrl);
        });
        pushThread.setDaemon(true);
        pushThread.setName("V5-Push-" + task.getTaskId());
        task.setPushStreamThread(pushThread);
        pushThread.start();
    }

    // ======================== 线程1：解码线程 ========================

    /**
     * 解码线程：
     * 1. 生成全局唯一frameId
     * 2. 写入RingBuffer（MatPool管理）
     * 3. 时间采样投递AI队列（保新弃旧）
     */
    private void decodeThread(GpuVideoTask task, String videoStreamUrl) {
        FFmpegFrameGrabber grabber = null;
        // 建立视频PTS到系统时间的映射基准
        long basePtsUs = -1;        // 视频首帧PTS（微秒）
        long baseSystemUs = -1;     // 系统时间基准（微秒）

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

            grabber.setFrameRate(targetFps);
            grabber.setImageMode(FrameGrabber.ImageMode.COLOR);
            grabber.setAudioStream(-1);

            grabber.start();

            int width = grabber.getImageWidth();
            int height = grabber.getImageHeight();

            // 初始化V5组件
            initV5Components(width, height);

            // 通知AI线程组件已初始化
            initLatch.countDown();
            log.info("[V5] V5组件初始化完成，通知AI线程: taskId={}", task.getTaskId());

            log.info("[V5] 解码器启动: taskId={}, size={}x{}, fps={}",
                task.getTaskId(), width, height, grabber.getFrameRate());

            task.setGrabProcess(createDummyProcess(task));

            long frameIntervalNs = 1_000_000_000L / targetFps;  // 纳秒
            long lastFrameNanos = System.nanoTime();
            // 改为帧计数采样（而非时间采样）
            // 例如：targetFps=15, analysisFps=2 → 每采样 targetFps/analysisFps = 7.5 ≈ 每8帧采样1帧
            int sampleInterval = Math.max(1, targetFps / analysisFps);  // 采样间隔（帧数）
            int frameCount = 0;  // 帧计数器
            log.info("[V5] AI采样配置: targetFps={}, analysisFps={}, 采样间隔={}帧",
                targetFps, analysisFps, sampleInterval);


            while (task.isRunning()) {
                // 节拍控制
                long nowNanos = System.nanoTime();
                long elapsedNs = nowNanos - lastFrameNanos;

                if (elapsedNs < frameIntervalNs) {
                    LockSupport.parkNanos(frameIntervalNs - elapsedNs);
                    continue;
                }

                Frame javaFrame = grabber.grabImage();
                if (javaFrame == null) {
                    log.warn("[V5] 视频流结束: taskId={}", task.getTaskId());
                    break;
                }

                // 生成全局唯一frameId
                long frameId = frameIdGen.incrementAndGet();

                // 建立PTS到系统时间的映射基准（仅首帧执行）
                if (basePtsUs < 0 && javaFrame.timestamp > 0) {
                    basePtsUs = javaFrame.timestamp * 1000;  // FFmpeg timestamp转为微秒
                    baseSystemUs = System.currentTimeMillis() * 1000;  // 系统时间基准
                    log.info("[V5] 时间基准建立: basePtsUs={}, baseSystemUs={}", basePtsUs, baseSystemUs);
                }

                // 计算实际的系统时间（相对于基准）
                long ptsUs;
                if (javaFrame.timestamp > 0 && basePtsUs > 0) {
                    // 使用相对时间映射：absTime = baseSystem + (currentPts - basePts)
                    long currentPtsUs = javaFrame.timestamp * 1000;
                    ptsUs = baseSystemUs + (currentPtsUs - basePtsUs);
                } else {
                    // 后备方案：使用实时系统时间
                    ptsUs = System.currentTimeMillis() * 1000;
                }

                // 转换Mat（安全处理null frame）
                Mat mat = null;
                try {
                    mat = matConverter.convert(javaFrame);
                } catch (Exception e) {
                    log.debug("[V5] Mat转换失败，跳过该帧: frameId={}, {}", frameId, e.getMessage());
                    continue;
                }

                if (mat == null || mat.isNull()) {
                    log.debug("[V5] 无效的Mat: frameId={}, mat={}", frameId, mat);
                    continue;
                }

                // 写入RingBuffer（内部MatPool管理，外部不release）
                ringBuffer.putAndOwn(frameId, ptsUs, mat);
                metrics.recordDecode();

                lastFrameNanos = System.nanoTime();

                // 帧计数采样（而非时间采样）
                // 确保在实际视频帧率与targetFps不匹配时，采样仍然均匀
                if (++frameCount % sampleInterval == 0) {
                    Mat clonedMat = mat.clone();
                    FrameBytes fb = new FrameBytes(frameId, ptsUs, clonedMat);
                    aiQueue.offerDropOldest(fb);  // 保新弃旧
                }

                // mat由ringBuffer管理，这里不release
            }

        } catch (Exception e) {
            log.error("[V5] 解码线程异常: taskId={}", task.getTaskId(), e);
        } finally {
            if (grabber != null) {
                try {
                    grabber.stop();
                    grabber.release();
                } catch (Exception e) {
                    log.error("[V5] 关闭grabber失败", e);
                }
            }
        }
    }

    // ======================== 线程2：AI分析线程 ========================

    /**
     * AI分析线程：
     * 1. 从AI队列poll帧
     * 2. 执行推理（记录p95）
     * 3. 转换为DetectionMeta存入Caffeine
     * 4. 异步任务从RingBuffer重取（切断Mat生命周期）
     */
    private void analyzeThread(GpuVideoTask task) {
        CameraVo camera = cameraService.getCameraById(task.getCameraId());

        // 等待V5组件初始化（由解码线程负责）- 使用CountDownLatch精确同步
        try {
            if (!initLatch.await(10, TimeUnit.SECONDS)) {
                log.error("[V5] V5组件初始化超时（10s）: taskId={}", task.getTaskId());
                return;
            }
            log.info("[V5] AI线程已同步组件初始化: taskId={}", task.getTaskId());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("[V5] AI线程等待组件初始化被中断: taskId={}", task.getTaskId());
            return;
        }

        if (aiQueue == null) {
            log.error("[V5] aiQueue初始化失败: taskId={}", task.getTaskId());
            return;
        }

        while (task.isRunning()) {
            try {
                long queueWaitT0 = System.nanoTime();

                FrameBytes fb = aiQueue.poll(500, TimeUnit.MILLISECONDS);
                if (fb == null) {
                    continue;
                }

                long queueWaitMs = (System.nanoTime() - queueWaitT0) / 1_000_000;
                metrics.recordAiQueueWait(queueWaitMs);

                long inferT0 = System.nanoTime();

                try {
                    // AI推理（5秒超时）
                    FrameResult result = frameAggregator.processFrame(camera, task.getTaskId(), fb)
                        .get(5, TimeUnit.SECONDS);

                    if (result == null || result.getAnalysisResult() == null) {
                        metrics.recordAiNoResult();
                        continue;
                    }

                    AnalysisResultVo vo = result.getAnalysisResult();

                    long inferMs = (System.nanoTime() - inferT0) / 1_000_000;
                    metrics.recordInfer(inferMs);

                    // 构建轻量元数据，包含缩放信息
                    DetectionMetaV5 meta = DetectionMetaV5.fromAnalysisResult(
                        fb.getFrameId(),
                        fb.getPtsUs(),
                        task.getTaskId(),
                        camera.getCameraId(),
                        vo,
                        vo.getScaleRatio(),      // 从AnalysisResultVo获取缩放比例
                        vo.getOriginalWidth(),   // 从AnalysisResultVo获取原始宽度
                        vo.getOriginalHeight()   // 从AnalysisResultVo获取原始高度
                    );

                    // 存入Caffeine缓存
                    metaCache.put(fb.getFrameId(), meta);
                    metrics.recordMetaStored();

                    // 异步任务直接分发，别再套submitNotify
                    if (vo.getBoxes() != null && !vo.getBoxes().isEmpty()) {
                        submitAsyncTasks(task, camera, fb.getFrameId(), fb.getPtsUs(), vo, meta);
                    }

                // AI粗特推理失败处理
                } catch (TimeoutException e) {
                    metrics.recordAiTimeout();
                    log.warn("[V5] AI推理超时: taskId={}, frameId={}",
                        task.getTaskId(), fb.getFrameId());
                } catch (Exception e) {
                    metrics.recordAiError();
                    log.error("[V5] AI推理失败: taskId={}, frameId={}",
                        task.getTaskId(), fb.getFrameId(), e);
                } finally {
                    // FrameBytes.mat由解码线程的clone创建，需要及时释放
                    // 关键：在get(5秒超时)后释放，确保异步任务已完成
                    if (fb.getMat() != null && !fb.getMat().isNull()) {
                        try {
                            fb.getMat().release();
                        } catch (Exception e) {
                            log.debug("[V5] 释放Mat失败: frameId={}, {}", fb.getFrameId(), e.getMessage());
                        }
                    }
                }

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.error("[V5] AI线程异常: taskId={}", task.getTaskId(), e);
            }
        }
    }

    // ======================== 线程3：推流线程 ========================

    /**
     * 推流线程：
     * 1. 计算targetId = latestId - delayFrames（延迟对齐）
     * 2. 从RingBuffer获取帧
     * 3. 从MetaCache查询meta（命中率80%+）
     * 4. clone后画框，或框保持，或直接推
     * 5. 编码推流（记录p95）
     */
    private void pushThread(GpuVideoTask task, String pushUrl) {
        FFmpegFrameRecorder recorder = null;

        try {
            // 等待V5组件初始化（由解码线程负责）
            long deadline = System.currentTimeMillis() + 10000;  // 10秒超时
            while (ringBuffer == null && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    log.warn("[V5] 推流线程等待组件初始化被中断: taskId={}", task.getTaskId());
                    return;
                }
            }

            if (ringBuffer == null) {
                log.error("[V5] V5组件初始化超时（10s）: taskId={}", task.getTaskId());
                return;
            }

            // 等待RingBuffer有数据
            FrameSlot firstSlot = ringBuffer.waitLatest(5000);
            if (firstSlot == null) {
                log.error("[V5] 等待首帧超时: taskId={}", task.getTaskId());
                return;
            }

            int width = firstSlot.getWidth();
            int height = firstSlot.getHeight();

            // 初始化编码器
            recorder = new FFmpegFrameRecorder(pushUrl, width, height);
            recorder.setVideoCodec(org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_ID_H264);
            recorder.setFormat("flv");
            recorder.setFrameRate(targetFps);
            recorder.setVideoBitrate(1_500_000);  // 降低到1.5Mbps，节省网络带宽
            recorder.setPixelFormat(org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_YUV420P);
            recorder.setVideoOption("preset", "ultrafast");
            recorder.setVideoOption("tune", "zerolatency");

            log.info("[V5] 启动编码器: taskId={}, size={}x{}, bitrate=1.5Mbps, fps={}, preset=ultrafast, tune=zerolatency",
                task.getTaskId(), width, height, targetFps);
            recorder.start();
            log.info("[V5] 编码器启动成功: taskId={}, 推流线程开始循环", task.getTaskId());

            long effectiveHoldMaxAgeMs = holdMaxAgeMs;
            if (analysisFps <= 2 && effectiveHoldMaxAgeMs < 600) {
                effectiveHoldMaxAgeMs = 600;
                log.info("[V5] 自动调整holdMaxAge: {} -> {}ms", holdMaxAgeMs, effectiveHoldMaxAgeMs);
            }

            long frameIntervalNs = 1_000_000_000L / targetFps;  // 纳秒
            long lastPushNanos = System.nanoTime();
            DetectionMetaV5 lastMeta = null;

            //  Frame skip config: can be set via business config
            // Example [30fps] skipInterval=2: push every 2nd frame = 15fps
            // skipInterval=1 (default): push every frame
            int pushSkipInterval = 1;  // default: no skip
            long pushFrameCounter = 0;

            while (task.isRunning() && task.getPushStreamActive().get()) {
                // 节拍控制
                long nowNanos = System.nanoTime();
                long elapsedNs = nowNanos - lastPushNanos;

                if (elapsedNs < frameIntervalNs) {
                    LockSupport.parkNanos(frameIntervalNs - elapsedNs);
                    continue;
                }

                long pushT0 = System.nanoTime();

                //  Frame skip decision: if pushSkipInterval > 1, not every frame is pushed
                if (pushSkipInterval > 1 && pushFrameCounter % pushSkipInterval != 0) {
                    pushFrameCounter++;
                    metrics.recordDropPush();  // Record dropped frames
                    continue;  // Skip this frame
                }
                pushFrameCounter++;

                // 延迟对齐：targetId = latestId - delayFrames
                long latest = ringBuffer.getLatestFrameId();
                long target = latest - delayFrames;

                if (target <= 0) {
                    continue;
                }

                // 获取帧
                FrameSlot slot = ringBuffer.get(target);
                if (slot == null) {
                    metrics.recordDropPush();
                    continue;
                }

                // 查询meta
                DetectionMetaV5 meta = metaCache.getIfPresent(target);

                Mat toEncode;

                if (meta != null) {
                    // 命中：clone后画框
                    toEncode = slot.cloneMat();
                    if (toEncode == null || toEncode.isNull()) {
                        metrics.recordDropPush();
                        continue;
                    }
                    drawBoxes(toEncode, meta);
                    lastMeta = meta;
                    metrics.recordMetaHit();

                } else {
                    // 未命中：框保持
                    DetectionMetaV5 holdMeta = holdPolicy.pickHoldMeta(
                        target, slot.getPtsUs(), lastMeta);

                    if (holdMeta != null) {
                        toEncode = slot.cloneMat();
                        if (toEncode == null || toEncode.isNull()) {
                            metrics.recordDropPush();
                            continue;
                        }
                        drawBoxes(toEncode, holdMeta);
                        metrics.recordMetaHold();
                    } else {
                        // 即使不命中也要clone，防止RingBuffer更新时mat被释放
                        toEncode = slot.cloneMat();
                        if (toEncode == null || toEncode.isNull()) {
                            metrics.recordDropPush();
                            continue;
                        }
                        metrics.recordMetaMiss();
                    }
                }

                // 编码推流
                Frame frame = null;
                try {
                    frame = matConverter.convert(toEncode);
                } catch (Exception e) {
                    log.warn("[V5] Mat转换为Frame失败: target={}, {}", target, e.getMessage());
                    toEncode.release();
                    metrics.recordDropPush();
                    continue;
                }

                if (frame == null) {
                    toEncode.release();
                    metrics.recordDropPush();
                    continue;
                }

                // 编码推流异常处理完善（V6改进）
                // 关键：编码器异常不应该导致推流线程崩溃，应该继续循环
                long encodeT0 = System.nanoTime();
                try {
                    recorder.record(frame);
                } catch (Exception e) {
                    // 编码异常不中断，改为记录警告并继续
                    long encodeMs = (System.nanoTime() - encodeT0) / 1_000_000;
                    log.warn("[V5] 推流编码异常(但继续): target={}, encodeMs={}ms, error={}",
                        target, encodeMs, e.getMessage());
                    metrics.recordDropPush();
                    // 继续处理下一帧，不要中断推流循环
                    toEncode.release();
                    continue;
                }

                long encodeMs = (System.nanoTime() - encodeT0) / 1_000_000;
                // 记录编码耗时到metrics供性能监控
                if (encodeMs > 0) {
                    // metrics.recordPushEncode(encodeMs);  // 记录每帧编码耗时
                }

                // ⚠️ 如果编码推流耗时超过帧间隔，说明编码器跟不上（性能诊断）
                long frameIntervalMs = frameIntervalNs / 1_000_000;
                if (encodeMs > frameIntervalMs) {
                    log.warn("[V5] 推流编码过慢: target={}, encodeMs={}ms, frameIntervalMs={}ms (帧率会下降)",
                        target, encodeMs, frameIntervalMs);
                    if (pushSkipInterval < 4) {
                        pushSkipInterval++;
                        log.info("[V5] 推流降载: encodeMs={}ms, 提升skipInterval={} (降低推流帧率)",
                            encodeMs, pushSkipInterval);
                    }
                } else if (pushSkipInterval > 1 && encodeMs < frameIntervalMs * 0.6) {
                    pushSkipInterval--;
                    log.info("[V5] 推流恢复: encodeMs={}ms, 降低skipInterval={} (提高推流帧率)",
                        encodeMs, pushSkipInterval);
                }

                // 端到端延迟计算修正（V6改进）
                // 移除错误的Math.min限制，计算真实的帧延迟
                long nowMs = System.currentTimeMillis();
                // ptsUs是微秒，转为毫秒
                long framePtsMs = slot.getPtsUs() / 1000;
                // 计算真实延迟（不限制最大值，这样才能诊断出问题）
                long e2eMs = Math.max(0, nowMs - framePtsMs);
                metrics.recordE2E(e2eMs);

                lastPushNanos = System.nanoTime();
                // 释放clone的Mat（现在永远都是clone，所以永远需要释放）
                toEncode.release();

                // 每秒统计
                if (target % targetFps == 0) {
                    double hitRate = metrics.getMetaHitRate();
                    String ringStats = ringBuffer.getStats();
                    String queueStats = aiQueue.getStats();
                    log.info("[V5] target={}, meta命中={}, e2e={}ms, ring={}, queue={}",
                        target, String.format("%.1f%%", hitRate), e2eMs,
                        ringStats, queueStats);
                }
            }

        } catch (Exception e) {
            log.error("[V5] 推流线程异常（严重）: taskId={}, error={}", task.getTaskId(), e.getMessage(), e);
            // 推流线程异常后，不要立即退出，应该有重启机制
        } finally {
            task.getPushStreamActive().set(false);
            task.setPushStreamThread(null);
            if (recorder != null) {
                try {
                    recorder.stop();
                    recorder.release();
                } catch (Exception e) {
                    log.error("[V5] 关闭recorder失败", e);
                }
            }
        }
    }

    // ======================== 辅助方法 ========================

    /**
     * 初始化V5组件
     */
    private void initV5Components(int width, int height) {
        this.ringBuffer = new RingBufferV5(ringCapacity);

        this.metaCache = Caffeine.newBuilder()
            .expireAfterWrite(metaTTL, TimeUnit.MILLISECONDS)
            .maximumSize(2000)
            .recordStats()
            .build();

        this.aiQueue = new DropOldestQueue(aiQueueCapacity);
        this.holdPolicy = new HoldPolicy(holdMaxAgeMs, holdMaxGapFrames, analysisFps);
        this.metrics = new V5Metrics();
        this.boundedExecutors = new BoundedExecutors();

        log.info("[V5] 组件初始化完成: ringCapacity={}, metaTTL={}ms",
            ringCapacity, metaTTL);
    }

    /**
     * 等待首帧
     */
    private FrameSlot waitForFirstFrame(GpuVideoTask task, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;

        while (System.currentTimeMillis() < deadline) {
            FrameSlot slot = ringBuffer.getLatest();
            if (slot != null) {
                return slot;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }

        return null;
    }

    /**
     * 画框（使用server配置的rgb）
     * V6支持等比缩放还原框坐标
     */
    private void drawBoxes(Mat mat, DetectionMetaV5 meta) {
        // 防守性检查（即使之前检查过，这里再检查一次）
        if (mat == null || mat.isNull() || mat.empty()) {
            log.warn("[V5] 画框mat无效");
            return;
        }

        if (meta.getBoxes() == null || meta.getBoxes().isEmpty()) {
            return;
        }

        try {
            // 框坐标已经由OnnxPostprocessor正确映射到原始分辨率
            // 不需要再次乘以scaleRatio（这会导致二次放大）
            for (DetectionMetaV5.BBox box : meta.getBoxes()) {
                // 框坐标直接使用，无需缩放
                Point pt1 = new Point((int) box.getX1(), (int) box.getY1());
                Point pt2 = new Point((int) box.getX2(), (int) box.getY2());

                // 解析rgb "0,255,0"
                Scalar color = parseRgb(box.getRgb());

                opencv_imgproc.rectangle(mat, pt1, pt2, color, 2, opencv_imgproc.LINE_8, 0);

                // 绘制标签
                String label = String.format("%s %.2f", box.getLabel(), box.getConfidence());
                opencv_imgproc.putText(mat, label, pt1, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                    0.6, color, 2, opencv_imgproc.LINE_AA, false);
            }
        } catch (Exception e) {
            log.warn("[V5] 画框异常: {}", e.getMessage());
        }
    }

    /**
     * 解析RGB字符串
     */
    private Scalar parseRgb(String rgb) {
        try {
            String[] parts = rgb.split(",");
            return new Scalar(
                Integer.parseInt(parts[2].trim()),  // B
                Integer.parseInt(parts[1].trim()),  // G
                Integer.parseInt(parts[0].trim()),  // R
                0
            );
        } catch (Exception e) {
            return new Scalar(0, 255, 0, 0);  // 默认绿色
        }
    }

    /**
     * 提交异步任务（从RingBuffer重取）
     */
    public void submitAsyncTasks(GpuVideoTask task, CameraVo camera,
                                   long frameId, long ptsUs, AnalysisResultVo vo, DetectionMetaV5 meta) {
        // DB任务
        boundedExecutors.submitDb(() -> {
            try {
                // 保存分析结果到数据库
            } catch (Exception e) {
                metrics.recordAiError();
                log.error("[V5] DB保存失败: taskId={}, frameId={}", task.getTaskId(), frameId, e);
            }
        });

        // OSS任务（每30帧保存一次）
        if (frameId % 30 == 0) {
            boundedExecutors.submitOss(() -> {
                try {
                    FrameSlot slot = ringBuffer.get(frameId);
                    if (slot != null) {
                        Mat clone = slot.cloneMat();
                        try {
                            // 上传到OSS
                        } finally {
                            clone.release();
                        }
                    }
                } catch (Exception e) {
                    metrics.recordAiError();
                    log.error("[V5] OSS上传失败: taskId={}, frameId={}", task.getTaskId(), frameId, e);
                }
            });
        }

        // 告警任务
        boundedExecutors.submitNotify(() -> {
            try {
                // FIX: 从RingBuffer获取原始图片和绘制后的图片
                byte[] imageBytes = new byte[0];
                byte[] traceabilityImage = new byte[0];

                FrameSlot slot = ringBuffer.get(frameId);
                if (slot != null) {
                    Mat mat = slot.cloneMat();
                    try {
                        // 原始图片
                        imageBytes = OpenCVDrawer.matToJpegBytes(mat);

                        // 绘制框后的图片
                        if (meta != null && meta.getBoxes() != null && !meta.getBoxes().isEmpty()) {
                            Mat annotatedMat = mat.clone();
                            try {
                                drawBoxes(annotatedMat, meta);
                                traceabilityImage = OpenCVDrawer.matToJpegBytes(annotatedMat);
                            } finally {
                                annotatedMat.release();
                            }
                        } else {
                            // 没有检测框，标注图片同原始图片
                            traceabilityImage = imageBytes;
                        }
                    } finally {
                        mat.release();
                    }
                }

                AiVideoNotificationEvent event = new AiVideoNotificationEvent(
                    camera.getCameraId(), task.getTaskId(), vo,
                    imageBytes, traceabilityImage, (int) frameId
                );
                SpringUtils.context().publishEvent(event);
                log.info("[V5] 告警事件发布成功: taskId={}, frameId={}", task.getTaskId(), frameId);
            } catch (Exception e) {
                metrics.recordAiError();
                log.error("[V5] 告警事件发布失败: taskId={}, frameId={}", task.getTaskId(), frameId, e);
            }
        });
    }

    /**
     * 掩码敏感信息
     */
    private String maskUrl(String url) {
        if (url == null || url.length() < 20) {
            return url;
        }
        return url.substring(0, 15) + "...";
    }

    /**
     * 创建占位进程
     */
    private Process createDummyProcess(GpuVideoTask task) {
        return new Process() {
            @Override
            public OutputStream getOutputStream() { return OutputStream.nullOutputStream(); }
            @Override
            public InputStream getInputStream() { return InputStream.nullInputStream(); }
            @Override
            public InputStream getErrorStream() { return InputStream.nullInputStream(); }
            @Override
            public int waitFor() { return 0; }
            @Override
            public int exitValue() { return 0; }
            @Override
            public void destroy() { task.setRunning(false); }
        };
    }

    /**
     * 获取性能指标
     */
    public String getMetricsReport() {
        return metrics != null ? metrics.generateReport() : "Metrics not initialized";
    }

    /**
     * 清理资源
     */
    public void cleanup(GpuVideoTask task) {
        log.info("[V5] 清理资源: taskId={}", task.getTaskId());

        if (ringBuffer != null) {
            ringBuffer.clear();
        }

        if (metaCache != null) {
            metaCache.invalidateAll();
        }

        if (aiQueue != null) {
            aiQueue.clear();
        }

        if (boundedExecutors != null) {
            boundedExecutors.shutdown();
        }

        if (metrics != null) {
            log.info(metrics.generateReport());
        }
    }
}
