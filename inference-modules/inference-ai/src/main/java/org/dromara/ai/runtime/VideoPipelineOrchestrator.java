package org.dromara.ai.runtime;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacv.*;
import org.bytedeco.opencv.global.opencv_core;
import org.bytedeco.opencv.global.opencv_imgproc;
import org.bytedeco.opencv.opencv_core.*;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.event.AiVideoNotificationMessage;
import org.dromara.ai.opencv.OpenCVDrawer;
import org.dromara.ai.runtime.tracking.TrackerManager;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.ISceneNotifyDedupConfigService;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.redis.utils.RedisUtils;
import org.redisson.api.RBlockingQueue;
import org.springframework.core.env.Environment;
import org.dromara.common.core.utils.SpringUtils;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * 视频管道编排器 - 统一时间线 + 延迟对齐架构
 *
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Slf4j
public class VideoPipelineOrchestrator {

    // 依赖服务
    private final ICameraService cameraService;
    private final FrameAggregator frameAggregator;
    private final ISceneNotifyDedupConfigService sceneDedupConfigService;

    // 核心组件
    // 抽帧(解码)fps 与 推流fps 分离配置
    private final int decodeFps;
    private final int pushFps;
    // 采样间隔：每 N 帧投递一次AI（例如 decodeFps=20, interval=10 => analysisFps≈2）
    private final int sampleIntervalFrames;
    // 派生分析fps（用于hold策略等，非严格等同实际推理吞吐）
    private final int analysisFps;
    private final int delayFrames;
    private final int ringCapacity;
    private final int aiQueueCapacity;
    private final int pushQueueCapacity;
    private final long metaTTL;
    private final long holdMaxAgeMs;
    private final int holdMaxGapFrames;

    // ====== 实时稳定性：日志/通知限频，避免周期性STW/IO抖动 ======
    /**
     * 推流线程统计日志间隔（ms）。过密日志可能导致同步Appender阻塞，引发“周期性卡顿”。
     */
    private long pushStatsLogIntervalMs = 5000;
    /**
     * 是否开启推流线程统计日志
     */
    private boolean pushStatsLogEnabled = true;
    /**
     * 告警通知最小间隔（ms），防止高频检测导致大量JPEG编码与Redis入队引发GC/抖动
     */
    private long notifyMinIntervalMs = 2000;
    /**
     * 是否开启告警通知（redis）
     */
    private boolean notifyRedisEnabled = true;
    /**
     * 是否生成/携带告警图片（JPEG）。关闭可显著降低CPU与GC压力
     */
    private boolean notifyImageEnabled = true;

    // ======================== 告警去重：trackId级别（跨帧同物体只告警一次） ========================
    /**
     * 是否启用 trackId 级别去重（同 taskId+cameraId 下，同一 track 只告警一次）
     */
    private boolean notifyTrackDedupEnabled = true;
    /**
     * 已告警 trackId 记忆时长（ms）。过期后允许再次告警（避免长期运行内存无限增长）
     */
    private long notifyTrackDedupExpireMs = 30 * 60 * 1000L; // 30min
    /**
     * 并发保护：短窗口 pending（ms），避免并发推理导致同一 trackId 重复入队
     */
    private long notifyTrackDedupPendingExpireMs = 5000L;
    /**
     * 每任务最多记录多少个已告警 trackId
     */
    private int notifyTrackDedupMaxEntries = 5000;

    // ======================== 告警去重专用 Tracker 参数（与 overlay.tracker 解耦） ========================
    /**
     * 告警去重 tracker 类型：bytetrack | sort
     */
    private String notifyTrackerType = "bytetrack";
    /**
     * 告警去重 tracker IoU 阈值
     */
    private double notifyTrackerIouThreshold = 0.30;
    /**
     * 告警去重 tracker 最大丢失帧数（以 decode 帧为单位）
     */
    private int notifyTrackerMaxLostFrames = 60;
    /**
     * 告警去重 tracker 高置信度阈值
     */
    private double notifyTrackerHighConf = 0.50;
    /**
     * 告警去重 tracker 低置信度阈值
     */
    private double notifyTrackerLowConf = 0.10;

    // ======================== 场景级去重配置缓存 ========================
    /**
     * 全局默认去重配置（从yml加载）
     */
    private volatile DedupSceneConfig globalDefaultDedupConfig;

    // 运行时组件（每个任务独立）

    // ======================== 多任务隔离：每任务独立上下文（避免A/B帧混流） ========================
    private static final class TaskContext {
        final String taskId;
        final String cameraId;
        final AtomicLong frameIdGen = new AtomicLong(0);
        volatile RingBuffer ringBuffer;
        volatile Cache<Long, DetectionMeta> metaCache;
        volatile DropOldestQueue aiQueue;
        volatile HoldPolicy holdPolicy;
        volatile Metrics metrics;
        volatile TrackerManager trackerManager;
        // 告警去重专用 tracker（与推流叠框 tracker 解耦，避免“为了告警启用tracker导致推流画面变化”）
        volatile ConcurrentHashMap<Long, TrackerManager> notifyTrackerManagerByScene;
        // 最近一次已完成 AI 推理并写入 metaCache 的 frameId，用于抑制旧结果画到明显更晚的帧上
        final AtomicLong latestAnalyzedFrameId = new AtomicLong(0);
        // 最近一次真正用于直播叠框输出的“精确分析帧”frameId，严格绑定模式下避免同一分析帧被反复输出
        final AtomicLong lastOverlayRenderedFrameId = new AtomicLong(0);
        volatile CountDownLatch initLatch = new CountDownLatch(1);

        // 推流侧复用Mat：避免每帧clone/resize分配导致周期性GC卡顿
        volatile Mat pushWorkMat;   // 原图尺寸（用于画框/拷贝）
        volatile Mat pushOutMat;    // 输出尺寸（缩放后），同时用于缺帧复用
        volatile int pushOutW;
        volatile int pushOutH;
        volatile long lastIngestMsForRepeat = -1;
        // 告警通知限频（每任务独立）
        final AtomicLong lastNotifyEpochMs = new AtomicLong(0);

        // 【改造】trackId去重缓存：改为按sceneId分组（sceneId -> Cache）
        volatile ConcurrentHashMap<Long, Cache<String, Boolean>> notifiedTrackKeyCacheByScene;
        volatile ConcurrentHashMap<Long, Cache<String, Boolean>> pendingTrackKeyCacheByScene;

        // 源流有效帧时间戳：用于‘长时间无有效帧’自动停止任务
        final AtomicLong lastValidFrameEpochMs = new AtomicLong(0);
        // 空闲停止触发标记：避免重复触发停止
        final AtomicBoolean idleStopTriggered = new AtomicBoolean(false);

        // 源流打开/重连失败次数：用于‘URL失效连续N次失败’自动停止
        final AtomicInteger consecutiveOpenFailures = new AtomicInteger(0);
        // 最近一次成功建立连接（start成功）时间戳
        final AtomicLong lastConnectOkEpochMs = new AtomicLong(0);
        // 最近一次写入 ringBuffer 的有效帧时间戳（沿用 lastAny 名称以兼容外部监控接口）
        final AtomicLong lastAnyFrameEpochMs = new AtomicLong(0);
        // 连续无效帧计数：用于识别“源流已恢复但旧会话仍在吐坏帧”的场景
        final AtomicInteger consecutiveInvalidFrameCount = new AtomicInteger(0);
        // 当前源流是否处于“会话失活 / 重连中”状态
        final AtomicBoolean sourceLost = new AtomicBoolean(false);
        // 当前源流是否已判定为“死源”（连续重连失败达到阈值）
        final AtomicBoolean sourceDead = new AtomicBoolean(false);
        // 最近一次进入“会话失活 / 重连中”状态的时间戳
        final AtomicLong sourceLostSinceEpochMs = new AtomicLong(0);
        // 解码四级状态机：是否已进入“怀疑态”
        final AtomicBoolean sessionSuspect = new AtomicBoolean(false);
        // 解码四级状态机：进入怀疑态的时间戳
        final AtomicLong suspectSinceEpochMs = new AtomicLong(0);
        // 解码四级状态机：连续软慢抓帧次数（仅运行期使用）
        final AtomicInteger consecutiveSoftSlowGrabCount = new AtomicInteger(0);
        // 解码四级状态机：恢复预热期截止时间（ms）
        final AtomicLong recoveryWarmupUntilEpochMs = new AtomicLong(0);
        // 源流恢复专项：恢复窗口截止 frameId（在此之前允许临时增加推流延迟，给AI追帧）
        final AtomicLong overlayRecoveryUntilFrameId = new AtomicLong(0);
        // 源流恢复专项：最近一次进入恢复窗口的起始 frameId
        final AtomicLong overlayRecoveryStartFrameId = new AtomicLong(0);
        // 解码会话接管：当前任务对应的源流地址
        volatile String decodeStreamUrl;
        // 解码会话接管：解码会话代号（单调递增）
        final AtomicLong decodeSessionSeq = new AtomicLong(0);
        // 解码会话接管：当前拥有写入权的解码会话代号
        final AtomicLong activeDecodeSessionGen = new AtomicLong(0);
        // 解码会话接管：是否正在发起接管线程，避免瞬时重复拉起
        final AtomicBoolean decodeTakeoverInProgress = new AtomicBoolean(false);

        TaskContext(String taskId, String cameraId) {
            this.taskId = taskId;
            this.cameraId = cameraId;
            long nowMs = System.currentTimeMillis();
            this.lastValidFrameEpochMs.set(nowMs);
            this.idleStopTriggered.set(false);
            this.consecutiveOpenFailures.set(0);
            this.lastConnectOkEpochMs.set(0);
            this.lastAnyFrameEpochMs.set(0);
            this.consecutiveInvalidFrameCount.set(0);
            this.sourceLost.set(false);
            this.sourceDead.set(false);
            this.sourceLostSinceEpochMs.set(0);
            this.sessionSuspect.set(false);
            this.suspectSinceEpochMs.set(0);
            this.consecutiveSoftSlowGrabCount.set(0);
            this.recoveryWarmupUntilEpochMs.set(0);
            this.decodeStreamUrl = null;
            this.decodeSessionSeq.set(0);
            this.activeDecodeSessionGen.set(0);
            this.decodeTakeoverInProgress.set(false);
            // 初始化场景级去重缓存
            this.notifiedTrackKeyCacheByScene = new ConcurrentHashMap<>();
            this.pendingTrackKeyCacheByScene = new ConcurrentHashMap<>();
            // 初始化场景级 tracker 管理器
            this.notifyTrackerManagerByScene = new ConcurrentHashMap<>();
        }
    }

    private static final class OverlaySelection {
        final FrameSlot slot;
        final DetectionMeta meta;
        final long sourceFrameId;
        final boolean exactBound;

        OverlaySelection(FrameSlot slot, DetectionMeta meta, long sourceFrameId, boolean exactBound) {
            this.slot = slot;
            this.meta = meta;
            this.sourceFrameId = sourceFrameId;
            this.exactBound = exactBound;
        }
    }

    private final ConcurrentHashMap<String, TaskContext> ctxByTask = new ConcurrentHashMap<>();

    private TaskContext getOrCreateCtx(VideoInferenceTask task) {
        final String taskId = String.valueOf(task.getTaskId());
        final String cameraId = String.valueOf(task.getCameraId());
        return ctxByTask.computeIfAbsent(taskId, k -> new TaskContext(taskId, cameraId));
    }

    private TaskContext getCtxOrNull(VideoInferenceTask task) {
        if (task == null) return null;
        return ctxByTask.get(String.valueOf(task.getTaskId()));
    }

    // 全局有界异步线程池（不要在单路 cleanup 时 shutdown，否则会影响其他任务）
    private final BoundedExecutors boundedExecutors = new BoundedExecutors();

    // ======================== 叠框跟踪：ByteTrack / SORT（补帧） ========================
    // 目标：推流每帧可见框；推理仅低频提供“校准检测”，推流侧高频用跟踪补齐。
    // 总开关：完全关闭叠框（包括AI框与tracker补框）
    private boolean overlayEnabled = true;
    private boolean trackerEnabled = false;
    private String trackerType = "bytetrack"; // bytetrack | sort
    private double trackerIouThreshold = 0.30;
    private int trackerMaxLostFrames = 60; // 以 decode 帧为单位
    private double trackerHighConf = 0.50;
    private double trackerLowConf = 0.10;
    /**
     * 位置平滑基线值（自适应平滑的下限）：越大越信任检测值，快速追踪但可能抖动
     */
    private float trackerAlpha = 0.75f;
    /**
     * 速度平滑基线值（自适应平滑的下限）：越大速度更新越快，适应快速变向
     */
    private float trackerBeta = 0.25f;
    // ======================== 叠框样式：线宽/字体大小（直播清晰度） ========================
    // 说明：默认针对 640 长边输出做放大加粗；如需微调可通过配置覆盖。
    private int overlayBoxThickness = 2;
    private double overlayFontScale = 0.75;
    private int overlayFontThickness = 2;
    private int overlayLabelPadding = 3;
    /**
     * 严格帧绑定：直播叠框只允许把 exact meta 画回它自己的原始 frameId，
     * 不再把旧检测结果/预测结果强行画到更晚的视频帧上。
     */
    private boolean overlayStrictFrameBinding = true;
    /**
     * 严格帧绑定模式下，向后搜索可用 exact meta 的窗口帧数。
     */
    private int overlayExactSearchFrames = 21;
    /**
     * 严格帧绑定模式下，无 exact meta 时是否允许退回 tracker/hold 等时序补偿。默认关闭以避免框漂移。
     */
    private boolean overlayAllowTemporalFallback = false;
    // ======================== 推流缩放与编码器 ========================
    // 固定输出长边 640，等比缩放（宽高保证为偶数），用于降低编码负载，避免延迟随时间累积。
    private boolean pushScaleEnabled = true;
    private int pushScaleWidth = 640;
    // 编码器优先级：auto=优先NVENC(如可用)否则libx264；也可显式设置为 h264_nvenc / libx264
    private String pushEncoderPrefer = "auto";
    // 若开启，则用系统时钟生成推流时间戳，避免编码吞吐不足导致时间线变慢从而延迟越积越大
    private boolean pushWallclockTimestampEnabled = true;

    // 解码策略：持续grab清空FFmpeg内部缓冲，再按decodeFps丢帧保留，避免直播延迟快速累积
    private boolean decodeDrainEnabled = true;

    // ======================== 解码硬件加速（抽帧） ========================
    /**
     * 是否尝试开启硬件加速解码（失败自动回落软件解码）
     */
    private boolean decodeHwaccelEnabled = true;
    /**
     * 硬件加速模式：auto|cuda|vaapi|qsv|none
     */
    private String decodeHwaccelMode = "auto";
    /**
     * 指定解码器名（可选）例如：h264_cuvid/hevc_cuvid（NVIDIA），h264_qsv（Intel）
     */
    private String decodeHwaccelDecoder = "";
    /**
     * 硬件设备ID（可选）
     */
    private int decodeHwaccelDeviceId = 0;

    // ====== 诊断：卡顿定位阈值（ms） ======
    private long grabSlowWarnMs = 120;    // grabImage耗时阈值
    private long pushJitterWarnMs = 120;  // 推流循环调度抖动阈值
    private long encodeSlowWarnMs = 80;   // recorder.record耗时阈值
    private long warnMinIntervalMs = 500; // 同类告警最小间隔，避免刷屏

    // ====== 源流异常自愈：URL失效/重连失败次数阈值（避免失效任务长期占用资源） ======
    private int decodeOpenFailMaxTimes = 5;
    private long decodeReconnectBaseBackoffMs = 500;
    private long decodeReconnectMaxBackoffMs = 5000;

    // ====== 源流异常自愈：避免“只打印一次 SOURCE_LOST 后卡死” ======
    /**
     * 关闭grabber时是否异步（推荐true：源流断开时 grabber.stop/release 可能阻塞）
     */
    private boolean decodeCloseGrabberAsync = true;
    /**
     * FFmpeg 读超时（ms）。用于避免 grabImage / stop 等底层IO长时间挂住
     */
    private long decodeRwTimeoutMs = 3000;
    /**
     * 连续无新帧超过该阈值（ms）后，立即判定当前会话失活并开始第1次重连
     */
    private long decodeNoFrameReconnectTimeoutMs = 8000;
    /**
     * 每次建连/重连后，在拿到首张有效帧之前允许的首帧宽限期（ms）
     */
    private long decodeFirstFrameGraceTimeoutMs = 12000;
    /**
     * 源流恢复后的解码预热期（ms）。预热期内禁用运行期快速失败，只保留无有效帧超时。
     */
    private long decodeRecoveryWarmupMs = 6000;
    /**
     * 连续无效帧阈值：用于识别“短时断流恢复后旧会话吐坏帧但未触发无帧超时”的场景
     */
    private int decodeInvalidFrameMaxConsecutive = 2;
    /**
     * 无新帧 watchdog 检查间隔（ms）
     */
    private long decodeGrabWatchdogIntervalMs = 200;
    /**
     * 是否启用运行期分级快速失败（软怀疑 + 硬判坏）
     */
    private boolean decodeFastFailEnabled = true;
    /**
     * 运行期软慢抓帧阈值（ms）：达到后先进入怀疑态，不立即重连
     */
    private long decodeFastFailSoftSlowGrabMs = 3000;
    /**
     * 连续软慢抓帧达到多少次后，进入怀疑态
     */
    private int decodeFastFailSoftSlowGrabMaxConsecutive = 2;
    /**
     * 运行期硬慢抓帧阈值（ms）：达到后可直接判定当前会话失活
     */
    private long decodeFastFailHardSlowGrabMs = 6000;
    /**
     * 进入怀疑态后，若在该时间内仍无新的有效帧，则判定失活重连
     */
    private long decodeSuspectNoValidFrameTimeoutMs = 2000;
    /**
     * 推流侧是否在“长时间没有新底图”时停止复用旧画面
     */
    private boolean pushStopRepeatWhenNoFreshBaseFrame = true;
    /**
     * 推流侧长时间没有新底图时的停更阈值（ms）
     */
    private long pushStopRepeatNoFreshBaseFrameMs = 2000;

    // ====== 源流恢复专项：避免恢复后 targetFrameId 领先 latestAnalyzedFrameId 过多，导致长时间无框 ======
    /**
     * 是否启用恢复窗口专项修复
     */
    private boolean overlayRecoveryEnabled = true;
    /**
     * 恢复窗口期额外追加的对齐延迟帧数，用于给 AI 追帧
     */
    private int overlayRecoveryExtraDelayFrames = 0;
    /**
     * 恢复窗口期最大持续帧数，超过后自动回到常规逻辑
     */
    private int overlayRecoveryGraceFrames = 0;
    /**
     * 源流恢复时是否清空 AI 待分析队列，避免旧帧阻塞新帧
     */
    private boolean overlayRecoveryClearAiQueue = true;
    /**
     * 源流恢复时是否清空 per_task 推理线程池中的排队任务，优先分析恢复后的新帧
     */
    private boolean overlayRecoveryDropPendingInferTasks = true;
    /**
     * 源流恢复时是否重置叠框/告警 tracker，避免中断前轨迹串到恢复后
     */
    private boolean overlayRecoveryResetTrackers = true;

    // 当前 Orchestrator 实例标识（用于 shared 模式下线程命名）
    private final String instanceId = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

    // ======================== 推理并发：线程命名 + 隔离策略 ========================
    // 目标：多路互不影响。
    // - 默认 per_task：每个 taskId 一套独立线程池（最强隔离）
    // - 可选 shared：全局共享线程池（节省线程，但隔离弱；仅在你明确需要时开启）
    private String inferPoolMode = "per_task";   // per_task | shared

    // 推理并发参数（同一路视频内最多并发 N 帧推理；空闲线程立刻吃下一帧，不做“批次等待”）
    private int inferParallelism = 5;         // 默认并发 5
    private int inferQueueCapacity = 512;     // 推理任务等待队列（满则丢最老）

    // shared：每路最大在途（运行 + 排队）推理任务数（默认 10）
    private int sharedMaxInflightPerTask = 10;

    // per_task：每个 task 独立线程池（强隔离）
    private final ConcurrentHashMap<String, ThreadPoolExecutor> inferExecutorsByTask = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicInteger> inferThreadSeqByTask = new ConcurrentHashMap<>();

    // shared：全局共享线程池（可选）
    private volatile ThreadPoolExecutor sharedInferExecutor;
    private final AtomicInteger sharedInferThreadSeq = new AtomicInteger(1);

    // shared：每路在途任务限流器（保证多路互不影响）
    private final ConcurrentHashMap<String, Semaphore> sharedInflightLimiters = new ConcurrentHashMap<>();

    // 转换器（线程安全）
    // —— Video IO backend（JavaCV FFmpeg / FFmpeg-Ascend CLI）——
    private volatile VideoBackend videoBackend = null;

    // Spring可注入配置（非SpringBean也可通过SpringUtils拿到Environment）
    private String preferBackend = "auto";

    // Ascend FFmpeg-Ascend CLI 配置（仅在 910B 环境使用）
    private String ffmpegAscendBin = "ffmpeg";
    private boolean ffmpegAscendUseSetEnv = true;
    private String ffmpegAscendLdLibraryPath = "";
    private int ffmpegAscendDeviceId = 0;
    private int ffmpegAscendChannelId = 0;
    private String ffmpegAscendDecoder = "h264_ascend";
    private String ffmpegAscendEncoder = "h264_ascend";

    private final OpenCVFrameConverter.ToMat matConverter = new OpenCVFrameConverter.ToMat();

    public VideoPipelineOrchestrator(ICameraService cameraService,
                                     FrameAggregator frameAggregator) {
        this(cameraService, frameAggregator, null);
    }

    public VideoPipelineOrchestrator(ICameraService cameraService,
                                     FrameAggregator frameAggregator,
                                     ISceneNotifyDedupConfigService sceneDedupConfigService) {
        // 默认扩大 RingBuffer / AI队列容量，给多并发推理与网络抖动留余量
        // 默认值：解码20fps、推流15fps、每10帧采样1帧（analysisFps≈2），推流缓冲池加大
        this(cameraService, frameAggregator, sceneDedupConfigService, 15, 2, 10, 300, 120, 300, 1267, 300, 2);  // targetFps/analysisFps 采样间隔 analysisFps=1：避免采样过快导致队列溢出
    }

