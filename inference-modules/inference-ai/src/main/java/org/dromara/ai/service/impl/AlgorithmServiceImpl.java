package org.dromara.ai.service.impl;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.opencv_core.Mat;
import org.dromara.ai.constant.InferenceConstant;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.MinioStorage;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.event.AiImageNotificationEvent;
import org.dromara.ai.onnx.OnnxInferenceEngine;
import org.dromara.ai.opencv.OpenCVDrawer;
import org.dromara.ai.plugin.PluginManager;
import org.dromara.ai.runtime.FrameAggregator;
import org.dromara.ai.runtime.FrameBytes;
import org.dromara.ai.runtime.FrameResult;
import org.dromara.ai.runtime.GpuVideoTask;
import org.dromara.ai.runtime.VideoPipelineOrchestratorV2;
import org.dromara.ai.runtime.VideoPipelineOrchestratorV3;
import org.dromara.ai.runtime.VideoPipelineOrchestratorV4;
import org.dromara.ai.service.IAlgorithmService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IChannelService;
import org.dromara.ai.service.ILabelService;
import org.dromara.ai.service.IMinioService;
import org.dromara.ai.service.IModelVersionService;
import org.dromara.ai.service.ISceneService;
import org.dromara.ai.service.IServerService;
import org.dromara.ai.util.MinioUrlParserUtils;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.m7s.service.M7sStreamService;
import org.dromara.common.redis.utils.RedisUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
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
    private final MergeDrawResultService mergeDrawResultService;
    private final IChannelService channelService;
    private final PluginManager pluginManager;

    // 组件
    private FrameAggregator frameAggregator;
    private Object pipelineOrchestrator; // 支持V2/V3/V4多版本

    // 配置
    @Value("${ffmpeg.take-every-n:3}")
    private int baseTakeEveryN;

    @Value("${algorithm.live-enable:false}")
    private Boolean liveEnable;

    @Value("${algorithm.redis-processed-ttl:180}")
    private int redisProcessedTtl;

    @Value("${ffmpeg.fps:15}")
    private int ffmpegFps;

    @Value("${algorithm.batch-analysts:5}")
    private int batchAnalysts; // 并发分析线程数

    @Value("${algorithm.analysis-batch-size:10}")
    private int analysisBatchSize; // 批量分析帧图片大小

    @Value("${algorithm.pipeline.version:v5}")
    private String pipelineVersion; // 流水线版本：v2/v3/v4

    @Value("${algorithm.target-fps:15}")
    private int targetFps;

    // 任务管理
    private final Map<Long, GpuVideoTask> gpuTasks = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        // 初始化组件
        this.frameAggregator = new FrameAggregator(
            sceneService, pluginManager, mergeDrawResultService,
            modelVersionService, labelService, serverService, onnxInferenceEngine);

        // 根据配置选择流水线版本
        if ("v5".equalsIgnoreCase(pipelineVersion)) {
            this.pipelineOrchestrator = new org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5(
                cameraService, frameAggregator);
            log.info(" AlgorithmService初始化完成: 使用VideoPipelineOrchestratorV5 (统一时间线+延迟对齐架构), targetFps={}", targetFps);
        } else if ("v4".equalsIgnoreCase(pipelineVersion)) {
            this.pipelineOrchestrator = new org.dromara.ai.runtime.VideoPipelineOrchestratorV4(
                cameraService, frameAggregator, targetFps);
            log.info(" AlgorithmService初始化完成: 使用VideoPipelineOrchestratorV4 (元数据叠加架构), targetFps={}", targetFps);
        } else if ("v3".equalsIgnoreCase(pipelineVersion)) {
            this.pipelineOrchestrator = new org.dromara.ai.runtime.VideoPipelineOrchestratorV3(
                cameraService, frameAggregator, targetFps);
            log.info(" AlgorithmService初始化完成: 使用VideoPipelineOrchestratorV3 (智能抽帧+降采样), targetFps={}", targetFps);
        } else {
            this.pipelineOrchestrator = new org.dromara.ai.runtime.VideoPipelineOrchestratorV2(
                cameraService, frameAggregator, redisProcessedTtl, baseTakeEveryN, ffmpegFps, analysisBatchSize, mergeDrawResultService);
            log.info("⚠️ AlgorithmService初始化完成: 使用VideoPipelineOrchestratorV2 (旧版本), baseTakeEveryN={}, ffmpegFps={}",
                baseTakeEveryN, ffmpegFps);
        }
    }

    @Override
    public void processVideo(Long taskId, String cameraId, String videoStreamUrl) {
        log.info("开始视频处理: {}, 相机ID: {}", videoStreamUrl, cameraId);

        try {
            // 检查是否有旧任务，停止
            if (gpuTasks.containsKey(taskId)) {
                log.warn("旧任务存在，先停止: {}", taskId);
                GpuVideoTask old = gpuTasks.remove(taskId);
                if (old != null) old.stop();
            }

            // 创建新任务
            boolean isBoundToChannel = channelService.isCameraBoundToChannel(cameraId) && liveEnable;
            GpuVideoTask task = createGpuVideoTask(taskId, cameraId, isBoundToChannel);

            // 启动三阶段流水线
            startVideoPipeline(task, videoStreamUrl);

            // 启动任务监控
            startTaskMonitor(task);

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
        GpuVideoTask task = gpuTasks.remove(taskId);
        if (task != null) {
            try {
                // 先停止流水线编排器中的相关组件
                stopPipelineComponents(taskId);

                // 停止GPU任务
                task.stop();

                // 确保所有相关线程都已停止
                ensureThreadsStopped(task);

                // 强制清理残留线程
                forceCleanupThreads(taskId);

                log.info("视频处理任务已完全停止: taskId={}, 活跃线程数={}", taskId, task.getActiveThreadCount());
            } catch (Exception e) {
                log.error("停止任务时发生异常: taskId={}", taskId, e);
            }
        } else {
            log.warn("未找到要停止的任务: taskId={}", taskId);
        }
    }

    /**
     * 停止流水线中的相关组件
     */
    private void stopPipelineComponents(Long taskId) {
        try {
            // 停止帧聚合器中与该任务相关的处理
            if (frameAggregator != null) {
                frameAggregator.cancelTask(taskId);
            }

            // 停止流水线编排器中与该任务相关的处理
            if (pipelineOrchestrator != null) {
                // 根据实际类型调用cancelTask方法或cleanup方法
                if (pipelineOrchestrator instanceof org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5) {
                    // V5使用cleanup方法
                    org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5 v5 = (org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5) pipelineOrchestrator;
                    GpuVideoTask task = gpuTasks.get(taskId);
                    if (task != null) {
                        v5.cleanup(task);
                    }
                } else if (pipelineOrchestrator instanceof VideoPipelineOrchestratorV4) {
                    ((VideoPipelineOrchestratorV4) pipelineOrchestrator).cancelTask(taskId);
                } else if (pipelineOrchestrator instanceof VideoPipelineOrchestratorV3) {
                    ((VideoPipelineOrchestratorV3) pipelineOrchestrator).cancelTask(taskId);
                } else if (pipelineOrchestrator instanceof VideoPipelineOrchestratorV2) {
                    ((VideoPipelineOrchestratorV2) pipelineOrchestrator).cancelTask(taskId);
                }
            }

            // 清理Redis中的相关缓存
            cleanupTaskRedisKeys(taskId);

        } catch (Exception e) {
            log.warn("停止流水线组件时发生异常: taskId={}", taskId, e);
        }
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
                log.info("清理Redis缓存: taskId={}, 清理数量={}", taskId, keys.size());
            }
        } catch (Exception e) {
            log.warn("清理Redis缓存失败: taskId={}", taskId, e);
        }
    }

    /**
     * 确保所有线程都已停止
     */
    private void ensureThreadsStopped(GpuVideoTask task) {
        int maxWaitAttempts = 10; // 最多等待10次
        int waitTime = 500; // 每次等待500ms

        for (int i = 0; i < maxWaitAttempts; i++) {
            if (task.isFullyStopped() && task.getActiveThreadCount() == 0) {
                log.info("所有线程已完全停止: taskId={}, 等待次数={}", task.getTaskId(), i);
                return;
            }

            log.info("等待线程停止: taskId={}, 尝试={}/{}, 活跃线程={}",
                task.getTaskId(), i + 1, maxWaitAttempts, task.getActiveThreadCount());

            try {
                Thread.sleep(waitTime);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        // 如果还有活跃线程，强制关闭
        if (task.getActiveThreadCount() > 0) {
            log.warn("强制关闭残留线程: taskId={}, 活跃线程={}",
                task.getTaskId(), task.getActiveThreadCount());
            forceStopThreadPools(task);
        }
    }

    /**
     * 强制停止线程池
     */
    private void forceStopThreadPools(GpuVideoTask task) {
        try {
            if (task.getTaskExecutor() != null && !task.getTaskExecutor().isTerminated()) {
                task.getTaskExecutor().shutdownNow();
            }
            if (task.getFrameAnalysisExecutor() != null && !task.getFrameAnalysisExecutor().isTerminated()) {
                task.getFrameAnalysisExecutor().shutdownNow();
            }
            if (task.getBatchAnalysisExecutor() != null && !task.getBatchAnalysisExecutor().isTerminated()) {
                task.getBatchAnalysisExecutor().shutdownNow();
            }
            if (task.getScheduledTaskExecutor() != null && !task.getScheduledTaskExecutor().isTerminated()) {
                task.getScheduledTaskExecutor().shutdownNow();
            }
        } catch (Exception e) {
            log.error("强制停止线程池失败: taskId={}", task.getTaskId(), e);
        }
    }

    /**
     * 强制清理残留线程
     */
    private void forceCleanupThreads(Long taskId) {
        try {
            // 查找并中断与该任务相关的所有线程
            ThreadGroup rootGroup = Thread.currentThread().getThreadGroup();
            ThreadGroup parentGroup;
            while ((parentGroup = rootGroup.getParent()) != null) {
                rootGroup = parentGroup;
            }

            Thread[] threads = new Thread[rootGroup.activeCount()];
            while (rootGroup.enumerate(threads, true) == threads.length) {
                threads = new Thread[threads.length * 2];
            }

            int interruptedCount = 0;
            for (Thread thread : threads) {
                if (thread != null && thread.getName() != null &&
                    thread.getName().contains(String.valueOf(taskId))) {
                    try {
                        if (thread.isAlive() && !thread.isInterrupted()) {
                            thread.interrupt();
                            interruptedCount++;
                            log.info("中断残留线程: {}, 状态={}",
                                thread.getName(), thread.getState());
                        }
                    } catch (Exception e) {
                        log.warn("中断线程失败: {}", thread.getName(), e);
                    }
                }
            }

            if (interruptedCount > 0) {
                log.info("已中断 {} 个残留线程: taskId={}", interruptedCount, taskId);
            }
        } catch (Exception e) {
            log.error("强制清理线程失败: taskId={}", taskId, e);
        }
    }

    @Override
    public void changePushByTask(Long vTaskId, boolean push) {
        GpuVideoTask task = gpuTasks.get(vTaskId);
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
    public void processImage(CameraVo camera, ImageProcessingTask task, byte[] jpegBytes) {
        try {
            log.info("开始处理图片: taskId={}, cameraId={}", task.getTaskId(), task.getCameraId());

            // 创建帧数据
            FrameBytes frame = new FrameBytes(1, jpegBytes);

            // 使用帧聚合器处理单帧
            FrameResult frameResult = frameAggregator.processFrame(
                camera, task.getTaskId(), frame).get(30, TimeUnit.SECONDS);

            if (frameResult == null || frameResult.getAnalysisResult() == null) {
                log.warn("图片处理结果为空: taskId={}", task.getTaskId());
                return;
            }

            AnalysisResultVo analysisResult = frameResult.getAnalysisResult();
            if (!analysisResult.getBoxes().isEmpty()) {
                analysisResult.setCameraId(task.getCameraId());

                // 读取原始图像
                BufferedImage originalImage;
                try (ByteArrayInputStream bais = new ByteArrayInputStream(jpegBytes)) {
                    originalImage = ImageIO.read(bais);
                    if (originalImage == null) originalImage = createBlankImage(640, 480);
                } catch (Exception ex) {
                    log.error("读取图片失败", ex);
                    originalImage = createBlankImage(640, 480);
                }

                // 绘制边界框
                BufferedImage processedImage = mergeDrawResultService.drawBounding(originalImage, analysisResult,
                    Boolean.TRUE.equals(camera.getIsPoly()), Boolean.TRUE.equals(camera.getIsMask()));

                // 上传到MinIO
                String processedFileName = analysisResult.getTraceId() + "_" + analysisResult.getFrameId() + "_traceability.jpg";
                String traceabilityImageUrl = uploadImageToMinio(InferenceConstant.TRACEABILITY_MINIO_KEY,
                    processedImage, camera.getCameraId(), "images", processedFileName);

                // 发布事件（
                SpringUtils.context().publishEvent(new AiImageNotificationEvent(
                    camera.getCameraId(),
                    task.getTaskId(),
                    analysisResult,
                    jpegBytes,
                    task.getLocalImageUrl(),
                    task.getComparisonLocalImageUrl(),
                    traceabilityImageUrl));

                log.info("图片处理完成: taskId={}, boxes={}, traceabilityUrl={}",
                    task.getTaskId(), analysisResult.getBoxes().size(), traceabilityImageUrl);
            }
        } catch (Exception e) {
            log.error("图片处理失败: taskId={}", task.getTaskId(), e);
            throw new RuntimeException("图片处理失败: " + e.getMessage(), e);
        }
    }

    @Override
    public AnalysisResultVo doProcessImageForPlugin(CameraVo camera, Long taskId, String frameIndex, byte[] jpegBytes, Long sceneId) {
        log.info("处理插件图片: taskId={}, sceneId={}", taskId, sceneId);

        Set<Long> modelVersionIds = sceneService.getModelVersionIdsBySceneIds(Collections.singletonList(sceneId));
        if (modelVersionIds == null || modelVersionIds.isEmpty()) {
            log.warn("场景未找到可用模型: sceneId={}", sceneId);
            return new AnalysisResultVo();
        }

        // 创建帧数据
        FrameBytes frame = new FrameBytes(Integer.parseInt(frameIndex), jpegBytes);

        // 处理服务场景
        SceneVo scene = sceneService.queryById(sceneId);
        if (scene == null) {
            log.error("场景不存在: sceneId={}", sceneId);
            return new AnalysisResultVo();
        }

        // 将 byte[] 转换为 Mat
        Mat mat = OpenCVDrawer.jpegBytesToMat(jpegBytes);
        return frameAggregator.processServiceScene(camera, taskId, frame, scene, mat);
    }

    @Override
    public void processComparisonImage(CameraVo camera, ImageProcessingTask task, byte[] originalImageBytes, byte[] comparisonImageBytes) {
        try {
            log.info("开始处理对比图像: taskId={}, 相机ID: {}", task.getTaskId(), task.getCameraId());

            Map<String, Object> resultMap = doComparisonProcess(camera, task.getTaskId().toString(), originalImageBytes, comparisonImageBytes);

            if (resultMap == null) {
                log.warn("对比图像处理结果为空: taskId={}", task.getTaskId());
                return;
            }

            AnalysisResultVo resp = (AnalysisResultVo) resultMap.get("newResult");

            if (resp != null && !resp.getPolys().isEmpty()) {
                resp.setCameraId(task.getCameraId());

                BufferedImage comparisonImage;
                try (ByteArrayInputStream bais = new ByteArrayInputStream(comparisonImageBytes)) {
                    comparisonImage = ImageIO.read(bais);
                    if (comparisonImage == null) comparisonImage = createBlankImage(640, 480);
                } catch (Exception ex) {
                    log.error("读取对比图片失败", ex);
                    comparisonImage = createBlankImage(640, 480);
                }

                BufferedImage processedImage = mergeDrawResultService.drawBounding(comparisonImage, resp,
                    true, Boolean.TRUE.equals(camera.getIsMask()));
                String processedFileName = resp.getTraceId() + "_" + resp.getFrameId() + "_traceability.jpg";
                String traceabilityImageUrl = uploadImageToMinio(InferenceConstant.TRACEABILITY_MINIO_KEY,
                    processedImage, camera.getCameraId(), "images", processedFileName);

//                SpringUtils.context().publishEvent(new AiImageNotificationEvent(
//                    camera.getCameraId(),
//                    task.getTaskId(),
//                    (Ai.AnalysisResult) resultMap.get("originalResp"),
//                    resp,
//                    comparisonImageBytes,
//                    task.getLocalImageUrl(),
//                    task.getComparisonLocalImageUrl(),
//                    traceabilityImageUrl,
//                    false));

                log.info("对比图像处理完成: taskId={}, polys={}", task.getTaskId(), resp.getPolys().size());
            }

        } catch (Exception e) {
            log.error("处理对比图像时发生未知错误: {}", e.getMessage(), e);
            throw new RuntimeException("处理对比图像时发生未知错误: " + e.getMessage(), e);
        }
    }

    // --------------- 私有方法 ---------------

    /**
     * 创建GPU视频任务
     */
    private GpuVideoTask createGpuVideoTask(Long taskId, String cameraId, boolean isBoundToChannel) {
        GpuVideoTask task = new GpuVideoTask(taskId, cameraId, isBoundToChannel, batchAnalysts);

        // 初始化队列（V4使用原始分辨率，减小队列容量）
        task.setAiQueue(new LinkedBlockingQueue<>(30));
        task.setBatchAnalysisQueue(new LinkedBlockingQueue<>(analysisBatchSize * 2));

        if (isBoundToChannel) {
            task.setPushDelayQueue(new LinkedBlockingQueue<>(500));
            task.setPushStreamQueue(new LinkedBlockingQueue<>(1200));
            task.setPushWriterQueue(new LinkedBlockingQueue<>(1200));
        } else {
            task.setPushDelayQueue(new LinkedBlockingQueue<>(50));
        }

        // 设置动态抽帧间隔
        task.getDynamicTakeEveryN().set(baseTakeEveryN);

        gpuTasks.put(taskId, task);
        return task;
    }

    /**
     * 启动视频处理管道
     */
    private void startVideoPipeline(GpuVideoTask task, String videoStreamUrl) {
        log.info("启动视频管道: taskId={}, cameraId={}, boundToChannel={}",
            task.getTaskId(), task.getCameraId(), task.isBoundToChannel());

        // 根据编排器类型调用相应方法
        if (pipelineOrchestrator instanceof org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5) {
            org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5 v5 = (org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5) pipelineOrchestrator;
            v5.startFrameDecoder(task, videoStreamUrl);
            v5.startFrameAnalyzer(task);
            if (task.isBoundToChannel()) {
                String pushUrl = getValidPushUrl(task.getCameraId());
                if (pushUrl != null) {
                    task.getScheduledTaskExecutor().schedule(() -> {
                        log.info("延迟5秒后启动推流: taskId={}", task.getTaskId());
                        v5.startStreamPusher(task, pushUrl);
                    }, 5, TimeUnit.SECONDS);
                }
            }
        } else if (pipelineOrchestrator instanceof VideoPipelineOrchestratorV4) {
            VideoPipelineOrchestratorV4 v4 = (VideoPipelineOrchestratorV4) pipelineOrchestrator;
            v4.startFrameDecoder(task, videoStreamUrl);
            v4.startFrameAnalyzer(task);
            if (task.isBoundToChannel()) {
                String pushUrl = getValidPushUrl(task.getCameraId());
                if (pushUrl != null) {
                    task.getScheduledTaskExecutor().schedule(() -> {
                        log.info("延迟5秒后启动推流: taskId={}", task.getTaskId());
                        v4.startStreamPusher(task, pushUrl);
                    }, 5, TimeUnit.SECONDS);
                }
            }
        } else if (pipelineOrchestrator instanceof VideoPipelineOrchestratorV3) {
            VideoPipelineOrchestratorV3 v3 = (VideoPipelineOrchestratorV3) pipelineOrchestrator;
            v3.startFrameDecoder(task, videoStreamUrl);
            v3.startFrameAnalyzer(task);
            if (task.isBoundToChannel()) {
                String pushUrl = getValidPushUrl(task.getCameraId());
                if (pushUrl != null) {
                    task.getScheduledTaskExecutor().schedule(() -> {
                        log.info("延迟5秒后启动推流: taskId={}", task.getTaskId());
                        v3.startStreamPusher(task, pushUrl);
                    }, 5, TimeUnit.SECONDS);
                }
            }
        } else if (pipelineOrchestrator instanceof VideoPipelineOrchestratorV2) {
            VideoPipelineOrchestratorV2 v2 = (VideoPipelineOrchestratorV2) pipelineOrchestrator;
            v2.startFrameDecoder(task, videoStreamUrl);
            v2.startFrameAnalyzer(task);
            if (task.isBoundToChannel()) {
                String pushUrl = getValidPushUrl(task.getCameraId());
                if (pushUrl != null) {
                    task.getScheduledTaskExecutor().schedule(() -> {
                        log.info("延迟5秒后启动推流: taskId={}", task.getTaskId());
                        v2.startStreamPusher(task, pushUrl);
                    }, 5, TimeUnit.SECONDS);
                }
            }
        }
    }

    /**
     * 启动任务监控
     */
    private void startTaskMonitor(GpuVideoTask task) {
        task.getTaskExecutor().submit(() -> {
            monitorGpuTask(task);
        });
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

    private void startPushByTask(Long vTaskId) {
        GpuVideoTask task = gpuTasks.get(vTaskId);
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
            // 启动推流管道 - 根据类型调用
            if (pipelineOrchestrator instanceof org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5) {
                ((org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5) pipelineOrchestrator).startStreamPusher(task, pushUrl);
            } else if (pipelineOrchestrator instanceof VideoPipelineOrchestratorV4) {
                ((VideoPipelineOrchestratorV4) pipelineOrchestrator).startStreamPusher(task, pushUrl);
            } else if (pipelineOrchestrator instanceof VideoPipelineOrchestratorV3) {
                ((VideoPipelineOrchestratorV3) pipelineOrchestrator).startStreamPusher(task, pushUrl);
            } else if (pipelineOrchestrator instanceof VideoPipelineOrchestratorV2) {
                ((VideoPipelineOrchestratorV2) pipelineOrchestrator).startStreamPusher(task, pushUrl);
            }
            log.info("推流启动成功: taskId={}, pushUrl={}", vTaskId, maskSensitiveInfo(pushUrl));
        } else {
            log.error("推流地址无效，无法启动推流: taskId={}", vTaskId);
        }
    }

    private void stopPushByTask(Long vTaskId) {
        GpuVideoTask task = gpuTasks.get(vTaskId);
        if (task == null) {
            log.warn("stopPushByTask 未找到: {}", vTaskId);
            return;
        }
        if (task.isBoundToChannel()) {
            task.safeStopPushStream();
            log.info("推流已停止: taskId={}", vTaskId);
        }
    }

    private void monitorGpuTask(GpuVideoTask task) {
        log.info("启动任务监控: taskId={}, boundToChannel={}", task.getTaskId(), task.isBoundToChannel());

        long startTime = System.currentTimeMillis();
        int errorCount = 0;
        final int MAX_ERRORS = 10; // 最多允许10次错误
        long lastDecodeCheckTime = 0;
        long decodeCheckInterval = 15000; // 抽帧进程检查间隔15秒
        int consecutiveDecodeFails = 0; // 连续失败次数
        final int MAX_CONSECUTIVE_FAILS = 2; // 连续失败2次才重启

        while (task.isRunning() && !Thread.currentThread().isInterrupted()) {
            try {
                // 检查队列是否正常
                if (!task.checkQueuesInitialized()) {
                    log.error("队列未正常初始化: taskId={}", task.getTaskId());
                    errorCount++;
                    if (errorCount > MAX_ERRORS) {
                        log.error("错误次数过多，停止任务: taskId={}", task.getTaskId());
                        task.stop();
                        break;
                    }
                    // 尝试重新初始化队列
                    reinitializeQueues(task);
                }

                long currentTime = System.currentTimeMillis();

                // 定期状态报告
                if (currentTime - startTime > 10000) {
                    int aiQueueSize = task.getAiQueue() != null ? task.getAiQueue().size() : 0;
                    int pushQueueSize = task.getPushStreamQueueSize();
                    int writerQueueSize = task.getPushWriterQueueSize();

                    int queuedFrame = task.getLastQueuedFrameNumber().get();
                    int analyzedFrame = task.getLastAnalyzedFrameNumber().get();
                    int pushedFrame = task.getLastPushedFrameNumber().get();

                    log.info("任务状态: taskId={}, AI队列={}, 推流队列={}, 写入队列={}, 抽帧={}, 分析={}, 推流={}, AI延迟={}帧, 推流延迟={}帧",
                        task.getTaskId(), aiQueueSize, pushQueueSize, writerQueueSize,
                        queuedFrame, analyzedFrame, pushedFrame,
                        queuedFrame - analyzedFrame, queuedFrame - pushedFrame);

                    startTime = currentTime;
                    errorCount = 0; // 重置错误计数
                }

                // 抽帧进程监控 - 间隔检查，避免频繁重启
                if (currentTime - lastDecodeCheckTime > decodeCheckInterval) {
                    lastDecodeCheckTime = currentTime;

                    // V5使用dummy process，不需要检查isAlive()
                    boolean isV5 = pipelineOrchestrator instanceof org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5;
                    boolean grabAlive = isV5 ? true : (task.getGrabProcess() != null && task.getGrabProcess().isAlive());
                    int lastQueuedFrame = task.getLastQueuedFrameNumber().get();

                    // 检查Ring或AI队列是否有数据流动
                    if (!isV5 && !grabAlive && lastQueuedFrame == 0) {
                        consecutiveDecodeFails++;
                        log.warn("抽帧进程检测失败: taskId={}, 连续失败次数={}/{}",
                            task.getTaskId(), consecutiveDecodeFails, MAX_CONSECUTIVE_FAILS);

                        // 连续失败多次才真正重启
                        if (consecutiveDecodeFails >= MAX_CONSECUTIVE_FAILS && task.isRunning()) {
                            log.warn("抽帧进程停止，准备重启: taskId={}", task.getTaskId());
                            String source = cameraService.getCameraById(task.getCameraId()).getStreamUrl();
                            // 根据类型调用startFrameDecoder
            task.getTaskExecutor().submit(() -> {
                                if (pipelineOrchestrator instanceof org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5) {
                                    ((org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5) pipelineOrchestrator).startFrameDecoder(task, source);
                                } else if (pipelineOrchestrator instanceof VideoPipelineOrchestratorV4) {
                                    ((VideoPipelineOrchestratorV4) pipelineOrchestrator).startFrameDecoder(task, source);
                                } else if (pipelineOrchestrator instanceof VideoPipelineOrchestratorV3) {
                                    ((VideoPipelineOrchestratorV3) pipelineOrchestrator).startFrameDecoder(task, source);
                                } else if (pipelineOrchestrator instanceof VideoPipelineOrchestratorV2) {
                                    ((VideoPipelineOrchestratorV2) pipelineOrchestrator).startFrameDecoder(task, source);
                                }
                            });
                            consecutiveDecodeFails = 0; // 重置计数
                        }
                    } else {
                        // 重置失败计数
                        if (consecutiveDecodeFails > 0) {
                            log.info("抽帧进程恢复正常: taskId={}, 已抽取{}帧", task.getTaskId(), lastQueuedFrame);
                            consecutiveDecodeFails = 0;
                        }
                    }
                }

                // 推流编码器监控
                if (task.isBoundToChannel()) {
                    boolean isV5 = pipelineOrchestrator instanceof org.dromara.ai.runtime.v5.VideoPipelineOrchestratorV5;
                    if (isV5) {
                        Thread pushThread = task.getPushStreamThread();
                        boolean pushThreadAlive = pushThread != null && pushThread.isAlive();
                        if (!pushThreadAlive && task.isPushStreamActive() && task.isRunning()) {
                            log.warn("推流线程停止: taskId={}", task.getTaskId());
                        }
                    } else {
                        boolean pushEncoderAlive = task.getPushEncoderProcess() != null && task.getPushEncoderProcess().isAlive();
                        if (!pushEncoderAlive && task.isPushStreamActive() && task.isRunning()) {
                            log.warn("推流编码器停止: taskId={}", task.getTaskId());
                            // 编码器会在循环中自动重启
                        }
                    }
                }

                // 添加任务停止的检查
                if (!task.isRunning()) {
                    log.info("任务停止标志已设置，退出监控: taskId={}", task.getTaskId());
                    break;
                }

                Thread.sleep(5000);

            } catch (InterruptedException ie) {
                log.info("监控线程被中断: taskId={}", task.getTaskId());
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.error("监控线程异常: taskId={}", task.getTaskId(), e);
                errorCount++;

                if (errorCount > MAX_ERRORS) {
                    log.error("监控线程异常次数过多，停止任务: taskId={}", task.getTaskId());
                    task.stop();
                    break;
                }

                sleepQuiet(5000);
            }
        }

        long duration = System.currentTimeMillis() - startTime;
        log.info("监控线程退出: taskId={}, 运行时长={}ms, 总错误次数={}",
            task.getTaskId(), duration, errorCount);
    }

    /**
     * 重新初始化队列
     */
    private void reinitializeQueues(GpuVideoTask task) {
        try {
            log.warn("尝试重新初始化队列: taskId={}", task.getTaskId());

            if (task.getAiQueue() == null) {
                task.setAiQueue(new LinkedBlockingQueue<>(30));
            }

            if (task.isBoundToChannel()) {
                if (task.getPushWriterQueue() == null) {
                    task.setPushWriterQueue(new LinkedBlockingQueue<>(1200));
                }
                if (task.getPushStreamQueue() == null) {
                    task.setPushStreamQueue(new LinkedBlockingQueue<>(1200));
                }
            }

            log.info("队列重新初始化完成: taskId={}, {}",
                task.getTaskId(), task.getQueueStatus());

        } catch (Exception e) {
            log.error("重新初始化队列失败: taskId={}", task.getTaskId(), e);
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