    public VideoPipelineOrchestrator(ICameraService cameraService,
                                     FrameAggregator frameAggregator,
                                     ISceneNotifyDedupConfigService sceneDedupConfigService,
                                     int targetFps,
                                     int analysisFps,
                                     int delayFrames,
                                     int ringCapacity,
                                     int aiQueueCapacity,
                                     int pushQueueCapacity,
                                     long metaTTL,
                                     long holdMaxAgeMs,
                                     int holdMaxGapFrames) {
        this.cameraService = cameraService;
        this.frameAggregator = frameAggregator;
        this.sceneDedupConfigService = sceneDedupConfigService;

        // 以构造参数作为默认值
        int _decodeFps = Math.max(1, targetFps);
        int _pushFps = Math.max(1, targetFps);
        int _sampleIntervalFrames = Math.max(1, Math.max(1, targetFps) / Math.max(1, analysisFps));
        int _ringCapacity = Math.max(30, ringCapacity);
        int _pushQueueCapacity = Math.max(1, pushQueueCapacity);
        boolean _pushFpsAutoClamp = true;

        // 读取yml覆盖（优先级：yml > 构造参数）
        try {
            Environment env = SpringUtils.getBean(Environment.class);
            _pushFpsAutoClamp = Boolean.parseBoolean(env.getProperty("algorithm.runtime.push.fps.autoclamp", "true"));
            _decodeFps = Integer.parseInt(env.getProperty("algorithm.runtime.decode.fps", String.valueOf(_decodeFps)));
            _pushFps = Integer.parseInt(env.getProperty("algorithm.runtime.push.fps", String.valueOf(_pushFps)));
            _sampleIntervalFrames = Integer.parseInt(env.getProperty("algorithm.runtime.sample.interval-frames", String.valueOf(_sampleIntervalFrames)));
            _ringCapacity = Integer.parseInt(env.getProperty("algorithm.runtime.ring.capacity", String.valueOf(_ringCapacity)));
            _pushQueueCapacity = Integer.parseInt(env.getProperty("algorithm.runtime.push.buffer.capacity", String.valueOf(_pushQueueCapacity)));

        } catch (Exception ignore) {
        }

        if (_pushFpsAutoClamp && _pushFps > _decodeFps) {
            log.warn("pushFps({}) > decodeFps({})，将自动钳制为decodeFps以降低编码负载并避免时间线异常。可通过 algorithm.runtime.push.fps.autoclamp=false 关闭。", _pushFps, _decodeFps);
            _pushFps = _decodeFps;
        }

        this.decodeFps = Math.max(1, _decodeFps);
        this.pushFps = Math.max(1, _pushFps);
        this.sampleIntervalFrames = Math.max(1, _sampleIntervalFrames);
        this.analysisFps = Math.max(1, this.decodeFps / this.sampleIntervalFrames);

        this.delayFrames = delayFrames;
        this.ringCapacity = Math.max(30, _ringCapacity);
        this.aiQueueCapacity = aiQueueCapacity;
        this.pushQueueCapacity = Math.max(1, _pushQueueCapacity);
        this.metaTTL = metaTTL;
        this.holdMaxAgeMs = holdMaxAgeMs;
        this.holdMaxGapFrames = holdMaxGapFrames;
        log.info(" VideoPipelineOrchestrator 初始化完成: decodeFps={}, pushFps={}, sampleIntervalFrames={}, analysisFps≈{}, " +
                "delayFrames={}, ringCap={}, aiQueueCap={}, pushQueueCap={}, metaTTL={}ms, holdMaxAge={}ms",
            decodeFps, pushFps, sampleIntervalFrames, analysisFps, delayFrames, this.ringCapacity, aiQueueCapacity, this.pushQueueCapacity, metaTTL, holdMaxAgeMs);

        // 读取可覆盖配置（可选）
        try {
            Environment env = SpringUtils.getBean(Environment.class);
            this.preferBackend = env.getProperty("algorithm.video.backend", "auto");

            // 推流统计日志（推流线程内打日志过密，可能触发同步日志IO阻塞/周期性STW）
            this.pushStatsLogEnabled = Boolean.parseBoolean(env.getProperty("algorithm.runtime.push.stats.log.enabled", "true"));
            this.pushStatsLogIntervalMs = Long.parseLong(env.getProperty("algorithm.runtime.push.stats.log.interval-ms", "5000"));
            if (this.pushStatsLogIntervalMs < 1000) {
                this.pushStatsLogIntervalMs = 1000;
            }

            // 告警通知（redis）限频与降载
            this.notifyRedisEnabled = Boolean.parseBoolean(env.getProperty("algorithm.runtime.notify.redis.enabled", "true"));
            this.notifyMinIntervalMs = Long.parseLong(env.getProperty("algorithm.runtime.notify.redis.min-interval-ms", "2000"));
            if (this.notifyMinIntervalMs < 0) {
                this.notifyMinIntervalMs = 0;
            }
            this.notifyImageEnabled = Boolean.parseBoolean(env.getProperty("algorithm.runtime.notify.redis.image.enabled", "true"));

            // 告警去重：trackId级别（跨帧同物体只告警一次）
            this.notifyTrackDedupEnabled = Boolean.parseBoolean(
                env.getProperty("algorithm.runtime.notify.dedup.track.enabled", "true")
            );
            try {
                this.notifyTrackDedupExpireMs = Long.parseLong(
                    env.getProperty("algorithm.runtime.notify.dedup.track.expire-ms", String.valueOf(this.notifyTrackDedupExpireMs))
                );
            } catch (Exception ignore) {
            }
            try {
                this.notifyTrackDedupPendingExpireMs = Long.parseLong(
                    env.getProperty("algorithm.runtime.notify.dedup.track.pending-expire-ms", String.valueOf(this.notifyTrackDedupPendingExpireMs))
                );
            } catch (Exception ignore) {
            }
            try {
                this.notifyTrackDedupMaxEntries = Integer.parseInt(
                    env.getProperty("algorithm.runtime.notify.dedup.track.max-entries", String.valueOf(this.notifyTrackDedupMaxEntries))
                );
            } catch (Exception ignore) {
            }
            if (this.notifyTrackDedupExpireMs < 0) this.notifyTrackDedupExpireMs = 0;
            if (this.notifyTrackDedupPendingExpireMs < 0) this.notifyTrackDedupPendingExpireMs = 0;
            if (this.notifyTrackDedupMaxEntries < 100) this.notifyTrackDedupMaxEntries = 100;

            // 告警去重专用 Tracker 参数（与 overlay.tracker 解耦）
            // 说明：即便 overlay.tracker 未启用，告警去重仍可单独使用 tracker 生成稳定 trackId。
            this.notifyTrackerType = env.getProperty(
                "algorithm.runtime.notify.dedup.track.tracker.type",
                "bytetrack"
            );
            if (this.notifyTrackerType == null || this.notifyTrackerType.trim().isEmpty()) {
                this.notifyTrackerType = "bytetrack";
            }
            try {
                this.notifyTrackerIouThreshold = Double.parseDouble(
                    env.getProperty("algorithm.runtime.notify.dedup.track.tracker.iou-threshold", String.valueOf(this.notifyTrackerIouThreshold))
                );
            } catch (Exception ignore) {
            }
            try {
                this.notifyTrackerMaxLostFrames = Integer.parseInt(
                    env.getProperty("algorithm.runtime.notify.dedup.track.tracker.max-lost-frames", String.valueOf(this.notifyTrackerMaxLostFrames))
                );
            } catch (Exception ignore) {
            }
            try {
                this.notifyTrackerHighConf = Double.parseDouble(
                    env.getProperty("algorithm.runtime.notify.dedup.track.tracker.high-conf", String.valueOf(this.notifyTrackerHighConf))
                );
            } catch (Exception ignore) {
            }
            try {
                this.notifyTrackerLowConf = Double.parseDouble(
                    env.getProperty("algorithm.runtime.notify.dedup.track.tracker.low-conf", String.valueOf(this.notifyTrackerLowConf))
                );
            } catch (Exception ignore) {
            }

            // clamp
            if (this.notifyTrackerIouThreshold < 0.01) this.notifyTrackerIouThreshold = 0.01;
            if (this.notifyTrackerIouThreshold > 0.95) this.notifyTrackerIouThreshold = 0.95;
            if (this.notifyTrackerMaxLostFrames < 1) this.notifyTrackerMaxLostFrames = 1;
            if (this.notifyTrackerHighConf < 0.0) this.notifyTrackerHighConf = 0.0;
            if (this.notifyTrackerHighConf > 1.0) this.notifyTrackerHighConf = 1.0;
            if (this.notifyTrackerLowConf < 0.0) this.notifyTrackerLowConf = 0.0;
            if (this.notifyTrackerLowConf > 1.0) this.notifyTrackerLowConf = 1.0;

            // FFmpeg-Ascend CLI
            this.ffmpegAscendBin = env.getProperty("algorithm.ffmpeg-ascend.bin", "ffmpeg");
            this.ffmpegAscendUseSetEnv = Boolean.parseBoolean(env.getProperty("algorithm.ffmpeg-ascend.use-set-env", "true"));
            this.ffmpegAscendLdLibraryPath = env.getProperty("algorithm.ffmpeg-ascend.ld-library-path", "");
            this.ffmpegAscendDeviceId = Integer.parseInt(env.getProperty("algorithm.ffmpeg-ascend.device-id", "0"));
            this.ffmpegAscendChannelId = Integer.parseInt(env.getProperty("algorithm.ffmpeg-ascend.channel-id", "0"));
            this.ffmpegAscendDecoder = env.getProperty("algorithm.ffmpeg-ascend.decoder", "h264_ascend");
            this.ffmpegAscendEncoder = env.getProperty("algorithm.ffmpeg-ascend.encoder", "h264_ascend");

            // 推理线程池（单路最多并发 N 帧推理）
            this.inferPoolMode = env.getProperty("algorithm.runtime.infer.pool-mode", "per_task");
            this.inferParallelism = Integer.parseInt(env.getProperty("algorithm.runtime.infer.parallelism", "5"));
            this.inferQueueCapacity = Integer.parseInt(env.getProperty("algorithm.runtime.infer.queue-capacity", "512"));
            this.sharedMaxInflightPerTask = Integer.parseInt(env.getProperty("algorithm.runtime.infer.shared.max-inflight-per-task", "10"));

            // 叠框跟踪（ByteTrack / SORT）
            // 总开关：完全关闭叠框（包括AI框与tracker补框）
            this.overlayEnabled = Boolean.parseBoolean(env.getProperty("algorithm.runtime.overlay.enabled",
                env.getProperty("overlay.enabled", "true")));

            String trackerEnabledStr = env.getProperty("algorithm.runtime.overlay.tracker.enabled",
                env.getProperty("overlay.tracker.enabled", "false"));
            this.trackerEnabled = Boolean.parseBoolean(trackerEnabledStr);
            this.trackerType = env.getProperty("algorithm.runtime.overlay.tracker.type", "bytetrack");
            this.trackerIouThreshold = Double.parseDouble(env.getProperty("algorithm.runtime.overlay.tracker.iou-threshold", "0.30"));
            this.trackerMaxLostFrames = Integer.parseInt(env.getProperty("algorithm.runtime.overlay.tracker.max-lost-frames", "60"));
            this.trackerHighConf = Double.parseDouble(env.getProperty("algorithm.runtime.overlay.tracker.high-conf", "0.50"));
            this.trackerLowConf = Double.parseDouble(env.getProperty("algorithm.runtime.overlay.tracker.low-conf", "0.10"));
            this.trackerAlpha = Float.parseFloat(env.getProperty("algorithm.runtime.overlay.tracker.alpha", "0.75"));
            this.trackerBeta = Float.parseFloat(env.getProperty("algorithm.runtime.overlay.tracker.beta", "0.25"));

            // 叠框样式（线宽/字体）
            this.overlayBoxThickness = Integer.parseInt(env.getProperty("algorithm.runtime.overlay.style.box-thickness", "2"));
            this.overlayFontScale = Double.parseDouble(env.getProperty("algorithm.runtime.overlay.style.font-scale", "0.75"));
            this.overlayFontThickness = Integer.parseInt(env.getProperty("algorithm.runtime.overlay.style.font-thickness", "2"));
            this.overlayLabelPadding = Integer.parseInt(env.getProperty("algorithm.runtime.overlay.style.label-padding", "3"));
            this.overlayStrictFrameBinding = Boolean.parseBoolean(env.getProperty("algorithm.runtime.overlay.strict-frame-binding", "true"));
            this.overlayExactSearchFrames = Integer.parseInt(env.getProperty(
                "algorithm.runtime.overlay.exact.search-frames",
                String.valueOf(Math.max(1, this.sampleIntervalFrames * 3))
            ));
            this.overlayAllowTemporalFallback = Boolean.parseBoolean(env.getProperty(
                "algorithm.runtime.overlay.temporal-fallback.enabled",
                "false"
            ));
            if (this.overlayBoxThickness < 1) this.overlayBoxThickness = 1;
            if (this.overlayFontScale < 0.1) this.overlayFontScale = 0.1;
            if (this.overlayFontScale > 4.0) this.overlayFontScale = 4.0;
            if (this.overlayFontThickness < 1) this.overlayFontThickness = 1;
            if (this.overlayLabelPadding < 0) this.overlayLabelPadding = 0;
            if (this.overlayExactSearchFrames < 1)
                this.overlayExactSearchFrames = Math.max(1, this.sampleIntervalFrames * 3);

            // 推流缩放与编码器
            this.pushScaleEnabled = Boolean.parseBoolean(env.getProperty("algorithm.runtime.push.scale.enabled", "true"));
            this.pushScaleWidth = Integer.parseInt(env.getProperty("algorithm.runtime.push.scale.width", "640"));
            this.pushEncoderPrefer = env.getProperty("algorithm.runtime.push.encoder", "auto");
            this.pushWallclockTimestampEnabled = Boolean.parseBoolean(env.getProperty("algorithm.runtime.push.timestamp.wallclock.enabled", "true"));
            this.decodeDrainEnabled = Boolean.parseBoolean(env.getProperty("algorithm.runtime.decode.drain.enabled", "true"));

            // 解码硬件加速（抽帧）
            this.decodeHwaccelEnabled = Boolean.parseBoolean(env.getProperty(
                "algorithm.runtime.decode.hwaccel.enabled", "true"
            ));
            this.decodeHwaccelMode = env.getProperty(
                "algorithm.runtime.decode.hwaccel.mode", "auto"
            );
            if (this.decodeHwaccelMode == null || this.decodeHwaccelMode.trim().isEmpty()) {
                this.decodeHwaccelMode = "auto";
            }
            this.decodeHwaccelDecoder = env.getProperty(
                "algorithm.runtime.decode.hwaccel.decoder", ""
            );
            try {
                this.decodeHwaccelDeviceId = Integer.parseInt(env.getProperty(
                    "algorithm.runtime.decode.hwaccel.device-id", "0"
                ));
            } catch (Exception ignore) {
                this.decodeHwaccelDeviceId = 0;
            }

            // 卡顿定位阈值（ASCII日志，避免控制台乱码导致你搜不到"阻塞/抖动"）
            this.grabSlowWarnMs = Long.parseLong(env.getProperty("algorithm.runtime.decode.grab.warn-ms", "120"));
            this.pushJitterWarnMs = Long.parseLong(env.getProperty("algorithm.runtime.push.jitter.warn-ms", "120"));
            this.encodeSlowWarnMs = Long.parseLong(env.getProperty("algorithm.runtime.push.encode.warn-ms", "80"));
            this.warnMinIntervalMs = Long.parseLong(env.getProperty("algorithm.runtime.debug.warn.min-interval-ms", "500"));
            if (this.warnMinIntervalMs < 100) {
                this.warnMinIntervalMs = 100;
            }

            // 源流失效/重连阈值（避免任务一直占用资源）
            // 优先使用 idle-stop.open-fail.max-failures；未配置则使用 decode.open-fail.max-times（两者均为 runtime 前缀）
            this.decodeOpenFailMaxTimes = Integer.parseInt(env.getProperty(
                "algorithm.runtime.idle-stop.open-fail.max-failures",
                env.getProperty("algorithm.runtime.decode.open-fail.max-times", "5")
            ));
            if (this.decodeOpenFailMaxTimes < 1) this.decodeOpenFailMaxTimes = 1;
            this.decodeReconnectBaseBackoffMs = Long.parseLong(env.getProperty(
                "algorithm.runtime.decode.reconnect.base-backoff-ms", "500"
            ));
            this.decodeReconnectMaxBackoffMs = Long.parseLong(env.getProperty(
                "algorithm.runtime.decode.reconnect.max-backoff-ms", "5000"
            ));
            if (this.decodeReconnectBaseBackoffMs < 0) this.decodeReconnectBaseBackoffMs = 0;
            if (this.decodeReconnectMaxBackoffMs < this.decodeReconnectBaseBackoffMs)
                this.decodeReconnectMaxBackoffMs = this.decodeReconnectBaseBackoffMs;

            // 解码关闭与IO超时（防止源流断开后 stop/release 阻塞，导致解码线程“卡死不再重试/不再停任务”）
            this.decodeCloseGrabberAsync = Boolean.parseBoolean(env.getProperty(
                "algorithm.runtime.decode.grabber.close-async", "true"
            ));
            try {
                this.decodeRwTimeoutMs = Long.parseLong(env.getProperty(
                    "algorithm.runtime.decode.ffmpeg.rw-timeout-ms", "3000"
                ));
            } catch (Exception ignore) {
                this.decodeRwTimeoutMs = 3000;
            }
            if (this.decodeRwTimeoutMs < 200) this.decodeRwTimeoutMs = 200;
            try {
                this.decodeNoFrameReconnectTimeoutMs = Long.parseLong(env.getProperty(
                    "algorithm.runtime.decode.no-frame.reconnect-timeout-ms",
                    env.getProperty("algorithm.runtime.decode.grab.hard-timeout-ms", "5000")
                ));
            } catch (Exception ignore) {
                this.decodeNoFrameReconnectTimeoutMs = 5000;
            }
            if (this.decodeNoFrameReconnectTimeoutMs < this.decodeRwTimeoutMs) {
                this.decodeNoFrameReconnectTimeoutMs = Math.max(this.decodeRwTimeoutMs, 1000);
            }
            try {
                this.decodeFirstFrameGraceTimeoutMs = Long.parseLong(env.getProperty(
                    "algorithm.runtime.decode.first-frame.grace-timeout-ms",
                    String.valueOf(Math.max(12000L, this.decodeNoFrameReconnectTimeoutMs * 2L))
                ));
            } catch (Exception ignore) {
                this.decodeFirstFrameGraceTimeoutMs = Math.max(12000L, this.decodeNoFrameReconnectTimeoutMs * 2L);
            }
            if (this.decodeFirstFrameGraceTimeoutMs < this.decodeNoFrameReconnectTimeoutMs) {
                this.decodeFirstFrameGraceTimeoutMs = this.decodeNoFrameReconnectTimeoutMs;
            }
            try {
                this.decodeRecoveryWarmupMs = Long.parseLong(env.getProperty(
                    "algorithm.runtime.decode.recovery-warmup-ms", "6000"
                ));
            } catch (Exception ignore) {
                this.decodeRecoveryWarmupMs = 6000L;
            }
            if (this.decodeRecoveryWarmupMs < 0L) this.decodeRecoveryWarmupMs = 0L;
            try {
                this.decodeInvalidFrameMaxConsecutive = Integer.parseInt(env.getProperty(
                    "algorithm.runtime.decode.invalid-frame.max-consecutive", "2"
                ));
            } catch (Exception ignore) {
                this.decodeInvalidFrameMaxConsecutive = 2;
            }
            if (this.decodeInvalidFrameMaxConsecutive < 1) this.decodeInvalidFrameMaxConsecutive = 1;
            try {
                this.decodeGrabWatchdogIntervalMs = Long.parseLong(env.getProperty(
                    "algorithm.runtime.decode.grab.watchdog-interval-ms", "200"
                ));
            } catch (Exception ignore) {
                this.decodeGrabWatchdogIntervalMs = 200;
            }
            if (this.decodeGrabWatchdogIntervalMs < 50) this.decodeGrabWatchdogIntervalMs = 50;
            this.decodeFastFailEnabled = Boolean.parseBoolean(env.getProperty(
                "algorithm.runtime.decode.fast-fail.enabled", "true"
            ));
            try {
                this.decodeFastFailSoftSlowGrabMs = Long.parseLong(env.getProperty(
                    "algorithm.runtime.decode.fast-fail.slow-grab.soft-ms",
                    env.getProperty(
                        "algorithm.runtime.decode.fast-fail.slow-grab-ms",
                        String.valueOf(Math.max(1500L, Math.min(3000L, this.decodeNoFrameReconnectTimeoutMs / 2L)))
                    )
                ));
            } catch (Exception ignore) {
                this.decodeFastFailSoftSlowGrabMs = Math.max(1500L, Math.min(3000L, this.decodeNoFrameReconnectTimeoutMs / 2L));
            }
            if (this.decodeFastFailSoftSlowGrabMs < 500L) this.decodeFastFailSoftSlowGrabMs = 500L;
            try {
                this.decodeFastFailSoftSlowGrabMaxConsecutive = Integer.parseInt(env.getProperty(
                    "algorithm.runtime.decode.fast-fail.slow-grab.soft.max-consecutive",
                    env.getProperty("algorithm.runtime.decode.fast-fail.slow-grab.max-consecutive", "2")
                ));
            } catch (Exception ignore) {
                this.decodeFastFailSoftSlowGrabMaxConsecutive = 2;
            }
            if (this.decodeFastFailSoftSlowGrabMaxConsecutive < 1) this.decodeFastFailSoftSlowGrabMaxConsecutive = 1;
            try {
                this.decodeFastFailHardSlowGrabMs = Long.parseLong(env.getProperty(
                    "algorithm.runtime.decode.fast-fail.slow-grab.hard-ms",
                    String.valueOf(Math.max(this.decodeFastFailSoftSlowGrabMs * 2L, this.decodeFastFailSoftSlowGrabMs + 2000L))
                ));
            } catch (Exception ignore) {
                this.decodeFastFailHardSlowGrabMs = Math.max(this.decodeFastFailSoftSlowGrabMs * 2L, this.decodeFastFailSoftSlowGrabMs + 2000L);
            }
            if (this.decodeFastFailHardSlowGrabMs < this.decodeFastFailSoftSlowGrabMs) {
                this.decodeFastFailHardSlowGrabMs = this.decodeFastFailSoftSlowGrabMs;
            }
            try {
                this.decodeSuspectNoValidFrameTimeoutMs = Long.parseLong(env.getProperty(
                    "algorithm.runtime.decode.suspect.no-valid-frame-timeout-ms", "2000"
                ));
            } catch (Exception ignore) {
                this.decodeSuspectNoValidFrameTimeoutMs = 2000L;
            }
            if (this.decodeSuspectNoValidFrameTimeoutMs < 0L) this.decodeSuspectNoValidFrameTimeoutMs = 0L;
            this.pushStopRepeatWhenNoFreshBaseFrame = Boolean.parseBoolean(env.getProperty(
                "algorithm.runtime.push.stop-repeat-when-no-fresh-base-frame.enabled", "true"
            ));
            try {
                this.pushStopRepeatNoFreshBaseFrameMs = Long.parseLong(env.getProperty(
                    "algorithm.runtime.push.stop-repeat-when-no-fresh-base-frame.ms", "2000"
                ));
            } catch (Exception ignore) {
                this.pushStopRepeatNoFreshBaseFrameMs = 2000L;
            }
            if (this.pushStopRepeatNoFreshBaseFrameMs < 0L) this.pushStopRepeatNoFreshBaseFrameMs = 0L;

            // 源流恢复专项：恢复窗口 + 追帧加速
            this.overlayRecoveryEnabled = Boolean.parseBoolean(env.getProperty(
                "algorithm.runtime.overlay.recovery.enabled", "true"
            ));
            try {
                this.overlayRecoveryExtraDelayFrames = Integer.parseInt(env.getProperty(
                    "algorithm.runtime.overlay.recovery.extra-delay-frames",
                    String.valueOf(Math.max(this.sampleIntervalFrames * 4, this.delayFrames))
                ));
            } catch (Exception ignore) {
                this.overlayRecoveryExtraDelayFrames = Math.max(this.sampleIntervalFrames * 4, this.delayFrames);
            }
            try {
                this.overlayRecoveryGraceFrames = Integer.parseInt(env.getProperty(
                    "algorithm.runtime.overlay.recovery.grace-frames",
                    String.valueOf(Math.max(this.sampleIntervalFrames * 8, this.delayFrames + this.sampleIntervalFrames * 4))
                ));
            } catch (Exception ignore) {
                this.overlayRecoveryGraceFrames = Math.max(this.sampleIntervalFrames * 8, this.delayFrames + this.sampleIntervalFrames * 4);
            }
            if (this.overlayRecoveryExtraDelayFrames < 0) this.overlayRecoveryExtraDelayFrames = 0;
            if (this.overlayRecoveryGraceFrames < 0) this.overlayRecoveryGraceFrames = 0;
            this.overlayRecoveryClearAiQueue = Boolean.parseBoolean(env.getProperty(
                "algorithm.runtime.overlay.recovery.clear-ai-queue", "true"
            ));
            this.overlayRecoveryDropPendingInferTasks = Boolean.parseBoolean(env.getProperty(
                "algorithm.runtime.overlay.recovery.drop-pending-infer-tasks", "true"
            ));
            this.overlayRecoveryResetTrackers = Boolean.parseBoolean(env.getProperty(
                "algorithm.runtime.overlay.recovery.reset-trackers", "true"
            ));

        } catch (Exception e) {
            // ignore
        }

        // 自动探测后端
        this.videoBackend = VideoBackendDetector.detect(this.preferBackend, this.ffmpegAscendBin);
        log.info("VideoBackend 选择: prefer={}, backend={}, ffmpegAscendBin={}, deviceId={}, channelId={}, useSetEnv={}, ldPath={}",
            preferBackend, videoBackend, ffmpegAscendBin, ffmpegAscendDeviceId, ffmpegAscendChannelId, ffmpegAscendUseSetEnv, ffmpegAscendLdLibraryPath);

        // 初始化Ascend配置和验证
        initializeAscendConfig();

        // 【新增】加载全局默认去重配置
        loadGlobalDefaultDedupConfig();

        // 【新增】从数据库加载场景级去重配置到缓存
        loadSceneDedupConfigsFromDb();
    }

    /**
     * 启动抽帧器（线程1）
     */
    public void startFrameDecoder(VideoInferenceTask task, String videoStreamUrl) {
        log.info("启动解码线程: taskId={}, url={}",
            task.getTaskId(), maskUrl(videoStreamUrl));

        // 为此任务创建新的初始化信号（每任务独立，避免A/B互相覆盖导致帧混流）
        TaskContext ctx = getOrCreateCtx(task);
        ctx.initLatch = new CountDownLatch(1);
        ctx.decodeStreamUrl = videoStreamUrl;
        ctx.decodeTakeoverInProgress.set(false);
        long sessionGen = ctx.decodeSessionSeq.incrementAndGet();
        ctx.activeDecodeSessionGen.set(sessionGen);

        startDecodeSessionThread(task, videoStreamUrl, sessionGen, "initial_start");
    }

    private void startDecodeSessionThread(VideoInferenceTask task, String videoStreamUrl, long sessionGen, String reason) {
        final String taskId = String.valueOf(task.getTaskId());
        final String cameraId = String.valueOf(task.getCameraId());
        Thread t = new Thread(namedRunnable(
            "Decode-" + cameraId + "-" + taskId + "-G" + sessionGen,
            () -> decodeThread(task, videoStreamUrl, sessionGen)
        ));
        t.setDaemon(true);
        t.start();
        log.info("[DECODE_SESSION_START] taskId={}, sessionGen={}, reason={}, url={}",
            task.getTaskId(), sessionGen, reason, maskUrl(videoStreamUrl));
    }

    private boolean isDecodeSessionActive(TaskContext ctx, long sessionGen) {
        return ctx != null && sessionGen > 0L && ctx.activeDecodeSessionGen.get() == sessionGen;
    }

    private void requestDecodeSessionTakeover(VideoInferenceTask task, TaskContext ctx, String videoStreamUrl, long fromSessionGen, String reason) {
        if (task == null || ctx == null || !task.isRunning()) {
            return;
        }
        if (!isDecodeSessionActive(ctx, fromSessionGen)) {
            return;
        }
        String streamUrl = (videoStreamUrl != null && !videoStreamUrl.isBlank()) ? videoStreamUrl : ctx.decodeStreamUrl;
        if (streamUrl == null || streamUrl.isBlank()) {
            return;
        }
        if (!ctx.decodeTakeoverInProgress.compareAndSet(false, true)) {
            return;
        }
        try {
            long prevSessionGen = ctx.activeDecodeSessionGen.get();
            if (prevSessionGen != fromSessionGen) {
                return;
            }
            long newSessionGen = ctx.decodeSessionSeq.incrementAndGet();
            ctx.activeDecodeSessionGen.set(newSessionGen);
            ctx.decodeStreamUrl = streamUrl;
            markSourceLost(ctx);
            log.warn("[DECODE_TAKEOVER_START] taskId={}, fromSessionGen={}, newSessionGen={}, reason={}, url={}",
                task.getTaskId(), fromSessionGen, newSessionGen, reason, maskUrl(streamUrl));
            startDecodeSessionThread(task, streamUrl, newSessionGen, "takeover:" + reason);
        } finally {
            ctx.decodeTakeoverInProgress.set(false);
        }
    }

    /**
     * 启动AI分析器（线程2）
     */
    public void startFrameAnalyzer(VideoInferenceTask task) {
        log.info("启动AI线程: taskId={}", task.getTaskId());

        // 使用 FrameAnalysisExecutor 而不是 TaskExecutor
        TaskContext ctx = getOrCreateCtx(task);
        final String taskId = String.valueOf(task.getTaskId());
        final String cameraId = String.valueOf(task.getCameraId());
        // 多路任务隔离：避免共享线程池导致互相抢占/饿死
        Thread t = new Thread(namedRunnable(
            "AI-Scheduler-" + cameraId + "-" + taskId,
            () -> {
                try {
                    analyzeThread(task);
                } catch (Exception e) {
                    log.error("AI线程崩溃: taskId={}", task.getTaskId(), e);
                }
            }
        ));
        t.setDaemon(true);
        t.start();
    }

    /**
     * 启动推流器（线程3）
     */
    public void startStreamPusher(VideoInferenceTask task, String pushUrl) {
        if (!task.isBoundToChannel()) {
            return;
        }

        log.info("启动推流线程: taskId={}, pushUrl={}",
            task.getTaskId(), maskUrl(pushUrl));

        if (!task.safeStartPushStream()) {
            log.warn("推流已在运行: taskId={}", task.getTaskId());
            return;
        }

        final String taskId = String.valueOf(task.getTaskId());
        final String cameraId = String.valueOf(task.getCameraId());
        Thread pushThread = new Thread(() -> pushThread(task, pushUrl));
        pushThread.setDaemon(true);
        pushThread.setName("Push-" + cameraId + "-" + taskId);
        task.setPushStreamThread(pushThread);
        pushThread.start();
    }

    // ======================== 线程1：解码线程 ========================

    /**
     * 创建并启动FFmpegFrameGrabber（可选硬件加速）。
     * 注意：硬件加速失败时由调用方捕获并回落到软件解码。
     */
    private FFmpegFrameGrabber createAndStartGrabber(String videoStreamUrl, boolean enableHwaccel) throws FrameGrabber.Exception {
        FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(videoStreamUrl);

        // 低延迟基础配置
        grabber.setOption("fflags", "nobuffer");
        grabber.setOption("flags", "low_delay");
        // 探测参数保持“适度”，避免某些RTMP源探测不足导致找不到流
        grabber.setOption("analyzeduration", "1000000");
        grabber.setOption("probesize", "5000000");

        // 读超时：避免源流断开后 grabImage()/start() 在底层IO上长时间挂住（单位：us）
        // 注意：
        // 1) RTMP 场景下不要额外设置通用 timeout / tcp_nodelay，
        //    某些 FFmpeg/JavaCV 组合会把连接参数错误地下推到 tcp listen 语义，
        //    进而出现 listen_timeout 异常值、源流明明有效却无法打开的问题。
        // 2) 保留 rw_timeout，用于在网络异常时尽快从底层 IO 返回错误。
        long rwTimeoutUs = Math.max(200L, decodeRwTimeoutMs) * 1000L;
        try {
            grabber.setOption("rw_timeout", String.valueOf(rwTimeoutUs));
        } catch (Exception ignore) {
        }

        // RTMP直播低延迟：提示FFmpeg按live模式工作（未知选项将被忽略，不影响运行）
        if (videoStreamUrl.startsWith("rtmp://") || videoStreamUrl.startsWith("rtmps://")) {
            grabber.setOption("rtmp_live", "live");
            grabber.setOption("rtmp_buffer", "0");
        }

        if (videoStreamUrl.startsWith("rtsp://")) {
            grabber.setOption("rtsp_transport", "tcp");
            // RTSP连接/读超时（us）
            grabber.setOption("stimeout", String.valueOf(Math.max(200L, decodeRwTimeoutMs) * 1000L));
        }

        // 抽帧硬件加速：尽量不设置 hwaccel_output_format=cuda，避免拿到GPU帧而无法转Mat
        if (enableHwaccel && decodeHwaccelEnabled) {
            String mode = (decodeHwaccelMode == null ? "auto" : decodeHwaccelMode).trim();
            if (!mode.isEmpty() && !"none".equalsIgnoreCase(mode)) {
                try {
                    grabber.setOption("hwaccel", mode);
                } catch (Exception ignore) {
                }
                try {
                    grabber.setOption("hwaccel_device", String.valueOf(Math.max(0, decodeHwaccelDeviceId)));
                } catch (Exception ignore) {
                }
            }
            if (decodeHwaccelDecoder != null && !decodeHwaccelDecoder.trim().isEmpty()) {
                try {
                    grabber.setVideoCodecName(decodeHwaccelDecoder.trim());
                } catch (Exception ignore) {
                }
            }
        }

        grabber.setFrameRate(decodeFps);
        grabber.setImageMode(FrameGrabber.ImageMode.COLOR);
        grabber.setAudioStream(-1);

        grabber.start();
        return grabber;
    }

    /**
     * 关闭grabber（best-effort）。
     * 说明：源流断开时 grabber.stop()/release() 可能在底层IO上长时间阻塞。
     * 若主解码线程被卡住，就会出现“只打印一次 SOURCE_LOST 后不再重试/不再停任务”。
     */
    private void closeGrabberBestEffort(VideoInferenceTask task, FFmpegFrameGrabber grabber) {
        if (grabber == null) return;
        final long tid = (task == null ? -1L : task.getTaskId());
        if (!decodeCloseGrabberAsync) {
            try {
                grabber.stop();
            } catch (Throwable ignore) {
            }
            try {
                grabber.release();
            } catch (Throwable ignore) {
            }
            return;
        }
        // 使用低优先级的stats线程池异步关闭：即使关闭阻塞，也不会把解码主线程卡死
        boundedExecutors.submitStats(() -> {
            try {
                grabber.stop();
            } catch (Throwable ignore) {
            }
            try {
                grabber.release();
            } catch (Throwable ignore) {
            }
        });
        log.debug("[GRABBER_CLOSE_ASYNC] taskId={} submit close", tid);
    }

    /**
     * 解码线程：
     * 1. 生成全局唯一frameId
     * 2. 写入RingBuffer（MatPool管理）
     * 3. 时间采样投递AI队列（保新弃旧）
     */

    private void decodeThread(VideoInferenceTask task, String videoStreamUrl) {
        TaskContext ctx = getOrCreateCtx(task);
        long sessionGen = ctx.activeDecodeSessionGen.get();
        decodeThread(task, videoStreamUrl, sessionGen);
    }

    private void decodeThread(VideoInferenceTask task, String videoStreamUrl, long sessionGen) {

        // 根据后端选择解码实现
        if (videoBackend == VideoBackend.FFMPEG_ASCEND_CLI) {
            decodeThreadFfmpegCli(task, videoStreamUrl);
            return;
        }

        // 每任务上下文：用于无效源流的失败计数/自动停止
        final TaskContext ctx = getOrCreateCtx(task);
        ctx.decodeStreamUrl = videoStreamUrl;
        final String taskId = String.valueOf(task.getTaskId());
        final String cameraId = String.valueOf(task.getCameraId());
        if (!isDecodeSessionActive(ctx, sessionGen)) {
            log.info("[DECODE_SESSION_SKIP] taskId={}, sessionGen={}, activeSessionGen={}, url={}",
                task.getTaskId(), sessionGen, ctx.activeDecodeSessionGen.get(), maskUrl(videoStreamUrl));
            return;
        }

        // 每线程独立的converter：避免多路/多线程共享同一个converter导致锁竞争与周期性卡顿
        final OpenCVFrameConverter.ToMat decodeConverter = new OpenCVFrameConverter.ToMat();

        int reconnectRound = 0;

        while (task.isRunning()) {
            if (!isDecodeSessionActive(ctx, sessionGen)) {
                log.info("[DECODE_SESSION_OBSOLETE_EXIT] taskId={}, sessionGen={}, activeSessionGen={}, phase=loop_head",
                    task.getTaskId(), sessionGen, ctx.activeDecodeSessionGen.get());
                break;
            }
            FFmpegFrameGrabber grabber = null;
            boolean opened = false;
            boolean hwaccelUsed = false;
            Thread grabWatchdogThread = null;
            java.util.concurrent.atomic.AtomicBoolean grabWatchdogStop = null;
            java.util.concurrent.atomic.AtomicLong currentGrabStartNs = null;
            java.util.concurrent.atomic.AtomicBoolean grabTimeoutTriggered = null;

            // 建立视频PTS到系统时间的映射基准（每次重连重置）
            long basePtsUs = -1;
            long baseSystemUs = -1;

            try {
                // 抽帧解码：优先尝试硬件加速，失败自动回落软件解码
                final boolean tryHw = decodeHwaccelEnabled && decodeHwaccelMode != null
                    && !"none".equalsIgnoreCase(decodeHwaccelMode.trim());
                try {
                    grabber = createAndStartGrabber(videoStreamUrl, tryHw);
                    hwaccelUsed = tryHw;
                } catch (Exception e) {
                    if (tryHw) {
                        log.warn("[DECODE_HWACCEL_FALLBACK] taskId={}, hwaccel={} 启动失败，回落软件解码: {}",
                            task.getTaskId(), decodeHwaccelMode, e.getMessage());
                        grabber = createAndStartGrabber(videoStreamUrl, false);
                        hwaccelUsed = false;
                    } else {
                        throw e;
                    }
                }

                opened = true;
                long nowMs = System.currentTimeMillis();
                ctx.lastConnectOkEpochMs.set(nowMs);

                int width = grabber.getImageWidth();
                int height = grabber.getImageHeight();

                // 初始化组件（仅首次）
                if (ctx.ringBuffer == null) {
                    initComponents(ctx, width, height);
                    // 通知AI线程组件已初始化（每任务独立）
                    ctx.initLatch.countDown();
                    log.info("组件初始化完成，通知AI线程: taskId={}", task.getTaskId());
                } else {
                    // 防御：若initLatch仍未释放，释放一次
                    if (ctx.initLatch != null && ctx.initLatch.getCount() > 0) {
                        ctx.initLatch.countDown();
                    }
                }

                log.info("解码器启动: taskId={}, size={}x{}, fps={}, hwaccelEnabled={}, hwaccelMode={}, hwaccelUsed={}, reconnectRound={}",
                    task.getTaskId(), width, height, grabber.getFrameRate(), decodeHwaccelEnabled, decodeHwaccelMode, hwaccelUsed, reconnectRound);

                task.setGrabProcess(createDummyProcess(task));

                final java.util.concurrent.atomic.AtomicReference<FFmpegFrameGrabber> currentGrabberRef =
                    new java.util.concurrent.atomic.AtomicReference<>(grabber);
                currentGrabStartNs = new java.util.concurrent.atomic.AtomicLong(0L);
                grabTimeoutTriggered = new java.util.concurrent.atomic.AtomicBoolean(false);
                grabWatchdogStop = new java.util.concurrent.atomic.AtomicBoolean(false);
                final java.util.concurrent.atomic.AtomicLong currentGrabStartNsRef = currentGrabStartNs;
                final java.util.concurrent.atomic.AtomicBoolean grabTimeoutTriggeredRef = grabTimeoutTriggered;
                final java.util.concurrent.atomic.AtomicBoolean grabWatchdogStopRef = grabWatchdogStop;
                final long watchdogIntervalNs = TimeUnit.MILLISECONDS.toNanos(Math.max(50L, decodeGrabWatchdogIntervalMs));
                final long noFrameReconnectTimeoutMs = Math.max(1000L, decodeNoFrameReconnectTimeoutMs);
                final long firstFrameGraceTimeoutMs = Math.max(noFrameReconnectTimeoutMs, decodeFirstFrameGraceTimeoutMs);
                final java.util.concurrent.atomic.AtomicBoolean firstValidFrameSeenRef = new java.util.concurrent.atomic.AtomicBoolean(false);
                grabWatchdogThread = new Thread(namedRunnable(
                    "GrabWatch-" + cameraId + "-" + taskId,
                    () -> {
                        while (task.isRunning() && !grabWatchdogStopRef.get() && isDecodeSessionActive(ctx, sessionGen)) {
                            long nowWatchMs = System.currentTimeMillis();
                            long heartbeatEpochMs = getDecodeHeartbeatEpochMs(ctx);
                            boolean firstValidFrameSeen = firstValidFrameSeenRef.get();
                            boolean inRecoveryWarmup = isInDecodeRecoveryWarmup(ctx, nowWatchMs);
                            long effectiveNoFrameTimeoutMs = firstValidFrameSeen ? noFrameReconnectTimeoutMs : firstFrameGraceTimeoutMs;
                            if (heartbeatEpochMs > 0L) {
                                long noFrameMs = Math.max(0L, nowWatchMs - heartbeatEpochMs);
                                if (noFrameMs >= effectiveNoFrameTimeoutMs && grabTimeoutTriggeredRef.compareAndSet(false, true)) {
                                    markSourceLost(ctx);
                                    if (!firstValidFrameSeen) {
                                        log.warn("[FIRST_FRAME_TIMEOUT] taskId={}, sessionGen={}, noFrameMs={}, graceTimeoutMs={}, url={}, action=mark_session_lost",
                                            task.getTaskId(), sessionGen, noFrameMs, effectiveNoFrameTimeoutMs, maskUrl(videoStreamUrl));
                                        requestDecodeSessionTakeover(task, ctx, videoStreamUrl, sessionGen, "first_frame_timeout");
                                    } else if (inRecoveryWarmup) {
                                        log.warn("[RECOVERY_WARMUP_NO_FRAME_TIMEOUT] taskId={}, sessionGen={}, noFrameMs={}, timeoutMs={}, warmupUntilMs={}, url={}, action=mark_session_lost",
                                            task.getTaskId(), sessionGen, noFrameMs, effectiveNoFrameTimeoutMs, ctx.recoveryWarmupUntilEpochMs.get(), maskUrl(videoStreamUrl));
                                        requestDecodeSessionTakeover(task, ctx, videoStreamUrl, sessionGen, "recovery_warmup_no_frame_timeout");
                                    } else {
                                        log.warn("[NO_FRAME_TIMEOUT] taskId={}, sessionGen={}, noFrameMs={}, timeoutMs={}, url={}, action=mark_session_lost",
                                            task.getTaskId(), sessionGen, noFrameMs, effectiveNoFrameTimeoutMs, maskUrl(videoStreamUrl));
                                        requestDecodeSessionTakeover(task, ctx, videoStreamUrl, sessionGen, "no_frame_timeout");
                                    }
                                }
                            }
                            if (decodeFastFailEnabled && firstValidFrameSeen && !inRecoveryWarmup && currentGrabStartNsRef != null) {
                                long inFlightGrabStartNs = currentGrabStartNsRef.get();
                                if (inFlightGrabStartNs > 0L) {
                                    long inFlightGrabMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inFlightGrabStartNs);
                                    if (inFlightGrabMs >= decodeFastFailHardSlowGrabMs) {
                                        if (grabTimeoutTriggeredRef.compareAndSet(false, true)) {
                                            markSourceLost(ctx);
                                            log.warn("[FAST_FAIL_HARD_SLOW_GRAB] taskId={}, sessionGen={}, inFlightGrabMs={}, hardThresholdMs={}, url={}, action=mark_session_lost",
                                                task.getTaskId(), sessionGen, inFlightGrabMs, decodeFastFailHardSlowGrabMs, maskUrl(videoStreamUrl));
                                            requestDecodeSessionTakeover(task, ctx, videoStreamUrl, sessionGen, "hard_slow_grab");
                                        }
                                    } else if (inFlightGrabMs >= decodeFastFailSoftSlowGrabMs) {
                                        enterDecodeSuspect(ctx, task, "soft_slow_grab_inflight", inFlightGrabMs, decodeFastFailSoftSlowGrabMs, videoStreamUrl);
                                    }
                                }
                            }
                            if (decodeFastFailEnabled && firstValidFrameSeen && !inRecoveryWarmup && ctx.sessionSuspect.get()) {
                                long suspectSinceMs = ctx.suspectSinceEpochMs.get();
                                if (suspectSinceMs > 0L) {
                                    long suspectAgeMs = Math.max(0L, nowWatchMs - suspectSinceMs);
                                    if (suspectAgeMs >= decodeSuspectNoValidFrameTimeoutMs && grabTimeoutTriggeredRef.compareAndSet(false, true)) {
                                        markSourceLost(ctx);
                                        log.warn("[SUSPECT_NO_VALID_FRAME_TIMEOUT] taskId={}, sessionGen={}, suspectAgeMs={}, timeoutMs={}, url={}, action=mark_session_lost",
                                            task.getTaskId(), sessionGen, suspectAgeMs, decodeSuspectNoValidFrameTimeoutMs, maskUrl(videoStreamUrl));
                                        requestDecodeSessionTakeover(task, ctx, videoStreamUrl, sessionGen, "suspect_no_valid_frame_timeout");
                                    }
                                }
                            }
                            LockSupport.parkNanos(watchdogIntervalNs);
                        }
                    }
                ));
                grabWatchdogThread.setDaemon(true);
                grabWatchdogThread.start();

                // 解码节拍与“清空缓冲”策略
                // - drainEnabled=true：持续grab以避免FFmpeg内部缓冲堆积，然后按decodeFps丢帧保留（直播推荐）
                // - drainEnabled=false：旧逻辑（先sleep再grab），适合离线文件，不建议直播
                final boolean drainEnabled = this.decodeDrainEnabled;
                final long keepIntervalNs = 1_000_000_000L / Math.max(1, decodeFps);  // 目标保留间隔
                long lastKeepNanos = 0L;
                long lastGrabWarnMs = 0L;

                // 帧计数采样
                int sampleInterval = sampleIntervalFrames;  // yml可配置
                int frameCount = 0;
                if (reconnectRound == 0) {
                    log.info("AI采样配置: decodeFps={}, sampleIntervalFrames={}, analysisFps≈{}, drainEnabled={}",
                        decodeFps, sampleInterval, analysisFps, drainEnabled);
                }

                // 动态分辨率适配
                int lastMatW = -1;
                int lastMatH = -1;
                long lastResWarnMs = 0L;
                int consecutiveSlowGrabCount = 0;

                while (task.isRunning()) {

                    if (!drainEnabled) {
                        long nowNanos = System.nanoTime();
                        if (lastKeepNanos == 0L) {
                            lastKeepNanos = nowNanos;
                        }
                        long elapsedNs = nowNanos - lastKeepNanos;
                        if (elapsedNs < keepIntervalNs) {
                            LockSupport.parkNanos(keepIntervalNs - elapsedNs);
                            continue;
                        }
                        lastKeepNanos = nowNanos;
                    }

                    long grabT0 = System.nanoTime();
                    if (grabTimeoutTriggered != null) {
                        grabTimeoutTriggered.set(false);
                    }
                    if (currentGrabStartNs != null) {
                        currentGrabStartNs.set(grabT0);
                    }
                    Frame javaFrame;
                    try {
                        javaFrame = grabber.grabImage();
                    } finally {
                        if (currentGrabStartNs != null) {
                            currentGrabStartNs.set(0L);
                        }
                    }
                    long grabMs = (System.nanoTime() - grabT0) / 1_000_000;
                    if (!isDecodeSessionActive(ctx, sessionGen)) {
                        log.info("[DECODE_SESSION_STALE_AFTER_GRAB] taskId={}, sessionGen={}, activeSessionGen={}, grabMs={}, url={}",
                            task.getTaskId(), sessionGen, ctx.activeDecodeSessionGen.get(), grabMs, maskUrl(videoStreamUrl));
                        break;
                    }
                    long heartbeatBeforeFrameMs = getDecodeHeartbeatEpochMs(ctx);
                    boolean firstValidFrameSeen = firstValidFrameSeenRef.get();
                    long effectiveNoFrameTimeoutMs = firstValidFrameSeen
                        ? Math.max(1000L, decodeNoFrameReconnectTimeoutMs)
                        : Math.max(Math.max(1000L, decodeNoFrameReconnectTimeoutMs), decodeFirstFrameGraceTimeoutMs);
                    long noFrameGapMs = heartbeatBeforeFrameMs > 0L
                        ? Math.max(0L, System.currentTimeMillis() - heartbeatBeforeFrameMs)
                        : grabMs;
                    if ((grabTimeoutTriggered != null && grabTimeoutTriggered.get())
                        || noFrameGapMs >= effectiveNoFrameTimeoutMs) {
                        markSourceLost(ctx);
                        requestDecodeSessionTakeover(task, ctx, videoStreamUrl, sessionGen, firstValidFrameSeen ? "post_grab_no_frame_timeout" : "post_grab_first_frame_timeout");
                        String timeoutType = firstValidFrameSeen ? "no frame timeout/stale session" : "first frame timeout/stale session";
                        throw new RuntimeException(timeoutType + " after " + Math.max(grabMs, noFrameGapMs) + "ms");
                    }
                    if (grabMs >= grabSlowWarnMs) {
                        long nowMs2 = System.currentTimeMillis();
                        if (nowMs2 - lastGrabWarnMs >= warnMinIntervalMs) {
                            lastGrabWarnMs = nowMs2;
                            log.warn("[GRAB_SLOW] taskId={}, grabMs={}ms", task.getTaskId(), grabMs);
                        }
                    }
                    boolean inRecoveryWarmup = isInDecodeRecoveryWarmup(ctx, System.currentTimeMillis());
                    if (decodeFastFailEnabled && firstValidFrameSeen && !inRecoveryWarmup) {
                        if (grabMs >= decodeFastFailHardSlowGrabMs) {
                            markSourceLost(ctx);
                            requestDecodeSessionTakeover(task, ctx, videoStreamUrl, sessionGen, "post_grab_hard_slow_grab");
                            throw new RuntimeException("hard slow grab reached threshold: grabMs=" + grabMs + "ms, hardThresholdMs=" + decodeFastFailHardSlowGrabMs);
                        }
                        if (grabMs >= decodeFastFailSoftSlowGrabMs) {
                            consecutiveSlowGrabCount++;
                            ctx.consecutiveSoftSlowGrabCount.set(consecutiveSlowGrabCount);
                            if (consecutiveSlowGrabCount >= decodeFastFailSoftSlowGrabMaxConsecutive) {
                                enterDecodeSuspect(ctx, task, "consecutive_soft_slow_grab", grabMs, decodeFastFailSoftSlowGrabMs, videoStreamUrl);
                            }
                        } else {
                            consecutiveSlowGrabCount = 0;
                            ctx.consecutiveSoftSlowGrabCount.set(0);
                        }
                    } else {
                        consecutiveSlowGrabCount = 0;
                        ctx.consecutiveSoftSlowGrabCount.set(0);
                    }
                    if (javaFrame == null) {
                        // 连接中断/源流结束：进入重连
                        throw new RuntimeException("grabImage returned null (stream end)");
                    }

                    // 注意：拿到一个非空的 javaFrame 并不等于“源流已恢复”。
                    // 对 RTMP/FLV 来说，短时断流恢复后旧会话可能仍会吐出坏帧；
                    // 只有当该帧成功 convert、成功写入 ringBuffer 后，才算真正恢复。
                    int prevFails = ctx.consecutiveOpenFailures.get();
                    boolean sourceWasLost = ctx.sourceLost.get() || ctx.sourceDead.get() || prevFails > 0;

                    if (drainEnabled) {
                        long nowNanos = System.nanoTime();
                        if (lastKeepNanos > 0L && (nowNanos - lastKeepNanos) < keepIntervalNs) {
                            // 丢弃该帧（只丢业务帧，不丢grab）
                            continue;
                        }
                        lastKeepNanos = nowNanos;
                    }

                    // 时间基准建立
                    if (basePtsUs < 0 && javaFrame.timestamp > 0) {
                        // JavaCV/FFmpegFrameGrabber 的 timestamp 单位本身就是微秒，这里不能再次 *1000，
                        // 否则 hold/对齐年龄会被放大 1000 倍，旧框会更容易漂移到后续帧。
                        basePtsUs = javaFrame.timestamp;
                        baseSystemUs = System.currentTimeMillis() * 1000;
                        log.info("时间基准建立: basePtsUs={}, baseSystemUs={}", basePtsUs, baseSystemUs);
                    }

                    long ptsUs;
                    if (javaFrame.timestamp > 0 && basePtsUs > 0) {
                        long currentPtsUs = javaFrame.timestamp;
                        ptsUs = baseSystemUs + (currentPtsUs - basePtsUs);
                    } else {
                        ptsUs = System.currentTimeMillis() * 1000;
                    }

                    Mat mat;
                    try {
                        mat = decodeConverter.convert(javaFrame);
                    } catch (Exception e) {
                        RuntimeException invalidEx = buildInvalidFrameReconnectException(ctx, task, "convert", e.getMessage());
                        if (invalidEx != null) {
                            throw invalidEx;
                        }
                        continue;
                    }

                    if (mat == null || mat.isNull() || mat.empty()) {
                        RuntimeException invalidEx = buildInvalidFrameReconnectException(ctx, task, "mat_invalid", String.valueOf(mat));
                        if (invalidEx != null) {
                            throw invalidEx;
                        }
                        continue;
                    }

                    long frameId = ctx.frameIdGen.incrementAndGet();
                    int curW = mat.cols();
                    int curH = mat.rows();
                    if (curW > 0 && curH > 0) {
                        if (lastMatW < 0) {
                            lastMatW = curW;
                            lastMatH = curH;
                        } else if (curW != lastMatW || curH != lastMatH) {
                            long nowMs3 = System.currentTimeMillis();
                            if (nowMs3 - lastResWarnMs >= 1000) {
                                lastResWarnMs = nowMs3;
                                log.warn("[RES_CHANGE] taskId={}, {}x{} -> {}x{}", task.getTaskId(), lastMatW, lastMatH, curW, curH);
                            }
                            lastMatW = curW;
                            lastMatH = curH;
                        }
                    }

                    Mat ringMat;
                    try {
                        ringMat = mat.clone();
                    } catch (Exception e) {
                        RuntimeException invalidEx = buildInvalidFrameReconnectException(ctx, task, "ring_clone", e.getMessage());
                        if (invalidEx != null) {
                            throw invalidEx;
                        }
                        continue;
                    }
                    if (ringMat == null || ringMat.isNull() || ringMat.empty()) {
                        RuntimeException invalidEx = buildInvalidFrameReconnectException(ctx, task, "ring_invalid", "frameId=" + frameId);
                        if (invalidEx != null) {
                            throw invalidEx;
                        }
                        continue;
                    }

                    if (!isDecodeSessionActive(ctx, sessionGen)) {
                        try {
                            ringMat.release();
                        } catch (Exception ignore) {
                        }
                        log.info("[DECODE_SESSION_STALE_BEFORE_PUBLISH] taskId={}, sessionGen={}, activeSessionGen={}, frameId={}",
                            task.getTaskId(), sessionGen, ctx.activeDecodeSessionGen.get(), frameId);
                        break;
                    }
                    ctx.ringBuffer.putAndOwn(frameId, ptsUs, ringMat);
                    markValidDecodedFrame(ctx);
                    if (firstValidFrameSeenRef.compareAndSet(false, true)) {
                        log.info("[FIRST_VALID_FRAME] taskId={}, sessionGen={}, frameId={}, reconnectRound={}, graceTimeoutMs={}, recoveryWarmupMs={}, softFastFailMs={}, hardFastFailMs={}",
                            task.getTaskId(), sessionGen, frameId, reconnectRound, firstFrameGraceTimeoutMs, decodeRecoveryWarmupMs, decodeFastFailSoftSlowGrabMs, decodeFastFailHardSlowGrabMs);
                    }
                    ctx.metrics.recordDecode();
                    if (sourceWasLost) {
                        onSourceRecovered(task, ctx, frameId, prevFails, reconnectRound, videoStreamUrl);
                    }

                    if (++frameCount % sampleInterval == 0) {
                        Mat clonedMat;
                        try {
                            // 从 ringMat 再克隆一份给 AI，确保 AI 线程与直播推流线程彻底解耦。
                            clonedMat = ringMat.clone();
                        } catch (Exception e) {
                            log.debug("AI底图克隆失败，跳过采样帧: frameId={}, {}", frameId, e.getMessage());
                            continue;
                        }
                        if (clonedMat == null || clonedMat.isNull() || clonedMat.empty()) {
                            log.debug("AI底图无效，跳过采样帧: frameId={}", frameId);
                            continue;
                        }
                        FrameBytes fb = new FrameBytes(frameId, ptsUs, clonedMat);
                        ctx.aiQueue.offerDropOldest(fb);
                    }

                }

                // task停止，正常退出
                break;

            } catch (Exception e) {
                if (!task.isRunning()) {
                    break;
                }
                if (!isDecodeSessionActive(ctx, sessionGen)) {
                    log.info("[DECODE_SESSION_OBSOLETE_EXIT] taskId={}, sessionGen={}, activeSessionGen={}, err={}",
                        task.getTaskId(), sessionGen, ctx.activeDecodeSessionGen.get(), e.getMessage());
                    break;
                }

                if (!opened) {
                    markSourceLost(ctx);
                    int fails = ctx.consecutiveOpenFailures.incrementAndGet();
                    int backoffFails = Math.min(fails, Math.max(1, decodeOpenFailMaxTimes));
                    long sleepMs = Math.min(decodeReconnectMaxBackoffMs,
                        Math.max(0L, decodeReconnectBaseBackoffMs) * Math.max(1, backoffFails));

                    log.warn("[SOURCE_OPEN_FAIL] taskId={}, sessionGen={}, fails={}/{}, sleepMs={}, err={}",
                        task.getTaskId(), sessionGen, fails, decodeOpenFailMaxTimes, sleepMs, e.getMessage());

                    if (fails >= decodeOpenFailMaxTimes) {
                        markSourceDead(ctx);
                        log.error("[SOURCE_DEAD] taskId={}, 连续{}次打开源流失败，判定为死源并停止解码线程: url={}",
                            task.getTaskId(), fails, maskUrl(videoStreamUrl));
                        break;
                    }

                    if (sleepMs > 0) {
                        try {
                            Thread.sleep(sleepMs);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }

                } else {
                    reconnectRound++;
                    markSourceLost(ctx);
                    int fails = ctx.consecutiveOpenFailures.incrementAndGet();
                    int backoffFails = Math.min(fails, Math.max(1, decodeOpenFailMaxTimes));
                    long sleepMs = (fails <= 1)
                        ? 0L
                        : Math.min(decodeReconnectMaxBackoffMs,
                        Math.max(0L, decodeReconnectBaseBackoffMs) * Math.max(1, backoffFails));

                    log.warn("[SOURCE_LOST] taskId={}, sessionGen={}, fails={}/{}, reconnectRound={}, sleepMs={}, url={}, err={}",
                        task.getTaskId(), sessionGen, fails, decodeOpenFailMaxTimes, reconnectRound, sleepMs, maskUrl(videoStreamUrl), e.getMessage());

                    if (fails >= decodeOpenFailMaxTimes) {
                        markSourceDead(ctx);
                        log.error("[SOURCE_DEAD] taskId={}, 连接中断/重连连续失败{}次，判定为死源并停止解码线程: url={}",
                            task.getTaskId(), fails, maskUrl(videoStreamUrl));
                        break;
                    }

                    if (sleepMs > 0) {
                        try {
                            Thread.sleep(sleepMs);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }

            } finally {
                if (grabWatchdogStop != null) {
                    try {
                        grabWatchdogStop.set(true);
                    } catch (Exception ignore) {
                    }
                }
                if (grabWatchdogThread != null) {
                    try {
                        grabWatchdogThread.interrupt();
                    } catch (Exception ignore) {
                    }
                }
                if (grabber != null) {
                    closeGrabberBestEffort(task, grabber);
                }
            }
        }
    }


    // ======================== 线程2：AI分析线程 ========================


    // ======================== 线程2：AI分析线程 ========================

    /**
     * AI分析线程：
     * 1. 从AI队列poll帧
     * 2. 执行推理（记录p95）
     * 3. 转换为DetectionMeta存入Caffeine
     * 4. 异步任务从RingBuffer重取（切断Mat生命周期）
     */
    /**
     * FFmpeg-Ascend 解码线程：通过外部 ffmpeg 进程把视频解码为 BGR24 rawvideo（pipe:1）。
     * Java 侧按 width*height*3 固定字节读取。
     */

    private void decodeThreadFfmpegCli(VideoInferenceTask task, String videoStreamUrl) {
        final TaskContext ctx = getOrCreateCtx(task);
        int reconnectRound = 0;

        while (task.isRunning()) {
            FfmpegLaunchProcess proc = null;
            boolean opened = false;
            try {
                List<String> cmd = buildFfmpegAscendDecodeCommand(videoStreamUrl);
                log.info("[FFMPEG-ASCEND] 启动解码进程: taskId={}, cmd={}", task.getTaskId(), maskCmd(cmd));

                proc = new FfmpegLaunchProcess(cmd);
                opened = true;
                ctx.lastConnectOkEpochMs.set(System.currentTimeMillis());

                task.setGrabProcess(proc.getProcess());

                int[] wh = proc.waitForResolution(8000);
                if (wh == null) {
                    log.warn("[FFMPEG-ASCEND] 未解析到分辨率，回退 1280x720: taskId={}", task.getTaskId());
                    wh = new int[]{1280, 720};
                }
                int width = wh[0];
                int height = wh[1];
                int frameBytes = width * height * 3;

                if (ctx.ringBuffer == null) {
                    initComponents(ctx, width, height);
                    ctx.initLatch.countDown();
                    log.info("[FFMPEG-ASCEND] 组件初始化完成，通知AI线程: taskId={}, size={}x{}", task.getTaskId(), width, height);
                } else {
                    if (ctx.initLatch != null && ctx.initLatch.getCount() > 0) {
                        ctx.initLatch.countDown();
                    }
                }

                byte[] buf = new byte[frameBytes];
                int sampleInterval = Math.max(1, decodeFps / Math.max(1, analysisFps));
                log.info("[FFMPEG-ASCEND] 解码器启动: taskId={}, decodeFps={}, analysisFps={}, 采样间隔={}帧, reconnectRound={}",
                    task.getTaskId(), decodeFps, analysisFps, sampleInterval, reconnectRound);

                while (task.isRunning() && proc.isAlive()) {
                    int read = readFully(proc.getStdout(), buf, 0, frameBytes);
                    if (read != frameBytes) {
                        throw new RuntimeException("rawvideo read not full: " + read + "/" + frameBytes);
                    }
                    ctx.lastAnyFrameEpochMs.set(System.currentTimeMillis());

                    long frameId = ctx.frameIdGen.incrementAndGet();
                    long ptsUs = System.currentTimeMillis() * 1000L;

                    Mat mat = new Mat(height, width, opencv_core.CV_8UC3);
                    mat.data().put(buf);
                    int prevFails = ctx.consecutiveOpenFailures.get();
                    boolean sourceWasLost = ctx.sourceLost.get() || ctx.sourceDead.get() || prevFails > 0;
                    ctx.ringBuffer.putAndOwn(frameId, ptsUs, mat);
                    markValidDecodedFrame(ctx);
                    ctx.metrics.recordDecode();
                    if (sourceWasLost) {
                        onSourceRecovered(task, ctx, frameId, prevFails, reconnectRound, videoStreamUrl);
                    }

                    if (frameId % sampleInterval == 0) {
                        Mat cloned = mat.clone();
                        ctx.aiQueue.offerDropOldest(new FrameBytes(frameId, ptsUs, cloned));
                    }
                }

                // 正常退出
                break;

            } catch (Exception e) {
                if (!task.isRunning()) break;

                if (!opened) {
                    markSourceLost(ctx);
                    int fails = ctx.consecutiveOpenFailures.incrementAndGet();
                    long sleepMs = Math.min(decodeReconnectMaxBackoffMs,
                        Math.max(0L, decodeReconnectBaseBackoffMs) * Math.max(1, fails));

                    log.warn("[FFMPEG-ASCEND][SOURCE_OPEN_FAIL] taskId={}, fails={}/{}, sleepMs={}, err={}",
                        task.getTaskId(), fails, decodeOpenFailMaxTimes, sleepMs, e.getMessage());

                    if (fails >= decodeOpenFailMaxTimes) {
                        markSourceDead(ctx);
                        log.error("[FFMPEG-ASCEND][SOURCE_DEAD] taskId={}, 连续{}次打开源流失败，判定为死源并停止解码线程: url={}",
                            task.getTaskId(), fails, maskUrl(videoStreamUrl));
                        break;
                    }

                    if (sleepMs > 0) {
                        try {
                            Thread.sleep(sleepMs);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }

                } else {
                    reconnectRound++;
                    markSourceLost(ctx);
                    int fails = ctx.consecutiveOpenFailures.incrementAndGet();
                    long sleepMs = (fails <= 1)
                        ? 0L
                        : Math.min(decodeReconnectMaxBackoffMs,
                        Math.max(0L, decodeReconnectBaseBackoffMs) * Math.max(1, fails));

                    log.warn("[FFMPEG-ASCEND][SOURCE_LOST] taskId={}, fails={}/{}, reconnectRound={}, sleepMs={}, url={}, err={}",
                        task.getTaskId(), fails, decodeOpenFailMaxTimes, reconnectRound, sleepMs, maskUrl(videoStreamUrl), e.getMessage());

                    if (fails >= decodeOpenFailMaxTimes) {
                        markSourceDead(ctx);
                        log.error("[FFMPEG-ASCEND][SOURCE_DEAD] taskId={}, 连接中断/重连连续失败{}次，判定为死源并停止解码线程: url={}",
                            task.getTaskId(), fails, maskUrl(videoStreamUrl));
                        break;
                    }

                    if (sleepMs > 0) {
                        try {
                            Thread.sleep(sleepMs);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }

            } finally {
                try {
                    if (proc != null) proc.close();
                } catch (Exception ignore) {
                }
            }
        }
    }


    /**
     * FFmpeg-Ascend 推流线程：Java 侧把 BGR24 rawvideo 写入 stdin（pipe:0），由 ffmpeg 完成编码/封装/推流。
     */
    private void pushThreadFfmpegCli(VideoInferenceTask task, String pushUrl) {
        FfmpegLaunchProcess proc = null;
        Mat workMat = null;
        try {
            TaskContext ctx = getOrCreateCtx(task);
            FrameSlot firstSlot = waitForFirstFrame(task, 10000);
            if (firstSlot == null) {
                log.error("[FFMPEG-ASCEND] 等待首帧超时: taskId={}", task.getTaskId());
                return;
            }
            int width = firstSlot.getWidth();
            int height = firstSlot.getHeight();
            int block = width * height * 3;

            List<String> cmd = buildFfmpegAscendPushCommand(pushUrl, width, height);
            log.info("[FFMPEG-ASCEND] 启动推流进程: taskId={}, cmd={}", task.getTaskId(), maskCmd(cmd));
            log.info("[FFMPEG-ASCEND] 推流参数: 设备ID={}, 通道ID={}, 编码器={}, 宽度={}, 高度={}, overlayEnabled={}",
                ffmpegAscendDeviceId, ffmpegAscendChannelId, ffmpegAscendEncoder, width, height, overlayEnabled);

            proc = new FfmpegLaunchProcess(cmd);

            // 画框复用Mat：避免每帧clone/new产生GC压力
            if (overlayEnabled) {
                workMat = new Mat(height, width, opencv_core.CV_8UC3);
            }

            java.util.concurrent.atomic.AtomicReference<DetectionMeta> lastMetaRef =
                new java.util.concurrent.atomic.AtomicReference<>(null);

            long frameIntervalNs = 1_000_000_000L / pushFps;
            long lastPushNanos = System.nanoTime();
            byte[] outBuf = new byte[block];

            while (task.isRunning() && task.isPushStreamActive() && proc.isAlive()) {
                long now = System.nanoTime();
                long elapsed = now - lastPushNanos;
                if (elapsed < frameIntervalNs) {
                    LockSupport.parkNanos(frameIntervalNs - elapsed);
                    continue;
                }
                lastPushNanos = now;

                long latestId = ctx.ringBuffer.getLatestFrameId();
                OverlaySelection selection = selectOverlaySelection(ctx, task, latestId, lastMetaRef);
                if (selection == null || selection.slot == null) {
                    continue;
                }

                FrameSlot slot = selection.slot;
                long snapshotFrameId = selection.sourceFrameId;
                int curW = slot.getWidth();
                int curH = slot.getHeight();
                if (curW <= 0 || curH <= 0) continue;

                // 直播链路不能直接持有 slot.getMat() 的共享引用；否则 ring 覆盖时可能出现“框属于旧 frameId，但底图已变成新帧”的错位。
                try {
                    if (workMat == null || workMat.isNull()
                        || workMat.cols() != curW || workMat.rows() != curH) {
                        try {
                            if (workMat != null) workMat.release();
                        } catch (Exception ignore) {
                        }
                        workMat = new Mat(curH, curW, opencv_core.CV_8UC3);
                        // 分辨率变化时同步更新 block 和 outBuf
                        block = curW * curH * 3;
                        outBuf = new byte[block];
                    }
                    if (!slot.copyTo(snapshotFrameId, workMat)) {
                        continue;
                    }
                } catch (Exception e) {
                    log.debug("[FFMPEG-ASCEND] 帧快照失败(跳过): taskId={}, frameId={}, err={}",
                        task.getTaskId(), snapshotFrameId, e.getMessage());
                    continue;
                }

                Mat outputMat = workMat;
                DetectionMeta metaToDraw = selection.meta;
                if (overlayEnabled && metaToDraw != null) {
                    try {
                        drawBoxes(outputMat, metaToDraw);
                    } catch (Exception e) {
                        log.debug("[FFMPEG-ASCEND] 画框失败(保留原快照): taskId={}, err={}",
                            task.getTaskId(), e.getMessage());
                    }
                }

                if (!outputMat.isContinuous()) {
                    outputMat = outputMat.clone();
                }
                outputMat.data().get(outBuf);

                OutputStream out = proc.getStdin();
                long encStart = System.nanoTime();
                out.write(outBuf);
                out.flush();
                long encodeMs = (System.nanoTime() - encStart) / 1_000_000L;
                ctx.metrics.recordPushEncode(encodeMs);
                ctx.metrics.recordPush(encodeMs);

                // 添加硬件编码性能监控
                if (encodeMs > 100) {  // 如果编码耗时超过100ms，记录警告
                    log.warn("[FFMPEG-ASCEND] 硬件编码耗时较长: taskId={}, encodeMs={}", task.getTaskId(), encodeMs);
                }
            }

        } catch (Exception e) {
            log.error("[FFMPEG-ASCEND] 推流线程异常: taskId={}", task.getTaskId(), e);
        } finally {
            try {
                if (workMat != null) workMat.release();
            } catch (Exception ignore) {
            }
            try {
                if (proc != null) proc.close();
            } catch (Exception ignore) {
            }
        }
    }

    /**
     * 验证Ascend硬件加速是否正常工作
     */
    private boolean validateAscendHardwareAcceleration() {
        try {
            // 检查Ascend设备是否可用
            ProcessBuilder pb = new ProcessBuilder("npu-smi", "info");
            Process process = pb.start();
            int exitCode = process.waitFor();
            if (exitCode == 0) {
                log.info("[ASCEND-HW] NPUs detected and accessible");
                return true;
            } else {
                log.warn("[ASCEND-HW] NPU not accessible, exit code: {}", exitCode);
                return false;
            }
        } catch (Exception e) {
            log.warn("[ASCEND-HW] Failed to check NPU availability: {}", e.getMessage());
            try {
                // 尝试另一种方式检查Ascend设备
                ProcessBuilder pb2 = new ProcessBuilder("ls", "/dev/davinci*");
                Process process2 = pb2.start();
                int exitCode2 = process2.waitFor();
                if (exitCode2 == 0) {
                    log.info("[ASCEND-HW] Ascend devices found at /dev/davinci*");
                    return true;
                }
            } catch (Exception e2) {
                log.warn("[ASCEND-HW] Also failed to check /dev/davinci*: {}", e2.getMessage());
            }
            return false;
        }
    }

    /**
     * 初始化Ascend相关配置
     */
    private void initializeAscendConfig() {
        // 验证Ascend硬件加速能力
        boolean hardwareAvailable = validateAscendHardwareAcceleration();
        if (!hardwareAvailable) {
            log.warn("[ASCEND-HW] Ascend硬件不可用，可能回落到软件编解码");
        } else {
            log.info("[ASCEND-HW] Ascend硬件可用，将使用硬件加速编解码");
        }

        // 确保Ascend环境变量设置正确
        if (videoBackend == VideoBackend.FFMPEG_ASCEND_CLI) {
            log.info("[ASCEND-HW] 当前使用FFmpeg-Ascend CLI后端，将启用硬件加速编解码");
            log.info("[ASCEND-HW] 配置详情: decoder={}, encoder={}, deviceId={}, channelId={}",
                ffmpegAscendDecoder, ffmpegAscendEncoder, ffmpegAscendDeviceId, ffmpegAscendChannelId);
        }
    }

    // ======================== FFmpeg-Ascend CLI 辅助方法 ========================

    /**
     * 读满 len 字节；若遇到 EOF，则返回实际读取的字节数（可能小于 len）。
     */
    private static int readFully(InputStream in, byte[] buf, int off, int len) throws IOException {
        int n = 0;
        while (n < len) {
            int r = in.read(buf, off + n, len - n);
            if (r < 0) {
                return n;
            }
            n += r;
        }
        return n;
    }

    /**
     * bash 单引号安全引用：返回形如 'xxx' 的安全字符串。
     * 若原字符串包含单引号，则使用 bash 经典拼接：'a'"'"'b'
     */
    private static String shQuote(String s) {
        if (s == null) return "''";
        return "'" + s.replace("'", "'\"'\"'") + "'";
    }

    /**
     * 用在双引号字符串里（如 export VAR="..."）的转义。
     */
    private static String escapeForDoubleQuotes(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private List<String> buildFfmpegAscendDecodeCommand(String url) {
        // 通过 bash -lc 执行，方便 source CANN 环境并设置 LD_LIBRARY_PATH
        StringBuilder sb = new StringBuilder();

        if (ffmpegAscendUseSetEnv) {
            sb.append("source /usr/local/Ascend/ascend-toolkit/set_env.sh >/dev/null 2>&1 || true; ");
        }
        if (ffmpegAscendLdLibraryPath != null && !ffmpegAscendLdLibraryPath.isBlank()) {
            sb.append("export LD_LIBRARY_PATH=\"")
                .append(escapeForDoubleQuotes(ffmpegAscendLdLibraryPath))
                .append(":$LD_LIBRARY_PATH\"; ");
        }

        // ffmpeg 参数
        sb.append(shQuote(ffmpegAscendBin)).append(' ');
        sb.append("-hide_banner -loglevel info -nostdin -fflags nobuffer -flags low_delay -an -sn -dn ");
        if (url != null && url.startsWith("rtsp://")) {
            sb.append("-rtsp_transport tcp -stimeout 5000000 ");
        }

        // README 要求：第一次使用建议加 -hwaccel ascend 做初始化
        sb.append("-hwaccel ascend ");

        if (ffmpegAscendDeviceId >= 0) {
            sb.append("-device_id ").append(ffmpegAscendDeviceId).append(' ');
        }
        if (ffmpegAscendChannelId >= 0) {
            sb.append("-channel_id ").append(ffmpegAscendChannelId).append(' ');
        }

        sb.append("-c:v ").append(ffmpegAscendDecoder).append(' ');
        sb.append("-i ").append(shQuote(url)).append(' ');
        sb.append("-vf fps=").append(decodeFps).append(' ');
        sb.append("-f rawvideo -pix_fmt bgr24 pipe:1");

        return List.of("bash", "-lc", sb.toString());
    }

    private List<String> buildFfmpegAscendPushCommand(String pushUrl, int width, int height) {
        StringBuilder sb = new StringBuilder();

        if (ffmpegAscendUseSetEnv) {
            sb.append("source /usr/local/Ascend/ascend-toolkit/set_env.sh >/dev/null 2>&1 || true; ");
        }
        if (ffmpegAscendLdLibraryPath != null && !ffmpegAscendLdLibraryPath.isBlank()) {
            sb.append("export LD_LIBRARY_PATH=\"")
                .append(escapeForDoubleQuotes(ffmpegAscendLdLibraryPath))
                .append(":$LD_LIBRARY_PATH\"; ");
        }

        int gop = Math.max(1, pushFps) * 2;

        sb.append(shQuote(ffmpegAscendBin)).append(' ');
        sb.append("-hide_banner -loglevel warning -nostdin ");

        // rawvideo 输入（Java 写 stdin）
        sb.append("-f rawvideo -pix_fmt bgr24 -s ")
            .append(width).append('x').append(height)
            .append(" -r ").append(pushFps)
            .append(" -i pipe:0 ");

        if (pushScaleEnabled) {
            if (width >= height) {
                sb.append("-vf scale=").append(pushScaleWidth).append(":-2 ");
            } else {
                sb.append("-vf scale=-2:").append(pushScaleWidth).append(' ');
            }
        }

        if (ffmpegAscendDeviceId >= 0) {
            sb.append("-device_id ").append(ffmpegAscendDeviceId).append(' ');
        }
        if (ffmpegAscendChannelId >= 0) {
            sb.append("-channel_id ").append(ffmpegAscendChannelId).append(' ');
        }

        sb.append("-c:v ").append(ffmpegAscendEncoder).append(' ');
        sb.append("-g ").append(gop).append(' ');
        // 这里的码率/缓冲可按需放到 yml 做成可配置项
        sb.append("-b:v 1500k -maxrate 1500k -bufsize 3000k ");

        sb.append("-f flv ").append(shQuote(pushUrl));

        return List.of("bash", "-lc", sb.toString());
    }

    private String maskCmd(List<String> cmd) {
        if (cmd == null) return "";
        List<String> out = new java.util.ArrayList<>();
        for (String c : cmd) {
            if (c == null) continue;
            if (c.contains("rtsp://") || c.contains("rtmp://")) {
                out.add(maskUrl(c));
            } else {
                out.add(c);
            }
        }
        return String.join(" ", out);
    }

    private void analyzeThread(VideoInferenceTask task) {
        TaskContext ctx = getOrCreateCtx(task);
        CameraVo camera = cameraService.getCameraById(task.getCameraId());

        // 等待组件初始化（由解码线程负责）- 每任务独立CountDownLatch
        try {
            if (!ctx.initLatch.await(10, TimeUnit.SECONDS)) {
                log.error("组件初始化超时（10s）: taskId={}", task.getTaskId());
                return;
            }
            log.info("AI线程已同步组件初始化: taskId={}", task.getTaskId());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("AI线程等待组件初始化被中断: taskId={}", task.getTaskId());
            return;
        }

        if (ctx.aiQueue == null || ctx.metaCache == null || ctx.metrics == null) {
            log.error("AI线程上下文未就绪: taskId={}, aiQueue={}, metaCache={}, metrics={}",
                task.getTaskId(), ctx.aiQueue != null, ctx.metaCache != null, ctx.metrics != null);
            return;
        }

        final ThreadPoolExecutor exec = getInferExecutor(task);

        while (task.isRunning()) {
            long queueWaitT0 = System.nanoTime();
            FrameBytes fb = null;
            try {
                fb = ctx.aiQueue.poll(500, TimeUnit.MILLISECONDS);
                if (fb == null) {
                    continue;
                }

                long queueWaitMs = (System.nanoTime() - queueWaitT0) / 1_000_000;
                ctx.metrics.recordAiQueueWait(queueWaitMs);

                final String taskId = String.valueOf(task.getTaskId());
                Semaphore limiter = null;
                if (isSharedInferMode()) {
                    limiter = getOrCreateSharedLimiter(taskId);
                    if (!limiter.tryAcquire()) {
                        ctx.metrics.recordDropAi();
                        // 丢弃时释放clone出来的Mat，避免native内存堆积
                        if (fb.getMat() != null && !fb.getMat().isNull()) {
                            try {
                                fb.getMat().release();
                            } catch (Exception ignore) {
                            }
                        }
                        continue;
                    }
                }

                FrameInferTask inferTask = new FrameInferTask(task, camera, fb, ctx, limiter);
                try {
                    exec.execute(inferTask);
                } catch (RejectedExecutionException reject) {
                    ctx.metrics.recordDropAi();
                    inferTask.releaseNow();
                }

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (fb != null && fb.getMat() != null && !fb.getMat().isNull()) {
                    try {
                        fb.getMat().release();
                    } catch (Exception ignore) {
                    }
                }
                break;
            } catch (Exception e) {
                log.error("AI调度线程异常: taskId={}", task.getTaskId(), e);
                if (fb != null && fb.getMat() != null && !fb.getMat().isNull()) {
                    try {
                        fb.getMat().release();
                    } catch (Exception ignore) {
                    }
                }
            }
        }

        shutdownInferExecutorIfPerTask(task.getTaskId());
    }


    /**
     * 单帧推理任务：在线程池中执行。
     * fb.mat 来自解码线程 clone，必须在这里释放。
     */
    private void runInferenceOneFrame(VideoInferenceTask task, CameraVo camera, FrameBytes fb, TaskContext ctx) {
        long inferT0 = System.nanoTime();
        // 在推理开始前立即克隆 Mat，避免后续 RingBuffer 覆盖导致帧不匹配
        // fb.mat 来自解码线程的 clone，推理期间 RingBuffer 可能已被新帧覆盖
        Mat stableMat = null;
        if (fb.getMat() != null && !fb.getMat().isNull()) {
            try {
                stableMat = fb.getMat().clone();
            } catch (Exception e) {
                log.debug("克隆 Mat 失败：frameId={}, {}", fb.getFrameId(), e.getMessage());
            }
        }

        try {
            if (!task.isRunning()) {
                return;
            }

            // AI推理（5秒超时）
            FrameResult result = frameAggregator.processFrame(camera, task.getTaskId(), fb)
                .get(5, TimeUnit.SECONDS);

            if (result == null || result.getAnalysisResult() == null) {
                ctx.metrics.recordAiNoResult();
                return;
            }

            AnalysisResultVo vo = result.getAnalysisResult();
            long inferMs = (System.nanoTime() - inferT0) / 1_000_000;
            ctx.metrics.recordInfer(inferMs);

            DetectionMeta meta = DetectionMeta.fromAnalysisResult(
                fb.getFrameId(),
                fb.getPtsUs(),
                task.getTaskId(),
                camera.getCameraId(),
                vo,
                vo.getScaleRatio(),
                vo.getOriginalWidth(),
                vo.getOriginalHeight()
            );

            ctx.metaCache.put(fb.getFrameId(), meta);
            ctx.latestAnalyzedFrameId.accumulateAndGet(fb.getFrameId(), Math::max);
            ctx.metrics.recordMetaStored();

            // 跟踪器校准：推理低频产出的检测框
            // - ctx.trackerManager: 推流叠框用
            // - ctx.notifyTrackerManagerByScene: 告警去重用（按sceneId隔离，支持场景级tracker参数）
            TrackerManager overlayTm = ctx.trackerManager;
            if (overlayTm != null) {
                try {
                    overlayTm.onDetections(meta);
                } catch (Exception ex) {
                    log.debug("Overlay-Tracker更新失败(忽略继续): {}", ex.getMessage());
                }
            }

            // 按sceneId获取对应的 notify tracker，并更新
            if (notifyTrackDedupEnabled && meta.getBoxes() != null && !meta.getBoxes().isEmpty()) {
                // 收集所有涉及的 sceneId
                java.util.Set<Long> involvedSceneIds = new java.util.HashSet<>();
                for (DetectionMeta.BBox box : meta.getBoxes()) {
                    Long sceneId = box.getSceneId();
                    if (sceneId == null || sceneId <= 0) {
                        sceneId = -1L; // 无场景ID归为全局组
                    }
                    involvedSceneIds.add(sceneId);
                }

                // 对每个场景的 tracker 进行更新
                for (Long sceneId : involvedSceneIds) {
                    TrackerManager notifyTm = getOrCreateNotifyTrackerManager(ctx, sceneId);
                    if (notifyTm != null) {
                        try {
                            notifyTm.onDetections(meta);
                        } catch (Exception ex) {
                            log.debug("Notify-Tracker更新失败(sceneId={}): {}", sceneId, ex.getMessage());
                        }
                    }
                }
            }

            if (vo.getBoxes() != null && !vo.getBoxes().isEmpty()) {
                // 传递克隆的 Mat 给异步任务，确保图片与帧 ID 严格对应。
                // 只有在异步任务真正接管所有权时，当前线程才不再释放 stableMat。
                boolean notifyMatOwnedByAsync = submitAsyncTasks(task, camera, fb.getFrameId(), fb.getPtsUs(), vo, meta, stableMat);
                if (notifyMatOwnedByAsync) {
                    stableMat = null;
                }
            }
        } catch (TimeoutException e) {
            ctx.metrics.recordAiTimeout();
            log.warn("AI推理超时: taskId={}, frameId={}", task.getTaskId(), fb.getFrameId());
        } catch (Exception e) {
            ctx.metrics.recordAiError();
            log.error("AI推理失败: taskId={}, frameId={}", task.getTaskId(), fb.getFrameId(), e);
        } finally {
            // 释放克隆的 Mat（如果存在）
            if (stableMat != null && !stableMat.isNull()) {
                try {
                    stableMat.release();
                } catch (Exception e) {
                    log.debug("释放克隆 Mat 失败：frameId={}, {}", fb.getFrameId(), e.getMessage());
                }
            }
            // 释放原始 Mat（来自 fb）
            if (fb.getMat() != null && !fb.getMat().isNull()) {
                try {
                    fb.getMat().release();
                } catch (Exception e) {
                    log.debug("释放 Mat 失败：frameId={}, {}", fb.getFrameId(), e.getMessage());
                }
            }
        }
    }

    /**
     * 推理任务 Runnable：携带 FrameBytes，以便在“被丢弃”时能及时释放 Mat。
     * - 正常执行：runInferenceOneFrame(...) 内部会在 finally 释放 Mat
     * - 被拒绝/被丢弃：通过 releaseNow() 主动释放 Mat，避免内存泄漏
     */
    private final class FrameInferTask implements Runnable {
        private final VideoInferenceTask task;
        private final CameraVo camera;
        private final FrameBytes fb;
        private final TaskContext ctx;
        // shared 模式下用于归还“每路在途任务许可”；per_task 模式为 null
        private final Semaphore limiter;
        private final java.util.concurrent.atomic.AtomicBoolean released = new java.util.concurrent.atomic.AtomicBoolean(false);

        private FrameInferTask(VideoInferenceTask task, CameraVo camera, FrameBytes fb, TaskContext ctx, Semaphore limiter) {
            this.task = task;
            this.camera = camera;
            this.fb = fb;
            this.ctx = ctx;
            this.limiter = limiter;
        }

        @Override
        public void run() {
            String oldName = null;
            // per_task 模式线程名已包含 cameraId/taskId；shared 模式这里临时注入路标识，便于排查
            if (isSharedInferMode()) {
                Thread t = Thread.currentThread();
                oldName = t.getName();
                String cameraId = String.valueOf(task.getCameraId());
                String taskId = String.valueOf(task.getTaskId());
                t.setName("Infer|" + instanceId + "|cam=" + cameraId + "|task=" + taskId);
            }
            try {
                runInferenceOneFrame(task, camera, fb, ctx);
            } finally {
                released.set(true);
                if (limiter != null) {
                    try {
                        limiter.release();
                    } catch (Exception ignore) {
                    }
                }
                if (oldName != null) {
                    try {
                        Thread.currentThread().setName(oldName);
                    } catch (Exception ignore) {
                    }
                }
            }
        }

        public void releaseNow() {
            if (released.getAndSet(true)) {
                return;
            }
            if (fb != null && fb.getMat() != null && !fb.getMat().isNull()) {
                try {
                    fb.getMat().release();
                } catch (Exception ignore) {
                }
            }
            if (limiter != null) {
                try {
                    limiter.release();
                } catch (Exception ignore) {
                }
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
    private void pushThread(VideoInferenceTask task, String pushUrl) {

        // 根据后端选择推流实现
        if (videoBackend == VideoBackend.FFMPEG_ASCEND_CLI) {
            // Ascend CLI 路径本身就是按task独立进程，不会混流
            pushThreadFfmpegCli(task, pushUrl);
            return;
        }

        TaskContext ctx = getOrCreateCtx(task);
        FFmpegFrameRecorder recorder = null;
        final OpenCVFrameConverter.ToMat pushConverter = new OpenCVFrameConverter.ToMat();

        try {
            // 等待组件初始化（每任务独立）
            if (!ctx.initLatch.await(10, TimeUnit.SECONDS)) {
                log.error("组件初始化超时（10s）: taskId={}", task.getTaskId());
                return;
            }

            final RingBuffer ringBuffer = ctx.ringBuffer;
            final DropOldestQueue aiQueue = ctx.aiQueue;
            final Metrics metrics = ctx.metrics;

            if (ringBuffer == null) {
                log.error("ringBuffer未初始化: taskId={}", task.getTaskId());
                return;
            }

            FrameSlot firstSlot = ringBuffer.waitLatest(5000);
            if (firstSlot == null) {
                log.error("等待首帧超时: taskId={}", task.getTaskId());
                return;
            }

            int srcW = firstSlot.getWidth();
            int srcH = firstSlot.getHeight();

            // 计算输出尺寸：固定长边=pushScaleWidth，等比缩放，确保偶数
            int outW = srcW;
            int outH = srcH;
            if (pushScaleEnabled && srcW > 0 && srcH > 0) {
                int targetLong = Math.max(2, pushScaleWidth);
                int longSide = Math.max(srcW, srcH);
                double scale = targetLong * 1.0 / longSide;
                outW = (int) Math.round(srcW * scale);
                outH = (int) Math.round(srcH * scale);
                if ((outW & 1) == 1) outW += 1;
                if ((outH & 1) == 1) outH += 1;
                if (outW < 2) outW = 2;
                if (outH < 2) outH = 2;
            }
            ctx.pushOutW = outW;
            ctx.pushOutH = outH;
            // resize 复用对象，避免每帧 new Size(...) 产生额外GC压力
            final Size pushOutSize = new Size(outW, outH);

            // 复用Mat：pushWorkMat(原图尺寸) + pushOutMat(输出尺寸)
            if (ctx.pushWorkMat == null || ctx.pushWorkMat.isNull() || ctx.pushWorkMat.cols() != srcW || ctx.pushWorkMat.rows() != srcH) {
                try {
                    if (ctx.pushWorkMat != null) ctx.pushWorkMat.release();
                } catch (Exception ignore) {
                }
                ctx.pushWorkMat = new Mat(srcH, srcW, opencv_core.CV_8UC3);
            }
            if (ctx.pushOutMat == null || ctx.pushOutMat.isNull() || ctx.pushOutMat.cols() != outW || ctx.pushOutMat.rows() != outH) {
                try {
                    if (ctx.pushOutMat != null) ctx.pushOutMat.release();
                } catch (Exception ignore) {
                }
                ctx.pushOutMat = new Mat(outH, outW, opencv_core.CV_8UC3);
            }

            recorder = new FFmpegFrameRecorder(pushUrl, outW, outH);
            recorder.setFormat("flv");
            recorder.setFrameRate(pushFps);
            recorder.setVideoBitrate(1_500_000);
            recorder.setPixelFormat(org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_YUV420P);

            int gop = Math.max(1, pushFps) * 2;
            try {
                recorder.setGopSize(gop);
            } catch (Exception ignore) {
            }
            try {
                recorder.setOption("fflags", "nobuffer");
            } catch (Exception ignore) {
            }
            try {
                recorder.setOption("flags", "low_delay");
            } catch (Exception ignore) {
            }
            try {
                recorder.setOption("flush_packets", "1");
            } catch (Exception ignore) {
            }
            try {
                recorder.setOption("muxdelay", "0");
            } catch (Exception ignore) {
            }
            try {
                recorder.setOption("muxpreload", "0");
            } catch (Exception ignore) {
            }
            try {
                recorder.setOption("max_interleave_delta", "0");
            } catch (Exception ignore) {
            }
            try {
                recorder.setOption("flvflags", "no_duration_filesize");
            } catch (Exception ignore) {
            }
            if (pushUrl != null && (pushUrl.startsWith("rtmp://") || pushUrl.startsWith("rtmps://"))) {
                try {
                    recorder.setOption("rtmp_live", "live");
                } catch (Exception ignore) {
                }
                try {
                    recorder.setOption("rtmp_buffer", "0");
                } catch (Exception ignore) {
                }
            }

            boolean useNvenc = false;
            String preferEnc = (pushEncoderPrefer == null ? "auto" : pushEncoderPrefer).toLowerCase(Locale.ROOT);
            try {
                if ("auto".equals(preferEnc) || "nvenc".equals(preferEnc) || "h264_nvenc".equals(preferEnc)) {
                    if (org.bytedeco.ffmpeg.global.avcodec.avcodec_find_encoder_by_name("h264_nvenc") != null) {
                        recorder.setVideoCodec(org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_ID_H264);
                        recorder.setVideoCodecName("h264_nvenc");
                        recorder.setVideoOption("preset", "p1");
                        recorder.setVideoOption("tune", "ll");
                        // 明确GOP与IDR：避免不同驱动/ffmpeg版本下默认keyint偏大引发观感“周期性卡顿”
                        recorder.setVideoOption("g", String.valueOf(gop));
                        recorder.setVideoOption("forced-idr", "1");
                        recorder.setVideoOption("rc-lookahead", "0");
                        recorder.setVideoOption("rc", "cbr");
                        recorder.setVideoOption("bf", "0");
                        useNvenc = true;
                    }
                }

                if (!useNvenc && ("h264_v4l2m2m".equals(preferEnc) || "v4l2m2m".equals(preferEnc))) {
                    if (org.bytedeco.ffmpeg.global.avcodec.avcodec_find_encoder_by_name("h264_v4l2m2m") != null) {
                        recorder.setVideoCodec(org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_ID_H264);
                        recorder.setVideoCodecName("h264_v4l2m2m");
                        recorder.setVideoOption("g", String.valueOf(gop));
                        recorder.setVideoOption("num_output_buffers", "32");
                        recorder.setVideoOption("num_capture_buffers", "16");
                        useNvenc = true; // 借用标志位避免进入x264分支
                    }
                }
            } catch (Exception ignore) {
            }

            if (!useNvenc) {
                recorder.setVideoCodec(org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_ID_H264);
                recorder.setVideoCodecName("libx264");
                recorder.setVideoOption("preset", "ultrafast");
                recorder.setVideoOption("tune", "zerolatency");
                recorder.setVideoOption("x264-params", "keyint=" + gop + ":min-keyint=" + gop + ":scenecut=0:bframes=0:ref=1");
            }

            log.info("启动编码器: taskId={}, src={}x{} -> out={}x{}, bitrate=1.5Mbps, pushFps={}, encoder={}, scaleEnabled={}, scaleWidth={}",
                task.getTaskId(), srcW, srcH, outW, outH, pushFps, (useNvenc ? "h264_nvenc" : "libx264"), pushScaleEnabled, pushScaleWidth);
            recorder.start();
            long pushStartNanos = System.nanoTime();
            log.info("编码器启动成功: taskId={}, 推流线程开始循环", task.getTaskId());

            long effectiveHoldMaxAgeMs = holdMaxAgeMs;
            if (analysisFps <= 2 && effectiveHoldMaxAgeMs < 600) {
                effectiveHoldMaxAgeMs = 600;
                log.info("自动调整holdMaxAge: {} -> {}ms", holdMaxAgeMs, effectiveHoldMaxAgeMs);
            }

            long frameIntervalNs = 1_000_000_000L / pushFps;
            long lastPushNanos = System.nanoTime();
            long lastStatsLogMs = 0L;
            long lastJitterWarnMs = 0L;

            java.util.concurrent.atomic.AtomicReference<DetectionMeta> lastMetaRef = new java.util.concurrent.atomic.AtomicReference<>(null);
            boolean hasRepeat = false;
            long lastRenderedSourceFrameId = -1L;
            long lastFreshBaseFrameEpochMs = 0L;
            long lastNoFreshBaseFrameWarnMs = 0L;

            while (task.isRunning() && task.getPushStreamActive().get()) {
                long nowNanos = System.nanoTime();
                long elapsedNs = nowNanos - lastPushNanos;
                // 若此处周期性出现>3帧间隔的抖动，往往不是编码器，而是：
                // 1) STW GC / 2) 同步日志IO阻塞 / 3) 源流grab阻塞
                if (elapsedNs > frameIntervalNs * 3L) {
                    long nowMs = System.currentTimeMillis();
                    long elapsedMs = elapsedNs / 1_000_000;
                    long expectMs = frameIntervalNs / 1_000_000;
                    if (elapsedMs >= pushJitterWarnMs && (nowMs - lastJitterWarnMs >= warnMinIntervalMs)) {
                        lastJitterWarnMs = nowMs;
                        log.warn("[PUSH_JITTER] taskId={}, elapsedMs={} (expectMs≈{} )", task.getTaskId(), elapsedMs, expectMs);
                    }
                }
                if (elapsedNs < frameIntervalNs) {
                    LockSupport.parkNanos(frameIntervalNs - elapsedNs);
                    continue;
                }

                long latest = ringBuffer.getLatestFrameId();
                OverlaySelection selection = selectOverlaySelection(ctx, task, latest, lastMetaRef);
                FrameSlot slot = (selection != null) ? selection.slot : null;
                long target = (selection != null) ? selection.sourceFrameId : (latest - getEffectiveDelayFrames(ctx, latest));
                DetectionMeta metaToDraw = (selection != null) ? selection.meta : null;
                if (slot == null) {
                    long nowMs = System.currentTimeMillis();
                    long noFreshBaseFrameMs = lastFreshBaseFrameEpochMs > 0L ? Math.max(0L, nowMs - lastFreshBaseFrameEpochMs) : Long.MAX_VALUE;
                    if (pushStopRepeatWhenNoFreshBaseFrame && hasRepeat && lastFreshBaseFrameEpochMs > 0L
                        && noFreshBaseFrameMs >= pushStopRepeatNoFreshBaseFrameMs) {
                        if (nowMs - lastNoFreshBaseFrameWarnMs >= warnMinIntervalMs) {
                            lastNoFreshBaseFrameWarnMs = nowMs;
                            log.warn("[PUSH_NO_FRESH_BASE_FRAME_HOLD] taskId={}, noFreshBaseFrameMs={}, holdMs={}, action=skip_repeat",
                                task.getTaskId(), noFreshBaseFrameMs, pushStopRepeatNoFreshBaseFrameMs);
                        }
                        metrics.recordDropPush();
                        lastPushNanos = System.nanoTime();
                        continue;
                    }
                    // 缺帧：仅在底图仍然较新时复用上一帧输出；超过阈值则停更，避免长时间冻结旧画面。
                    if (hasRepeat) {
                        try {
                            if (pushWallclockTimestampEnabled) {
                                try {
                                    long tsUs = (System.nanoTime() - pushStartNanos) / 1000;
                                    recorder.setTimestamp(Math.max(0, tsUs));
                                } catch (Exception ignore) {
                                }
                            }
                            Frame repeatFrame = pushConverter.convert(ctx.pushOutMat);
                            recorder.record(repeatFrame);
                            long e2eMs = ctx.lastIngestMsForRepeat > 0 ? Math.max(0, nowMs - ctx.lastIngestMsForRepeat) : 0;
                            metrics.recordE2E(e2eMs);
                        } catch (Exception e) {
                            metrics.recordDropPush();
                        }
                    } else {
                        metrics.recordDropPush();
                    }
                    lastPushNanos = System.nanoTime();
                    continue;
                }

                int curSrcW = slot.getWidth();
                int curSrcH = slot.getHeight();
                if (curSrcW <= 0 || curSrcH <= 0) {
                    metrics.recordDropPush();
                    lastPushNanos = System.nanoTime();
                    continue;
                }

                // 动态分辨率适配：源流分辨率可能在运行中变化，推流侧复用Mat必须随之重建。
                if (ctx.pushWorkMat == null || ctx.pushWorkMat.isNull()
                    || ctx.pushWorkMat.cols() != curSrcW || ctx.pushWorkMat.rows() != curSrcH) {
                    try {
                        if (ctx.pushWorkMat != null) ctx.pushWorkMat.release();
                    } catch (Exception ignore) {
                    }
                    ctx.pushWorkMat = new Mat(curSrcH, curSrcW, opencv_core.CV_8UC3);
                }

                // 原子快照：先把 slot 中与 frameId 严格匹配的底图复制出来，再叠框/缩放/编码。
                // 解决直播画面就不会因为 RingBuffer 槽位被后续帧覆盖而出现“框对不上底图”。
                if (!slot.copyTo(target, ctx.pushWorkMat)) {
                    metrics.recordDropPush();
                    lastPushNanos = System.nanoTime();
                    continue;
                }

                long pbIngestMs = slot.getIngestEpochMs();
                long nowFrameMs = System.currentTimeMillis();
                boolean freshBaseFrame = (target != lastRenderedSourceFrameId) || lastFreshBaseFrameEpochMs <= 0L;
                if (freshBaseFrame) {
                    lastRenderedSourceFrameId = target;
                    lastFreshBaseFrameEpochMs = nowFrameMs;
                } else if (pushStopRepeatWhenNoFreshBaseFrame && lastFreshBaseFrameEpochMs > 0L) {
                    long noFreshBaseFrameMs = Math.max(0L, nowFrameMs - lastFreshBaseFrameEpochMs);
                    if (noFreshBaseFrameMs >= pushStopRepeatNoFreshBaseFrameMs) {
                        if (nowFrameMs - lastNoFreshBaseFrameWarnMs >= warnMinIntervalMs) {
                            lastNoFreshBaseFrameWarnMs = nowFrameMs;
                            log.warn("[PUSH_NO_FRESH_BASE_FRAME_HOLD] taskId={}, noFreshBaseFrameMs={}, holdMs={}, lastFrameId={}, action=skip_stale_base",
                                task.getTaskId(), noFreshBaseFrameMs, pushStopRepeatNoFreshBaseFrameMs, target);
                        }
                        metrics.recordDropPush();
                        lastPushNanos = System.nanoTime();
                        continue;
                    }
                }

                // 叠框策略已在 selectOverlaySelection 中确定：
                // - 严格绑定模式下优先使用“框与原帧同 frameId”的 exact meta；
                // - 无 exact meta 时默认退回原图（不再把旧框强行画到更新的视频帧上）。

                long t0All = System.nanoTime();
                long drawMs = 0;
                Mat inputMat = ctx.pushWorkMat;
                if (overlayEnabled && metaToDraw != null) {
                    try {
                        drawBoxes(inputMat, metaToDraw);
                        drawMs = (System.nanoTime() - t0All) / 1_000_000;
                    } catch (Exception e) {
                        // draw失败则保留底图快照
                        inputMat = ctx.pushWorkMat;
                    }
                }

                long tResize0 = System.nanoTime();
                // 写入输出Mat（缩放/不缩放都写到pushOutMat，便于缺帧复用且零分配）
                try {
                    if (pushScaleEnabled) {
                        opencv_imgproc.resize(inputMat, ctx.pushOutMat, pushOutSize);
                    } else {
                        // 即便关闭缩放，也必须确保输出尺寸稳定（避免源流动态分辨率导致copyTo失败）
                        if (inputMat.cols() != outW || inputMat.rows() != outH) {
                            opencv_imgproc.resize(inputMat, ctx.pushOutMat, pushOutSize);
                        } else {
                            inputMat.copyTo(ctx.pushOutMat);
                        }
                    }
                } catch (Exception e) {
                    metrics.recordDropPush();
                    lastPushNanos = System.nanoTime();
                    continue;
                }
                long resizeMs = (System.nanoTime() - tResize0) / 1_000_000;

                long tConvert0 = System.nanoTime();
                Frame frame = null;
                try {
                    frame = pushConverter.convert(ctx.pushOutMat);
                } catch (Exception e) {
                    metrics.recordDropPush();
                    lastPushNanos = System.nanoTime();
                    continue;
                }
                long convertMs = (System.nanoTime() - tConvert0) / 1_000_000;
                if (frame == null) {
                    metrics.recordDropPush();
                    lastPushNanos = System.nanoTime();
                    continue;
                }

                long encodeT0 = System.nanoTime();
                try {
                    if (pushWallclockTimestampEnabled) {
                        try {
                            long tsUs = (System.nanoTime() - pushStartNanos) / 1000;
                            recorder.setTimestamp(Math.max(0, tsUs));
                        } catch (Exception ignore) {
                        }
                    }
                    recorder.record(frame);
                } catch (Exception e) {
                    long encodeMs = (System.nanoTime() - encodeT0) / 1_000_000;
                    long totalMs = (System.nanoTime() - t0All) / 1_000_000;
                    if (totalMs >= 200) {
                        long nowMs2 = System.currentTimeMillis();
                        if (nowMs2 - lastJitterWarnMs >= warnMinIntervalMs) {
                            lastJitterWarnMs = nowMs2;
                            log.warn("[STUTTER] taskId={}, target={}, totalMs={} (drawMs={}, resizeMs={}, convertMs={}, encodeMs={})",
                                task.getTaskId(), target, totalMs, drawMs, resizeMs, convertMs, encodeMs);
                        }
                    }
                    log.warn("推流编码异常(但继续): target={}, encodeMs={}ms, error={}",
                        target, encodeMs, e.getMessage());
                    metrics.recordDropPush();
                    lastPushNanos = System.nanoTime();
                    continue;
                }

                long encodeMs = (System.nanoTime() - encodeT0) / 1_000_000;
                long totalMs = (System.nanoTime() - t0All) / 1_000_000;
                if (totalMs >= 200) {
                    long nowMs2 = System.currentTimeMillis();
                    if (nowMs2 - lastJitterWarnMs >= warnMinIntervalMs) {
                        lastJitterWarnMs = nowMs2;
                        log.warn("[STUTTER] taskId={}, target={}, totalMs={} (drawMs={}, resizeMs={}, convertMs={}, encodeMs={})",
                            task.getTaskId(), target, totalMs, drawMs, resizeMs, convertMs, encodeMs);
                    }
                }
                // 周期性卡顿定位：编码超过100ms时打一次warn
                if (encodeMs >= encodeSlowWarnMs) {
                    log.warn("[ENCODE_SLOW] taskId={}, target={}, encodeMs={}ms", task.getTaskId(), target, encodeMs);
                }

                long nowMs = System.currentTimeMillis();
                long e2eMs = (pbIngestMs > 0) ? Math.max(0, nowMs - pbIngestMs) : 0;
                metrics.recordE2E(e2eMs);

                // 允许缺帧复用
                ctx.lastIngestMsForRepeat = pbIngestMs;
                hasRepeat = true;

                lastPushNanos = System.nanoTime();

                // 统计日志限频：避免推流线程频繁写日志导致同步Appender阻塞
                if (pushStatsLogEnabled) {
                    if (lastStatsLogMs == 0L) {
                        lastStatsLogMs = nowMs;
                    }
                    if (nowMs - lastStatsLogMs >= pushStatsLogIntervalMs) {
                        lastStatsLogMs = nowMs;
                        double hitRate = metrics.getMetaHitRate();
                        String ringStats = ringBuffer.getStats();
                        String queueStats = aiQueue != null ? aiQueue.getStats() : "aiQueue=null";
                        log.info("taskId={}, target={}, meta命中={}, e2e={}ms, ring={}, queue={}",
                            task.getTaskId(), target, String.format("%.1f%%", hitRate), e2eMs, ringStats, queueStats);
                    }
                }
            }

        } catch (Exception e) {
            log.error("推流线程异常（严重）: taskId={}, error={}", task.getTaskId(), e.getMessage(), e);
        } finally {
            task.getPushStreamActive().set(false);
            task.setPushStreamThread(null);
            if (recorder != null) {
                try {
                    recorder.stop();
                    recorder.release();
                } catch (Exception e) {
                    log.error("关闭recorder失败", e);
                }
            }
        }
    }


// ======================== 辅助方法 ========================

    /**
     * 初始化组件
     */
    private void initComponents(TaskContext ctx, int width, int height) {
        if (ctx == null) {
            return;
        }

        ctx.ringBuffer = new RingBuffer(ringCapacity);

        ctx.metaCache = Caffeine.newBuilder()
            .expireAfterWrite(metaTTL, TimeUnit.MILLISECONDS)
            .maximumSize(2000)
            .recordStats()
            .build();

        ctx.aiQueue = new DropOldestQueue(aiQueueCapacity);
        ctx.holdPolicy = new HoldPolicy(holdMaxAgeMs, holdMaxGapFrames, analysisFps);
        ctx.metrics = new Metrics();

        // 初始化为当前时间：启动后若长时间无有效帧则触发自动停止
        ctx.lastValidFrameEpochMs.set(System.currentTimeMillis());
        ctx.lastAnyFrameEpochMs.set(0L);
        ctx.consecutiveInvalidFrameCount.set(0);
        ctx.idleStopTriggered.set(false);

        // 跟踪器：用于推流每帧补框（每任务独立）
        TrackerManager overlayTracker = createOverlayTrackerManager();
        if (overlayTracker != null) {
            log.info("Tracker启用: taskId={}, type={}, iouTh={}, maxLostFrames={}, highConf={}, lowConf={}, alpha={}, beta={}",
                ctx.taskId, trackerType, trackerIouThreshold, trackerMaxLostFrames, trackerHighConf, trackerLowConf, trackerAlpha, trackerBeta);
        } else {
            log.info("Tracker未启用: taskId={}", ctx.taskId);
        }
        ctx.trackerManager = overlayTracker;

        // 告警去重：trackId级别（可与叠框tracker解耦）
        if (notifyTrackDedupEnabled) {
            // 不再在此处创建全局 notifyTrackerManager，改为按 sceneId 懒加载
            log.info("告警trackId去重启用: taskId={}, tracker(type={}, iouTh={}, maxLostFrames={}, highConf={}, lowConf={})",
                ctx.taskId,
                notifyTrackerType,
                notifyTrackerIouThreshold,
                notifyTrackerMaxLostFrames,
                notifyTrackerHighConf,
                notifyTrackerLowConf);
        } else {
            log.info("告警trackId去重未启用: taskId={}", ctx.taskId);
        }

        log.info("组件初始化完成: taskId={}, ringCapacity={}, metaTTL={}ms",
            ctx.taskId, ringCapacity, metaTTL);
    }


    // ======================== 推理线程池：线程命名 + 隔离策略 ========================

    /**
     * 获取推理线程池：默认 per_task（强隔离）
     */
    private ThreadPoolExecutor getInferExecutor(VideoInferenceTask task) {
        final String mode = (inferPoolMode == null ? "per_task" : inferPoolMode)
            .trim().toLowerCase(Locale.ROOT);
        if ("shared".equals(mode)) {
            return getOrCreateSharedInferExecutor();
        }
        final String taskId = String.valueOf(task.getTaskId());
        final String cameraId = String.valueOf(task.getCameraId());
        return inferExecutorsByTask.computeIfAbsent(taskId, id -> createInferExecutorPerTask(cameraId, id));
    }

    private boolean isSharedInferMode() {
        final String mode = (inferPoolMode == null ? "per_task" : inferPoolMode)
            .trim().toLowerCase(Locale.ROOT);
        return "shared".equals(mode);
    }

    /**
     * shared 模式下：每路在途任务限流器（运行+排队）
     */
    private Semaphore getOrCreateSharedLimiter(String taskId) {
        final int max = Math.max(1, this.sharedMaxInflightPerTask);
        return sharedInflightLimiters.computeIfAbsent(taskId, k -> new Semaphore(max));
    }

    /**
     * per_task：创建独立线程池（强隔离），线程名包含 cameraId/taskId/序号
     */
    private ThreadPoolExecutor createInferExecutorPerTask(String cameraId, String taskId) {
        final int p = Math.max(1, this.inferParallelism);
        final int q = Math.max(1, this.inferQueueCapacity);
        final AtomicInteger seq = inferThreadSeqByTask.computeIfAbsent(taskId, k -> new AtomicInteger(1));

        final ThreadFactory tf = r -> {
            Thread t = new Thread(r);
            t.setDaemon(true);
            t.setName("Infer-" + cameraId + "-" + taskId + "-" + seq.getAndIncrement());
            t.setUncaughtExceptionHandler((th, ex) -> log.error("推理线程未捕获异常: {}", th.getName(), ex));
            return t;
        };

        // 自定义拒绝策略：丢弃队列最老任务，并及时释放其 Mat，避免内存泄漏
        ThreadPoolExecutor ex = new ThreadPoolExecutor(
            p,
            p,
            0L,
            TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(q),
            tf,
            (r, executor) -> {
                if (executor.isShutdown()) {
                    releaseIfFrameInferTask(r);
                    return;
                }
                Runnable dropped = executor.getQueue().poll();
                releaseIfFrameInferTask(dropped);
                if (!executor.getQueue().offer(r)) {
                    releaseIfFrameInferTask(r);
                }
            }
        );
        ex.prestartAllCoreThreads();
        log.info("per_task 推理线程池初始化: cameraId={}, taskId={}, parallelism={}, queueCapacity={}",
            cameraId, taskId, p, q);
        return ex;
    }

    /**
     * shared：创建全局共享线程池。线程名包含序号；隔离弱
     */
    private ThreadPoolExecutor getOrCreateSharedInferExecutor() {
        if (sharedInferExecutor != null) {
            return sharedInferExecutor;
        }
        synchronized (this) {
            if (sharedInferExecutor != null) {
                return sharedInferExecutor;
            }
            final int p = Math.max(1, this.inferParallelism);
            final int q = Math.max(1, this.inferQueueCapacity);
            final ThreadFactory tf = r -> {
                Thread t = new Thread(r);
                t.setDaemon(true);
                t.setName("Infer-SHARED-" + sharedInferThreadSeq.getAndIncrement());
                t.setUncaughtExceptionHandler((th, ex) -> log.error("共享推理线程未捕获异常: {}", th.getName(), ex));
                return t;
            };
            sharedInferExecutor = new ThreadPoolExecutor(
                p, p, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(q),
                tf,
                (r, executor) -> {
                    if (executor.isShutdown()) {
                        releaseIfFrameInferTask(r);
                        return;
                    }
                    Runnable dropped = executor.getQueue().poll();
                    releaseIfFrameInferTask(dropped);
                    if (!executor.getQueue().offer(r)) {
                        releaseIfFrameInferTask(r);
                    }
                }
            );
            sharedInferExecutor.prestartAllCoreThreads();
            log.info("shared 推理线程池初始化: parallelism={}, queueCapacity={}", p, q);
            return sharedInferExecutor;
        }
    }

    private void shutdownInferExecutorIfPerTask(Object taskIdObj) {
        final String mode = (inferPoolMode == null ? "per_task" : inferPoolMode)
            .trim().toLowerCase(Locale.ROOT);
        if (!"per_task".equals(mode)) {
            return;
        }
        if (taskIdObj == null) {
            return;
        }
        final String taskId = String.valueOf(taskIdObj);
        ThreadPoolExecutor ex = inferExecutorsByTask.remove(taskId);
        if (ex != null) {
            try {
                ex.shutdownNow();
            } catch (Exception ignore) {
            }
        }
        inferThreadSeqByTask.remove(taskId);
    }

    private void shutdownSharedInferExecutorIfEnabled() {
        final String mode = (inferPoolMode == null ? "per_task" : inferPoolMode)
            .trim().toLowerCase(Locale.ROOT);
        if (!"shared".equals(mode)) {
            return;
        }
        ThreadPoolExecutor ex = sharedInferExecutor;
        if (ex != null) {
            try {
                ex.shutdownNow();
            } catch (Exception ignore) {
            }
        }
        sharedInferExecutor = null;
    }

    private void releaseIfFrameInferTask(Runnable r) {
        if (r instanceof FrameInferTask) {
            try {
                ((FrameInferTask) r).releaseNow();
            } catch (Exception ignore) {
            }
        }
    }

    /**
     * 等待首帧
     */
    private FrameSlot waitForFirstFrame(VideoInferenceTask task, long timeoutMs) {
        TaskContext ctx = getCtxOrNull(task);
        if (ctx == null || ctx.ringBuffer == null) {
            return null;
        }
        RingBuffer ringBuffer = ctx.ringBuffer;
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
     * 直播清晰度：加粗线宽 + 放大字体 + 标签底色 + 白字描边
     * (委托给 OpenCVDrawer 并附加样式参数)
     */
    private void drawBoxes(Mat mat, DetectionMeta meta) {
        if (mat == null || mat.isNull() || mat.empty() || meta == null) {
            return;
        }

        final int imgW = mat.cols();
        final int imgH = mat.rows();

        // 按输出分辨率做一个轻量自适应（默认 640 长边时倍率≈1）
        double scaleMul = 1.0;
        try {
            int longSide = Math.max(imgW, imgH);
            scaleMul = Math.max(0.8, Math.min(3.0, longSide / 640.0)); // 适当放宽上限
        } catch (Exception ignore) {
        }

        final int boxTh = Math.max(1, (int) Math.round(this.overlayBoxThickness * scaleMul));
        final int textTh = Math.max(1, (int) Math.round(this.overlayFontThickness * scaleMul));
        final double fontScale = Math.max(0.1, this.overlayFontScale * scaleMul);
        final int pad = Math.max(0, (int) Math.round(this.overlayLabelPadding * scaleMul));

        OpenCVDrawer.drawBoundingBoxesInPlace(mat, meta, boxTh, fontScale, textTh, pad);
    }


    /**
     * 告警去重 Key：优先使用 trackId（跨帧稳定），避免“同物体多次告警”。
     * - key 只在 task 维度内使用（缓存为 TaskContext 私有），因此无需拼 taskId/cameraId。
     * - trackId 在当前实现中是“按 label 分桶”的，因此 key 需包含 label。
     * - 若 trackId 缺失（少见：tracker未赋值/低置信度未建轨迹），回退到粗粒度空间签名，
     * 以至少抑制短时间内的重复告警。
     */
    private String buildNotifyDedupKey(DetectionMeta.BBox b) {
        if (b == null) {
            return null;
        }
        String label = (b.getLabel() == null ? "" : b.getLabel());
        Integer tid = b.getTrackId();
        if (tid != null) {
            return label + "#" + tid;
        }
        // fallback：量化中心点+宽高（16px 网格），仅用于无 trackId 的兜底
        float cx = (b.getX1() + b.getX2()) * 0.5f;
        float cy = (b.getY1() + b.getY2()) * 0.5f;
        float w = Math.max(1f, b.getX2() - b.getX1());
        float h = Math.max(1f, b.getY2() - b.getY1());
        int qx = Math.round(cx / 16f);
        int qy = Math.round(cy / 16f);
        int qw = Math.round(w / 16f);
        int qh = Math.round(h / 16f);
        return label + "#noid:" + qx + "," + qy + "," + qw + "," + qh;
    }

    private TrackerManager createOverlayTrackerManager() {
        if (!trackerEnabled) {
            return null;
        }
        return new TrackerManager(
            trackerType,
            trackerIouThreshold,
            trackerMaxLostFrames,
            trackerHighConf,
            trackerLowConf,
            false,
            trackerAlpha,
            trackerBeta
        );
    }

    private TrackerManager createNotifyTrackerManager() {
        if (!notifyTrackDedupEnabled) {
            return null;
        }
        return new TrackerManager(
            notifyTrackerType,
            notifyTrackerIouThreshold,
            notifyTrackerMaxLostFrames,
            notifyTrackerHighConf,
            notifyTrackerLowConf,
            true
        );
    }

    /**
     * 按场景获取或创建 Notify TrackerManager
     * 使用场景级配置（如果存在），否则 fallback 到全局默认配置
     *
     * @param ctx 任务上下文
     * @param sceneId 场景ID（<=0 表示全局默认）
     * @return TrackerManager 实例
     */
    private TrackerManager getOrCreateNotifyTrackerManager(TaskContext ctx, Long sceneId) {
        if (ctx == null || !notifyTrackDedupEnabled) {
            return null;
        }

        // 允许sceneId为null或-1（使用全局默认配置）
        Long cacheKey = (sceneId != null && sceneId > 0) ? sceneId : -1L;

        return ctx.notifyTrackerManagerByScene.computeIfAbsent(cacheKey, sid -> {
            // 获取场景级配置（sid<=0时返回全局默认配置）
            DedupSceneConfig config = getSceneDedupConfig(sid > 0 ? sid : null);

            TrackerManager tm = new TrackerManager(
                config.getTrackerType(),
                config.getTrackerIouThreshold(),
                config.getTrackerMaxLostFrames(),
                config.getTrackerHighConf(),
                config.getTrackerLowConf(),
                true
            );

            log.info("创建场景级 Notify Tracker: taskId={}, sceneId={}, type={}, iouTh={}, maxLostFrames={}, highConf={}, lowConf={}",
                ctx.taskId, sid, config.getTrackerType(), config.getTrackerIouThreshold(),
                config.getTrackerMaxLostFrames(), config.getTrackerHighConf(), config.getTrackerLowConf());

            return tm;
        });
    }

    private void resetTrackersForRecovery(TaskContext ctx) {
        if (ctx == null || !overlayRecoveryResetTrackers) {
            return;
        }
        try {
            ctx.trackerManager = createOverlayTrackerManager();
        } catch (Exception e) {
            log.debug("恢复期重置 overlay tracker 失败: taskId={}, err={}", ctx.taskId, e.getMessage());
        }

        // 清空所有场景的 notify tracker
        try {
            if (ctx.notifyTrackerManagerByScene != null) {
                int clearedCount = ctx.notifyTrackerManagerByScene.size();
                ctx.notifyTrackerManagerByScene.clear();
                log.info("恢复期重置所有场景的 notify tracker: taskId={}, clearedCount={}", ctx.taskId, clearedCount);
            }
        } catch (Exception e) {
            log.debug("恢复期重置 notify tracker 失败: taskId={}, err={}", ctx.taskId, e.getMessage());
        }

        // 【新增】清空所有场景的去重缓存
        try {
            if (ctx.notifiedTrackKeyCacheByScene != null) {
                int clearedCount = ctx.notifiedTrackKeyCacheByScene.size();
                ctx.notifiedTrackKeyCacheByScene.clear();
                log.info("恢复期清空notified缓存: taskId={}, clearedScenes={}", ctx.taskId, clearedCount);
            }
            if (ctx.pendingTrackKeyCacheByScene != null) {
                ctx.pendingTrackKeyCacheByScene.clear();
            }
        } catch (Exception e) {
            log.debug("恢复期清空去重缓存失败: taskId={}, err={}", ctx.taskId, e.getMessage());
        }
    }

    private int dropPendingInferTasksForRecovery(VideoInferenceTask task) {
        if (task == null || isSharedInferMode()) {
            return 0;
        }
        ThreadPoolExecutor ex = inferExecutorsByTask.get(String.valueOf(task.getTaskId()));
        if (ex == null) {
            return 0;
        }
        int dropped = 0;
        Runnable r;
        while ((r = ex.getQueue().poll()) != null) {
            releaseIfFrameInferTask(r);
            dropped++;
        }
        return dropped;
    }

    private long getDecodeHeartbeatEpochMs(TaskContext ctx) {
        if (ctx == null) {
            return -1L;
        }
        // 关键修正：解码会话是否“健康”应以“最近一次有效帧”作为心跳，
        // 不能以“任意 grab 到一个 frame（哪怕后续 convert/写 ring 失败）”作为心跳。
        // 否则在短时断流恢复后，旧会话持续吐坏帧时会一直顶住 no-frame 超时，导致既不重连也不恢复。
        long lastValidFrameMs = ctx.lastValidFrameEpochMs.get();
        long lastConnectOkMs = ctx.lastConnectOkEpochMs.get();
        return Math.max(lastValidFrameMs, lastConnectOkMs);
    }

    private RuntimeException buildInvalidFrameReconnectException(TaskContext ctx, VideoInferenceTask task, String stage, String detail) {
        int invalidCount = (ctx == null) ? 0 : ctx.consecutiveInvalidFrameCount.incrementAndGet();
        if (invalidCount <= 1 || invalidCount >= decodeInvalidFrameMaxConsecutive) {
            log.warn("[INVALID_FRAME] taskId={}, stage={}, invalidCount={}/{}, detail={}",
                task.getTaskId(), stage, invalidCount, decodeInvalidFrameMaxConsecutive, detail == null ? "" : detail);
        }
        if (invalidCount >= decodeInvalidFrameMaxConsecutive) {
            markSourceLost(ctx);
            return new RuntimeException("consecutive invalid frames reached threshold: count=" + invalidCount + ", stage=" + stage + ", detail=" + detail);
        }
        return null;
    }

    private boolean isInDecodeRecoveryWarmup(TaskContext ctx, long nowMs) {
        if (ctx == null) {
            return false;
        }
        long untilMs = ctx.recoveryWarmupUntilEpochMs.get();
        return untilMs > 0L && nowMs < untilMs;
    }

    private void enterDecodeSuspect(TaskContext ctx, VideoInferenceTask task, String reason, long valueMs, long thresholdMs, String videoStreamUrl) {
        if (ctx == null) {
            return;
        }
        long nowMs = System.currentTimeMillis();
        if (ctx.sessionSuspect.compareAndSet(false, true)) {
            ctx.suspectSinceEpochMs.set(nowMs);
            log.warn("[SESSION_SUSPECT] taskId={}, reason={}, valueMs={}, thresholdMs={}, suspectTimeoutMs={}, url={}",
                task.getTaskId(), reason, valueMs, thresholdMs, decodeSuspectNoValidFrameTimeoutMs, maskUrl(videoStreamUrl));
        } else if (ctx.suspectSinceEpochMs.get() <= 0L) {
            ctx.suspectSinceEpochMs.set(nowMs);
        }
    }

    private void clearDecodeSuspect(TaskContext ctx) {
        if (ctx == null) {
            return;
        }
        ctx.sessionSuspect.set(false);
        ctx.suspectSinceEpochMs.set(0L);
        ctx.consecutiveSoftSlowGrabCount.set(0);
    }

    private void markValidDecodedFrame(TaskContext ctx) {
        if (ctx == null) {
            return;
        }
        long nowMs = System.currentTimeMillis();
        ctx.lastValidFrameEpochMs.set(nowMs);
        ctx.lastAnyFrameEpochMs.set(nowMs);
        ctx.consecutiveInvalidFrameCount.set(0);
        clearDecodeSuspect(ctx);
    }

    private void markSourceLost(TaskContext ctx) {
        if (ctx == null) {
            return;
        }
        long nowMs = System.currentTimeMillis();
        if (ctx.sourceLost.compareAndSet(false, true)) {
            ctx.sourceLostSinceEpochMs.set(nowMs);
        } else if (ctx.sourceLostSinceEpochMs.get() <= 0L) {
            ctx.sourceLostSinceEpochMs.set(nowMs);
        }
        clearDecodeSuspect(ctx);
        ctx.recoveryWarmupUntilEpochMs.set(0L);
    }

    private void markSourceDead(TaskContext ctx) {
        if (ctx == null) {
            return;
        }
        markSourceLost(ctx);
        ctx.sourceDead.set(true);
        ctx.decodeTakeoverInProgress.set(false);
    }

    private void onSourceRecovered(VideoInferenceTask task, TaskContext ctx, long recoveredFrameId, int prevFails, int reconnectRound, String videoStreamUrl) {
        if (ctx == null) {
            return;
        }
        ctx.consecutiveOpenFailures.set(0);
        ctx.decodeTakeoverInProgress.set(false);
        ctx.sourceLost.set(false);
        ctx.sourceDead.set(false);
        ctx.sourceLostSinceEpochMs.set(0L);
        ctx.consecutiveInvalidFrameCount.set(0);
        clearDecodeSuspect(ctx);
        long recoveryWarmupUntilMs = System.currentTimeMillis() + Math.max(0L, decodeRecoveryWarmupMs);
        ctx.recoveryWarmupUntilEpochMs.set(recoveryWarmupUntilMs);
        ctx.overlayRecoveryStartFrameId.set(recoveredFrameId);
        long untilFrameId = recoveredFrameId + Math.max(0, overlayRecoveryGraceFrames);
        ctx.overlayRecoveryUntilFrameId.set(untilFrameId);
        ctx.lastOverlayRenderedFrameId.set(0L);

        int clearedAiQueue = 0;
        if (overlayRecoveryClearAiQueue && ctx.aiQueue != null) {
            try {
                clearedAiQueue = ctx.aiQueue.size();
                ctx.aiQueue.clear();
            } catch (Exception ignore) {
            }
        }
        int droppedInferTasks = 0;
        if (overlayRecoveryDropPendingInferTasks) {
            try {
                droppedInferTasks = dropPendingInferTasksForRecovery(task);
            } catch (Exception ignore) {
            }
        }
        resetTrackersForRecovery(ctx);

        log.info("[SOURCE_RECOVERED] taskId={}, prevFails={}, reconnectRound={}, recoveredFrameId={}, recoveryUntilFrameId={}, recoveryWarmupUntilMs={}, extraDelayFrames={}, clearedAiQueue={}, droppedInferTasks={}, url={}",
            task.getTaskId(), prevFails, reconnectRound, recoveredFrameId, untilFrameId, recoveryWarmupUntilMs, overlayRecoveryExtraDelayFrames, clearedAiQueue, droppedInferTasks, maskUrl(videoStreamUrl));
    }

    private boolean shouldUseOverlayRecoveryBoost(TaskContext ctx, long latestFrameId) {
        if (!overlayRecoveryEnabled || ctx == null || latestFrameId <= 0) {
            return false;
        }
        long recoveryUntil = ctx.overlayRecoveryUntilFrameId.get();
        if (recoveryUntil <= 0 || latestFrameId > recoveryUntil) {
            return false;
        }
        long latestAnalyzedFrameId = ctx.latestAnalyzedFrameId.get();
        long backlogIfNoBoost = (latestFrameId - delayFrames) - latestAnalyzedFrameId;
        long maxSafeFrames = Math.max(1, sampleIntervalFrames);
        return latestAnalyzedFrameId <= 0 || backlogIfNoBoost > maxSafeFrames;
    }

    private int getEffectiveDelayFrames(TaskContext ctx, long latestFrameId) {
        int effective = Math.max(0, delayFrames);
        if (shouldUseOverlayRecoveryBoost(ctx, latestFrameId)) {
            effective += Math.max(0, overlayRecoveryExtraDelayFrames);
        }
        return effective;
    }

    private OverlaySelection findStrictExactOverlaySelection(TaskContext ctx,
                                                             long latestFrameId,
                                                             java.util.concurrent.atomic.AtomicReference<DetectionMeta> lastMetaRef) {
        if (ctx == null || ctx.ringBuffer == null || ctx.metaCache == null) {
            return null;
        }
        long watermarkFrameId = latestFrameId - getEffectiveDelayFrames(ctx, latestFrameId);
        if (watermarkFrameId <= 0) {
            return null;
        }

        long latestAnalyzed = ctx.latestAnalyzedFrameId.get();
        long upper = Math.min(watermarkFrameId, latestAnalyzed);
        if (upper <= 0) {
            return null;
        }

        long searchWindow = Math.max(1, overlayExactSearchFrames);
        long lower = Math.max(1L, upper - searchWindow + 1);
        long lastRendered = ctx.lastOverlayRenderedFrameId.get();
        if (lastRendered > 0) {
            lower = Math.max(lower, lastRendered + 1);
        }

        for (long frameId = upper; frameId >= lower; frameId--) {
            DetectionMeta exactMeta = ctx.metaCache.getIfPresent(frameId);
            if (exactMeta == null) {
                continue;
            }
            FrameSlot slot = ctx.ringBuffer.get(frameId);
            if (slot == null) {
                continue;
            }
            ctx.lastOverlayRenderedFrameId.accumulateAndGet(frameId, Math::max);
            lastMetaRef.set(exactMeta);
            if (ctx.metrics != null) {
                ctx.metrics.recordMetaHit();
            }
            return new OverlaySelection(slot, exactMeta, frameId, true);
        }
        return null;
    }

    private OverlaySelection selectOverlaySelection(TaskContext ctx,
                                                    VideoInferenceTask task,
                                                    long latestFrameId,
                                                    java.util.concurrent.atomic.AtomicReference<DetectionMeta> lastMetaRef) {
        if (ctx == null || ctx.ringBuffer == null) {
            return null;
        }
        long targetFrameId = latestFrameId - getEffectiveDelayFrames(ctx, latestFrameId);
        if (targetFrameId <= 0) {
            return null;
        }

        if (!overlayEnabled) {
            FrameSlot rawSlot = ctx.ringBuffer.get(targetFrameId);
            return rawSlot != null ? new OverlaySelection(rawSlot, null, targetFrameId, false) : null;
        }

        if (overlayStrictFrameBinding) {
            OverlaySelection exactSelection = findStrictExactOverlaySelection(ctx, latestFrameId, lastMetaRef);
            if (exactSelection != null) {
                return exactSelection;
            }
            FrameSlot rawTargetSlot = ctx.ringBuffer.get(targetFrameId);
            if (rawTargetSlot == null) {
                return null;
            }
            DetectionMeta fallbackMeta = null;
            if (overlayAllowTemporalFallback) {
                fallbackMeta = resolveOverlayMeta(ctx, task, targetFrameId, rawTargetSlot.getPtsUs(), lastMetaRef);
            } else if (ctx.metrics != null) {
                ctx.metrics.recordMetaMiss();
            }
            return new OverlaySelection(rawTargetSlot, fallbackMeta, targetFrameId, false);
        }

        FrameSlot targetSlot = ctx.ringBuffer.get(targetFrameId);
        if (targetSlot == null) {
            return null;
        }
        DetectionMeta metaToDraw = resolveOverlayMeta(ctx, task, targetFrameId, targetSlot.getPtsUs(), lastMetaRef);
        return new OverlaySelection(targetSlot, metaToDraw, targetFrameId, false);
    }

    private boolean isOverlayBacklogTooLarge(TaskContext ctx, long targetFrameId) {
        if (ctx == null) {
            return false;
        }
        long latestAnalyzedFrameId = ctx.latestAnalyzedFrameId.get();
        if (latestAnalyzedFrameId <= 0 || targetFrameId <= latestAnalyzedFrameId) {
            return false;
        }
        long backlogFrames = targetFrameId - latestAnalyzedFrameId;
        long maxSafeFrames = Math.max(1, sampleIntervalFrames);
        return backlogFrames > maxSafeFrames;
    }

    private DetectionMeta resolveOverlayMeta(TaskContext ctx,
                                             VideoInferenceTask task,
                                             long targetFrameId,
                                             long targetPtsUs,
                                             java.util.concurrent.atomic.AtomicReference<DetectionMeta> lastMetaRef) {
        if (ctx == null || !overlayEnabled) {
            return null;
        }

        DetectionMeta exactMeta = null;
        if (ctx.metaCache != null) {
            exactMeta = ctx.metaCache.getIfPresent(targetFrameId);
        }
        if (exactMeta != null) {
            lastMetaRef.set(exactMeta);
            if (ctx.metrics != null) {
                ctx.metrics.recordMetaHit();
            }
            return exactMeta;
        }

        if (isOverlayBacklogTooLarge(ctx, targetFrameId)) {
            if (ctx.metrics != null) {
                ctx.metrics.recordMetaMiss();
            }
            return null;
        }

        if (ctx.trackerManager != null) {
            try {
                DetectionMeta trackerMeta = ctx.trackerManager.getOverlayMeta(
                    targetFrameId, targetPtsUs, task.getTaskId(), String.valueOf(task.getCameraId()));
                if (trackerMeta != null) {
                    return trackerMeta;
                }
            } catch (Exception ex) {
                log.debug("Tracker叠框失败(忽略继续): {}", ex.getMessage());
            }
        }

        DetectionMeta holdMeta = ctx.holdPolicy != null
            ? ctx.holdPolicy.pickHoldMeta(targetFrameId, targetPtsUs, lastMetaRef.get())
            : null;
        if (holdMeta != null) {
            if (ctx.metrics != null) {
                ctx.metrics.recordMetaHold();
            }
            return holdMeta;
        }

        if (ctx.metrics != null) {
            ctx.metrics.recordMetaMiss();
        }
        return null;
    }

    /**
     * 提交异步任务（从 RingBuffer 重取）
     *
     * @param task      任务
     * @param camera    相机
     * @param frameId   帧 ID
     * @param ptsUs     PTS 时间戳
     * @param vo        分析结果
     * @param meta      检测元数据
     * @param clonedMat 推理开始时克隆的 Mat，确保图片与帧 ID 严格对应
     */
    public boolean submitAsyncTasks(VideoInferenceTask task, CameraVo camera,
                                    long frameId, long ptsUs, AnalysisResultVo vo, DetectionMeta meta, Mat clonedMat) {
        TaskContext ctx = getCtxOrNull(task);
        if (ctx == null || ctx.ringBuffer == null) {
            return false;
        }
        if (!notifyRedisEnabled) {
            return false;
        }

        // ======================== 【改造】按场景分组的trackId级别去重 ========================
        if (meta == null || meta.getBoxes() == null || meta.getBoxes().isEmpty()) {
            return false;
        }

        final List<DetectionMeta.BBox> boxes = meta.getBoxes();

        // 按sceneId分组处理
        java.util.Map<Long, List<Integer>> sceneToBoxIndices = new java.util.HashMap<>();
        for (int i = 0; i < boxes.size(); i++) {
            DetectionMeta.BBox b = boxes.get(i);
            Long sceneId = b.getSceneId(); // 假设BBox中有sceneId字段
            if (sceneId == null) {
                sceneId = -1L; // 无场景ID归为一组
            }
            sceneToBoxIndices.computeIfAbsent(sceneId, k -> new java.util.ArrayList<>()).add(i);
        }

        // 对每个场景分别进行去重判断
        final ArrayList<Integer> keepIdx = new ArrayList<>();
        final java.util.Map<Long, List<String>> sceneToKeepKeys = new java.util.HashMap<>();

        for (java.util.Map.Entry<Long, List<Integer>> entry : sceneToBoxIndices.entrySet()) {
            Long sceneId = entry.getKey();
            List<Integer> boxIndices = entry.getValue();

            // 获取该场景的去重配置（sceneId<=0时使用全局默认配置）
            DedupSceneConfig sceneConfig = getSceneDedupConfig(sceneId > 0 ? sceneId : null);
            log.debug("场景去重配置: taskId={}, sceneId={}, enabled={}, expireMs={}ms",
                ctx.taskId, sceneId, sceneConfig.isEnabled(), sceneConfig.getExpireMs());

            if (!sceneConfig.isEnabled()) {
                // 该场景未启用去重,全部保留
                log.info("场景未启用去重，保留所有box: taskId={}, sceneId={}, boxCount={}",
                    ctx.taskId, sceneId, boxIndices.size());
                keepIdx.addAll(boxIndices);
                continue;
            }

            // 获取该场景的缓存（使用原始sceneId作为缓存key，包括-1）
            Cache<String, Boolean> notifiedCache = getOrCreateNotifiedCache(ctx, sceneId);
            Cache<String, Boolean> pendingCache = getOrCreatePendingCache(ctx, sceneId);

            if (notifiedCache == null || pendingCache == null) {
                log.warn("无法获取场景去重缓存: taskId={}, sceneId={}, 跳过该组box", ctx.taskId, sceneId);
                keepIdx.addAll(boxIndices);
                continue;
            }

            // 对该场景内的box进行去重
            for (int idx : boxIndices) {
                DetectionMeta.BBox b = boxes.get(idx);
                String key = buildNotifyDedupKey(b);
                if (key == null) {
                    log.debug("去重key为空: taskId={}, sceneId={}, trackId={}, label={}",
                        ctx.taskId, sceneId, b.getTrackId(), b.getLabel());
                    continue;
                }

                if (notifiedCache.getIfPresent(key) != null) {
                    log.debug("已告警过，跳过: taskId={}, sceneId={}, key={}", ctx.taskId, sceneId, key);
                    continue; // 已告警过
                }

                // 并发保护
                if (pendingCache.asMap().putIfAbsent(key, Boolean.TRUE) != null) {
                    log.debug("并发保护命中，跳过: taskId={}, sceneId={}, key={}", ctx.taskId, sceneId, key);
                    continue;
                }

                keepIdx.add(idx);
                sceneToKeepKeys.computeIfAbsent(sceneId, k -> new java.util.ArrayList<>()).add(key);
                log.debug("保留该box用于告警: taskId={}, sceneId={}, trackId={}, label={}, key={}",
                    ctx.taskId, sceneId, b.getTrackId(), b.getLabel(), key);
            }
        }

        if (keepIdx.isEmpty()) {
            return false;
        }

        DetectionMeta notifyMeta = meta;
        AnalysisResultVo notifyVo = vo;

        // 构造 notifyMeta（不修改 metaCache 中的原 meta，避免推流叠框/回溯被影响）
        try {
            ArrayList<DetectionMeta.BBox> keepBoxes = new ArrayList<>(keepIdx.size());
            for (int idx : keepIdx) {
                if (idx >= 0 && idx < boxes.size()) {
                    keepBoxes.add(boxes.get(idx));
                }
            }
            DetectionMeta m = new DetectionMeta();
            m.setFrameId(meta.getFrameId());
            m.setPtsUs(meta.getPtsUs());
            m.setTaskId(meta.getTaskId());
            m.setCameraId(meta.getCameraId());
            m.setCreateTimeMs(meta.getCreateTimeMs());
            m.setScaleRatio(meta.getScaleRatio());
            m.setOriginalWidth(meta.getOriginalWidth());
            m.setOriginalHeight(meta.getOriginalHeight());
            m.setBoxes(keepBoxes);
            notifyMeta = m;
        } catch (Exception ex) {
            // 构造失败则退化为原 meta（但仍保留 keepKeys/pending 约束）
            notifyMeta = meta;
        }

        // 过滤 vo.boxes：告警中仅包含“首次出现的 track”
        try {
            List<?> vb = notifyVo.getBoxes();
            if (vb != null && !vb.isEmpty()) {
                ArrayList<Object> keep = new ArrayList<>(keepIdx.size());
                for (int idx : keepIdx) {
                    if (idx >= 0 && idx < vb.size()) {
                        keep.add(vb.get(idx));
                    }
                }
                if (!keep.isEmpty()) {
                    // 优先走 setBoxes；若没有/异常则尝试就地 clear+addAll
                    try {
                        //noinspection unchecked
                        notifyVo.setBoxes((List) keep);
                    } catch (Throwable t) {
                        try {
                            //noinspection unchecked
                            ((List) vb).clear();
                            //noinspection unchecked
                            ((List) vb).addAll(keep);
                        } catch (Throwable ignore) {
                            // 兜底：无法修改则忽略（消息内仍包含原 boxes）
                        }
                    }
                } else {
                    // 过滤后为空，则撤销 pending，让后续帧仍可触发
                    for (List<String> keys : sceneToKeepKeys.values()) {
                        // 需要找到对应的pendingCache并invalidate
                        // 这里简化处理，因为keep为空时直接返回false
                    }
                    return false;
                }
            }
        } catch (Exception ex) {
            // ignore
        }

        // 通知限频：避免高频检测导致大量JPEG编码与GC/短暂停顿
        Long notifyAcceptedAt = null;
        if (notifyMinIntervalMs > 0) {
            long now = System.currentTimeMillis();
            long last = ctx.lastNotifyEpochMs.get();
            if (last > 0 && (now - last) < notifyMinIntervalMs) {
                // 限频命中，撤销所有pending
                for (java.util.Map.Entry<Long, List<String>> entry : sceneToKeepKeys.entrySet()) {
                    try {
                        Cache<String, Boolean> pendingCache = getOrCreatePendingCache(ctx, entry.getKey());
                        if (pendingCache != null) {
                            pendingCache.invalidateAll(entry.getValue());
                        }
                    } catch (Exception ignore) {
                    }
                }
                return false;
            }
            notifyAcceptedAt = now;
        }

        final DetectionMeta finalMetaForNotify = notifyMeta;
        final AnalysisResultVo finalVoForNotify = notifyVo;
        final java.util.Map<Long, List<String>> finalSceneToKeepKeys = sceneToKeepKeys;
        final Mat notifyOwnedMat = clonedMat;

        // 告警任务：构造图片数据后，写入 Redis 队列
        boolean accepted = boundedExecutors.submitNotify(() -> {
            Mat matToUse = null;
            boolean shouldReleaseFallbackMat = false;
            try {
                byte[] imageBytes = new byte[0];
                byte[] traceabilityImage = new byte[0];
                if (notifyImageEnabled) {
                    // 优先使用推理线程提前克隆好的 Mat，确保图片与 frameId 严格对应。
                    if (notifyOwnedMat != null && !notifyOwnedMat.isNull() && !notifyOwnedMat.empty()) {
                        matToUse = notifyOwnedMat;
                    } else {
                        // 仅在兜底时回读 RingBuffer；这条路径可能已经错过原帧，因此只作为 fail-safe。
                        FrameSlot slot = ctx.ringBuffer.get(frameId);
                        if (slot != null) {
                            try {
                                matToUse = slot.cloneMat();
                                shouldReleaseFallbackMat = true;
                            } catch (Exception e) {
                                log.debug("回退获取 RingBuffer 帧失败：frameId={}, {}", frameId, e.getMessage());
                            }
                        }
                    }

                    if (matToUse != null && !matToUse.isNull() && !matToUse.empty()) {
                        imageBytes = OpenCVDrawer.matToJpegBytes(matToUse);
                        if (finalMetaForNotify != null && finalMetaForNotify.getBoxes() != null && !finalMetaForNotify.getBoxes().isEmpty()) {
                            Mat annotatedMat = null;
                            try {
                                annotatedMat = matToUse.clone();
                                if (annotatedMat != null && !annotatedMat.isNull() && !annotatedMat.empty()) {
                                    drawBoxes(annotatedMat, finalMetaForNotify);
                                    traceabilityImage = OpenCVDrawer.matToJpegBytes(annotatedMat);
                                } else {
                                    traceabilityImage = imageBytes;
                                }
                            } finally {
                                try {
                                    if (annotatedMat != null && !annotatedMat.isNull()) {
                                        annotatedMat.release();
                                    }
                                } catch (Exception ignore) {
                                }
                            }
                        } else {
                            traceabilityImage = imageBytes;
                        }
                    }
                }

                String queueKey = "ai:video:notification:queue";
                try {
                    Environment env = SpringUtils.getBean(Environment.class);
                    queueKey = env.getProperty("algorithm.runtime.notify.redis.video-queue-key", queueKey);
                } catch (Exception ignore) {
                }

                AiVideoNotificationMessage msg = new AiVideoNotificationMessage(
                    camera.getCameraId(), task.getTaskId(), finalVoForNotify,
                    imageBytes, traceabilityImage, (int) frameId, null
                );

                String payload = JsonUtils.toJsonString(msg);
                RBlockingQueue<String> q = RedisUtils.getClient().getBlockingQueue(queueKey);
                q.offer(payload);

                // 入队成功才“确认”去重；失败则允许后续重试
                if (!finalSceneToKeepKeys.isEmpty()) {
                    try {
                        for (java.util.Map.Entry<Long, List<String>> entry : finalSceneToKeepKeys.entrySet()) {
                            Long sceneId = entry.getKey();
                            List<String> keys = entry.getValue();

                            Cache<String, Boolean> notifiedCache = getOrCreateNotifiedCache(ctx, sceneId);
                            Cache<String, Boolean> pendingCache = getOrCreatePendingCache(ctx, sceneId);

                            if (notifiedCache != null && pendingCache != null) {
                                for (String k : keys) {
                                    notifiedCache.put(k, Boolean.TRUE);
                                }
                                pendingCache.invalidateAll(keys);
                            }
                        }
                    } catch (Exception ignore) {
                    }
                }

                log.debug("告警消息入队成功: taskId={}, frameId={}, queueKey={}", task.getTaskId(), frameId, queueKey);
            } catch (Exception e) {
                try {
                    if (ctx.metrics != null) ctx.metrics.recordAiError();
                } catch (Exception ignore) {
                }
                // 入队失败时撤销pending
                if (!finalSceneToKeepKeys.isEmpty()) {
                    try {
                        for (java.util.Map.Entry<Long, List<String>> entry : finalSceneToKeepKeys.entrySet()) {
                            Cache<String, Boolean> pendingCache = getOrCreatePendingCache(ctx, entry.getKey());
                            if (pendingCache != null) {
                                pendingCache.invalidateAll(entry.getValue());
                            }
                        }
                    } catch (Exception ignore) {
                    }
                }
                log.error("告警消息入队失败: taskId={}, frameId={}", task.getTaskId(), frameId, e);
            } finally {
                if (shouldReleaseFallbackMat && matToUse != null && !matToUse.isNull()) {
                    try {
                        matToUse.release();
                    } catch (Exception ignore) {
                    }
                }
                if (notifyOwnedMat != null && !notifyOwnedMat.isNull()) {
                    try {
                        notifyOwnedMat.release();
                    } catch (Exception ignore) {
                    }
                }
            }
        });
        if (accepted && notifyAcceptedAt != null) {
            ctx.lastNotifyEpochMs.set(notifyAcceptedAt);
        } else if (!accepted && !finalSceneToKeepKeys.isEmpty()) {
            // 提交失败时撤销pending
            try {
                for (java.util.Map.Entry<Long, List<String>> entry : finalSceneToKeepKeys.entrySet()) {
                    Cache<String, Boolean> pendingCache = getOrCreatePendingCache(ctx, entry.getKey());
                    if (pendingCache != null) {
                        pendingCache.invalidateAll(entry.getValue());
                    }
                }
            } catch (Exception ignore) {
            }
        }
        return accepted;
    }


    /**
     * 掩码敏感信息
     */
    private Runnable namedRunnable(String newName, Runnable delegate) {
        return () -> {
            String old = Thread.currentThread().getName();
            boolean changed = (newName != null && !newName.isBlank());
            try {
                if (changed) {
                    Thread.currentThread().setName(newName);
                }
                delegate.run();
            } finally {
                if (changed) {
                    try {
                        Thread.currentThread().setName(old);
                    } catch (Exception ignore) {
                    }
                }
            }
        };
    }

    private String maskUrl(String url) {
        if (url == null || url.length() < 20) {
            return url;
        }
        return url.substring(0, 15) + "...";
    }

    /**
     * 创建占位进程
     */
    private Process createDummyProcess(VideoInferenceTask task) {
        return new Process() {
            @Override
            public OutputStream getOutputStream() {
                return OutputStream.nullOutputStream();
            }

            @Override
            public InputStream getInputStream() {
                return InputStream.nullInputStream();
            }

            @Override
            public InputStream getErrorStream() {
                return InputStream.nullInputStream();
            }

            @Override
            public int waitFor() {
                return 0;
            }

            @Override
            public int exitValue() {
                return 0;
            }

            @Override
            public void destroy() {
                task.setRunning(false);
            }
        };
    }

    /**
     * 获取性能指标
     */
    public String getMetricsReport() {
        // 兼容旧接口：返回所有任务的简要汇总
        if (ctxByTask.isEmpty()) {
            return "Metrics not initialized";
        }
        StringBuilder sb = new StringBuilder();
        for (TaskContext c : ctxByTask.values()) {
            if (c.metrics != null) {
                sb.append("taskId=").append(c.taskId).append("\n");
                sb.append(c.metrics.generateReport()).append("\n");
            }
        }
        return sb.toString();
    }

    public String getMetricsReport(VideoInferenceTask task) {
        TaskContext ctx = getCtxOrNull(task);
        return (ctx != null && ctx.metrics != null) ? ctx.metrics.generateReport() : "Metrics not initialized";
    }


    /**
     * 清理资源
     */
    public void cleanup(VideoInferenceTask task) {
        if (task == null) return;
        final String taskId = String.valueOf(task.getTaskId());
        log.info("清理资源: taskId={}", taskId);

        shutdownInferExecutorIfPerTask(task.getTaskId());

        TaskContext ctx = ctxByTask.remove(taskId);
        if (ctx != null) {
            try {
                if (ctx.ringBuffer != null) ctx.ringBuffer.clear();
            } catch (Exception ignore) {
            }
            try {
                if (ctx.metaCache != null) ctx.metaCache.invalidateAll();
            } catch (Exception ignore) {
            }
            try {
                if (ctx.aiQueue != null) ctx.aiQueue.clear();
            } catch (Exception ignore) {
            }
            try {
                if (ctx.pushWorkMat != null) ctx.pushWorkMat.release();
            } catch (Exception ignore) {
            }
            try {
                if (ctx.pushOutMat != null) ctx.pushOutMat.release();
            } catch (Exception ignore) {
            }
            try {
                ctx.activeDecodeSessionGen.set(0L);
            } catch (Exception ignore) {
            }
            try {
                ctx.decodeTakeoverInProgress.set(false);
            } catch (Exception ignore) {
            }
            try {
                ctx.decodeStreamUrl = null;
            } catch (Exception ignore) {
            }
            if (ctx.metrics != null) {
                log.info(ctx.metrics.generateReport());
            }
        }
    }

    /**
     * 获取‘距离最近一次有效帧’的时长（ms）。
     * 返回 -1 表示任务上下文不存在或尚未初始化。
     */
    public long getNoValidFrameDurationMs(long taskId) {
        TaskContext ctx = ctxByTask.get(String.valueOf(taskId));
        if (ctx == null) return -1;
        long last = ctx.lastValidFrameEpochMs.get();
        if (last <= 0) return -1;
        return Math.max(0, System.currentTimeMillis() - last);
    }

    /**
     * 获取‘距离最近一次收到任意新帧/成功建连’的时长（ms）。
     * 用于判定“连续无新帧超过阈值”。
     */
    public long getNoAnyFrameDurationMs(long taskId) {
        TaskContext ctx = ctxByTask.get(String.valueOf(taskId));
        if (ctx == null) return -1;
        long last = getDecodeHeartbeatEpochMs(ctx);
        if (last <= 0) return -1;
        return Math.max(0, System.currentTimeMillis() - last);
    }

    /**
     * 当前任务是否处于‘源流会话失活 / 重连中’状态。
     */
    public boolean isSourceLost(long taskId) {
        TaskContext ctx = ctxByTask.get(String.valueOf(taskId));
        return ctx != null && ctx.sourceLost.get();
    }

    /**
     * 当前任务是否已判定为‘死源’（连续重连失败达到阈值）。
     */
    public boolean isSourceDead(long taskId) {
        TaskContext ctx = ctxByTask.get(String.valueOf(taskId));
        return ctx != null && ctx.sourceDead.get();
    }

    /**
     * 标记该任务已触发‘空闲停止’，用于去重。
     *
     * @return true 表示首次触发；false 表示之前已触发过。
     */
    public boolean markIdleStopTriggered(long taskId) {
        return markAutoStopTriggered(taskId);
    }

    /**
     * 标记该任务已触发‘自动停止’（包括：无有效帧/源流失效），用于去重。
     */
    public boolean markAutoStopTriggered(long taskId) {
        TaskContext ctx = ctxByTask.get(String.valueOf(taskId));
        if (ctx == null) return false;
        return ctx.idleStopTriggered.compareAndSet(false, true);
    }

    /**
     * 获取连续打开源流失败次数（用于‘URL失效’快速停止）。
     * 返回 -1 表示任务上下文不存在。
     */
    public int getConsecutiveOpenFailureCount(long taskId) {
        TaskContext ctx = ctxByTask.get(String.valueOf(taskId));
        if (ctx == null) return -1;
        return ctx.consecutiveOpenFailures.get();
    }

    /**
     * 最近一次成功建立连接（grabber.start成功）的时间戳（ms）。
     * 返回 -1 表示任务上下文不存在。
     */
    public long getLastConnectOkEpochMs(long taskId) {
        TaskContext ctx = ctxByTask.get(String.valueOf(taskId));
        if (ctx == null) return -1;
        return ctx.lastConnectOkEpochMs.get();
    }

    /**
     * 真实状态快照：用于替代外部仍在打印队列/计数导致“全0”的现象。
     */
    public String getTaskRuntimeSnapshot(long taskId) {
        TaskContext ctx = ctxByTask.get(String.valueOf(taskId));
        if (ctx == null) {
            return "taskId=" + taskId + ", ctx=null";
        }
        long latest = (ctx.ringBuffer != null) ? ctx.ringBuffer.getLatestFrameId() : -1;
        int aiQ = (ctx.aiQueue != null) ? ctx.aiQueue.size() : -1;
        String report = (ctx.metrics != null) ? ctx.metrics.generateReport() : "metrics=null";
        return String.format("[SNAPSHOT] taskId=%d, ringLatest=%d, aiQueue=%d\n%s", taskId, latest, aiQ, report);
    }

    // ======================== 场景级去重配置管理 ========================

    /**
     * 加载全局默认去重配置（从yml）
     */
    private void loadGlobalDefaultDedupConfig() {
        try {
            Environment env = SpringUtils.getBean(Environment.class);
            this.globalDefaultDedupConfig = new DedupSceneConfig();
            this.globalDefaultDedupConfig.setEnabled(Boolean.parseBoolean(
                env.getProperty("algorithm.runtime.notify.dedup.track.enabled", "true")
            ));
            this.globalDefaultDedupConfig.setExpireMs(Long.parseLong(
                env.getProperty("algorithm.runtime.notify.dedup.track.expire-ms", "1800000")
            ));
            this.globalDefaultDedupConfig.setPendingExpireMs(Long.parseLong(
                env.getProperty("algorithm.runtime.notify.dedup.track.pending-expire-ms", "5000")
            ));
            this.globalDefaultDedupConfig.setMaxEntries(Integer.parseInt(
                env.getProperty("algorithm.runtime.notify.dedup.track.max-entries", "5000")
            ));
            this.globalDefaultDedupConfig.setTrackerType(env.getProperty(
                "algorithm.runtime.notify.dedup.track.tracker.type", "bytetrack"
            ));
            this.globalDefaultDedupConfig.setTrackerIouThreshold(Double.parseDouble(
                env.getProperty("algorithm.runtime.notify.dedup.track.tracker.iou-threshold", "0.30")
            ));
            this.globalDefaultDedupConfig.setTrackerMaxLostFrames(Integer.parseInt(
                env.getProperty("algorithm.runtime.notify.dedup.track.tracker.max-lost-frames", "60")
            ));
            this.globalDefaultDedupConfig.setTrackerHighConf(Double.parseDouble(
                env.getProperty("algorithm.runtime.notify.dedup.track.tracker.high-conf", "0.50")
            ));
            this.globalDefaultDedupConfig.setTrackerLowConf(Double.parseDouble(
                env.getProperty("algorithm.runtime.notify.dedup.track.tracker.low-conf", "0.10")
            ));
            this.globalDefaultDedupConfig.validateAndClamp();
            log.info("全局默认去重配置加载完成: enabled={}, expireMs={}ms",
                this.globalDefaultDedupConfig.isEnabled(), this.globalDefaultDedupConfig.getExpireMs());
        } catch (Exception e) {
            log.warn("加载全局默认去重配置失败，使用硬编码默认值", e);
            this.globalDefaultDedupConfig = new DedupSceneConfig();
            this.globalDefaultDedupConfig.validateAndClamp();
        }
    }

    /**
     * 从数据库加载场景级去重配置到缓存
     */
    private void loadSceneDedupConfigsFromDb() {
        try {
            if (sceneDedupConfigService != null) {
                sceneDedupConfigService.refreshCache();
                log.info("从数据库加载场景去重配置完成");
            } else {
                log.warn("SceneDedupConfigService未注入，将仅使用全局默认配置");
            }
        } catch (Exception e) {
            log.error("从数据库加载场景去重配置失败，将使用全局默认配置", e);
        }
    }

    /**
     * 获取指定场景的去重配置（带fallback）
     * 优先级：场景配置存在（无论enabled=true/false） > 全局默认配置
     *
     * @param sceneId 场景ID
     * @return 去重配置（不会为null）
     */
    private DedupSceneConfig getSceneDedupConfig(Long sceneId) {
        if (sceneId == null) {
            return globalDefaultDedupConfig;
        }

        // 优先从数据库缓存获取场景配置
        if (sceneDedupConfigService != null) {
            DedupSceneConfig sceneConfig = sceneDedupConfigService.getRuntimeConfig(sceneId);
            if (sceneConfig != null) {
                // 场景配置存在（无论enabled是true还是false），都优先使用
                return sceneConfig;
            }
        }

        // fallback到全局默认配置
        return globalDefaultDedupConfig;
    }

    /**
     * 获取或创建指定场景的notified缓存
     */
    private Cache<String, Boolean> getOrCreateNotifiedCache(TaskContext ctx, Long sceneId) {
        if (ctx == null) {
            return null;
        }
        // 允许sceneId为null或-1（使用全局默认配置）
        Long cacheKey = (sceneId != null && sceneId > 0) ? sceneId : -1L;

        return ctx.notifiedTrackKeyCacheByScene.computeIfAbsent(cacheKey, sid -> {
            DedupSceneConfig config = getSceneDedupConfig(sid > 0 ? sid : null);
            Caffeine<Object, Object> builder = Caffeine.newBuilder()
                .expireAfterWrite(config.getExpireMs(), TimeUnit.MILLISECONDS)
                .maximumSize(config.getMaxEntries());

            @SuppressWarnings({"unchecked", "rawtypes"})
            Cache<String, Boolean> cache = (Cache) builder.build();

            log.debug("创建场景notified缓存: taskId={}, sceneId={}, expireMs={}ms, maxEntries={}",
                ctx.taskId, sid, config.getExpireMs(), config.getMaxEntries());
            return cache;
        });
    }

    /**
     * 获取或创建指定场景的pending缓存
     */
    private Cache<String, Boolean> getOrCreatePendingCache(TaskContext ctx, Long sceneId) {
        if (ctx == null) {
            return null;
        }
        // 允许sceneId为null或-1（使用全局默认配置）
        Long cacheKey = (sceneId != null && sceneId > 0) ? sceneId : -1L;

        return ctx.pendingTrackKeyCacheByScene.computeIfAbsent(cacheKey, sid -> {
            DedupSceneConfig config = getSceneDedupConfig(sid > 0 ? sid : null);
            Caffeine<Object, Object> builder = Caffeine.newBuilder()
                .expireAfterWrite(config.getPendingExpireMs(), TimeUnit.MILLISECONDS)
                .maximumSize(config.getMaxEntries());

            @SuppressWarnings({"unchecked", "rawtypes"})
            Cache<String, Boolean> cache = (Cache) builder.build();

            log.debug("创建场景pending缓存: taskId={}, sceneId={}, pendingExpireMs={}ms, maxEntries={}",
                ctx.taskId, sid, config.getPendingExpireMs(), config.getMaxEntries());
            return cache;
        });
    }
}
