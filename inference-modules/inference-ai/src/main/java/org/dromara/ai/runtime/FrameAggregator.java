package org.dromara.ai.runtime;

import org.dromara.ai.Ai;
import org.dromara.ai.InferenceGrpc;
import com.google.protobuf.ByteString;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.opencv_core.Mat;
import org.dromara.ai.domain.CameraCondition;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.LabelVo;
import org.dromara.ai.domain.vo.ModelVersionVo;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.domain.vo.ServerVo;
import org.dromara.ai.enumeration.SceneType;
import org.dromara.ai.onnx.OnnxInferenceEngine;
import org.dromara.ai.onnx.OnnxInferenceResult;
import org.dromara.ai.onnx.OnnxModelSession;
import org.dromara.ai.opencv.OpenCVDrawer;
import org.dromara.ai.plugin.AiPlugin;
import org.dromara.ai.plugin.PluginManager;
import org.dromara.ai.service.ILabelService;
import org.dromara.ai.service.IModelVersionService;
import org.dromara.ai.service.ISceneService;
import org.dromara.ai.service.IServerService;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.redis.utils.RedisUtils;
import org.springframework.core.env.Environment;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;


/**
 * 帧聚合器
 *
 * @author zhanggaoxue
 * @since 2025-12-22  18:09:32
 */
@Slf4j
public class FrameAggregator {
    private final ISceneService sceneService;
    private final PluginManager pluginManager;
    private final IModelVersionService modelVersionService;
    private final ILabelService labelService;
    private final IServerService serverService;
    private final OnnxInferenceEngine onnxInferenceEngine;

    private final Map<String, FrameState> frameStates = new ConcurrentHashMap<>();
    private final ExecutorService inferenceExecutor;
    private final Boolean onnxEnable;
    private final InferenceGrpc.InferenceBlockingStub inferenceServiceBlockingStub;

    // 插件/服务场景推理：为避免 Mat.clone() 频繁分配释放，使用 MatPool 复用稳定帧缓冲
    private final Object stableMatPoolLock = new Object();
    private final int stableMatPoolSize;
    private volatile MatPool stableMatPool;

    private final String FAT_SCENE_LABEL_KEY = "FrameAggregator:scene_label";

    public FrameAggregator(ISceneService sceneService, PluginManager pluginManager,
                           IModelVersionService modelVersionService,
                           ILabelService labelService,
                           IServerService serverService,
                           OnnxInferenceEngine onnxInferenceEngine) {
        this.sceneService = sceneService;
        this.pluginManager = pluginManager;
        this.modelVersionService = modelVersionService;
        this.labelService = labelService;
        this.serverService = serverService;
        this.onnxInferenceEngine = onnxInferenceEngine;

        this.inferenceExecutor = Executors.newFixedThreadPool(
            Runtime.getRuntime().availableProcessors() * 2,
            r -> {
                Thread t = new Thread(r, "OnnxInference");
                t.setDaemon(true);
                return t;
            }
        );

        Environment env = SpringUtils.getBean(Environment.class);
        this.onnxEnable = Boolean.parseBoolean(env.getProperty("algorithm.onnx.enabled", "true"));
        // MatPool 大小：默认 8（插件/服务场景并发时一般足够），可通过配置调大
        this.stableMatPoolSize = parsePositiveInt(env.getProperty("algorithm.runtime.plugin.matpool.size"), 8);
        this.inferenceServiceBlockingStub = SpringUtils.context().getBean(InferenceGrpc.InferenceBlockingStub.class);
    }

    private static int parsePositiveInt(String s, int defaultVal) {
        if (s == null || s.trim().isEmpty()) {
            return defaultVal;
        }
        try {
            int v = Integer.parseInt(s.trim());
            return v > 0 ? v : defaultVal;
        } catch (Exception ignore) {
            return defaultVal;
        }
    }

    private MatPool getOrCreateStableMatPool(Mat src) {
        if (src == null || src.isNull() || src.empty() || src.rows() <= 0 || src.cols() <= 0) {
            return null;
        }
        int w = src.cols();
        int h = src.rows();
        int t = src.type();
        MatPool pool = this.stableMatPool;
        if (pool != null && pool.matches(w, h, t)) {
            return pool;
        }
        synchronized (stableMatPoolLock) {
            pool = this.stableMatPool;
            if (pool == null || !pool.matches(w, h, t)) {
                // 分辨率变化：清理旧池（释放旧尺寸 Mat），重建新池
                try {
                    if (pool != null) {
                        pool.clear();
                    }
                } catch (Throwable ignore) {
                }
                this.stableMatPool = new MatPool(w, h, t, stableMatPoolSize);
            }
            return this.stableMatPool;
        }
    }

    private AnalysisResultVo createEmptyResult(String cameraId, Long taskId, FrameBytes fb) {
        AnalysisResultVo vo = new AnalysisResultVo();
        vo.setCameraId(cameraId);
        vo.setTaskId(taskId != null ? String.valueOf(taskId) : null);
        if (fb != null) {
            vo.setFrameId(String.valueOf(fb.getFrameIndex()));
            Mat mat = fb.getMat();
            if (mat != null && !mat.isNull() && !mat.empty()) {
                AnalysisResultVo.ImageSize size = new AnalysisResultVo.ImageSize();
                size.setWidth(mat.cols());
                size.setHeight(mat.rows());
                vo.setImageSize(size);
            }
        }
        return vo;
    }

    public CompletableFuture<FrameResult> processFrame(CameraVo camera, Long taskId,
                                                       FrameBytes frameBytes) {
        String frameKey = String.format("%s_%s_%d", camera.getCameraId(), taskId, frameBytes.getFrameIndex());
        FrameState frameState = new FrameState(frameKey, camera.getSceneIdList().size());

        frameStates.put(frameKey, frameState);

        Mat mat = frameBytes.getMat();
        if (mat == null) {
            mat = OpenCVDrawer.jpegBytesToMat(frameBytes.getJpegBytes());
            frameBytes.setMat(mat);
        }

        final Mat finalMat = mat;

        List<CompletableFuture<SceneResult>> sceneFutures = camera.getSceneIdList().stream()
            .map(sceneId -> processScene(camera, taskId, frameBytes, sceneId, frameState, finalMat))
            .collect(Collectors.toList());

        return CompletableFuture.allOf(sceneFutures.toArray(new CompletableFuture[0]))
            .thenApply(v -> {
                List<AnalysisResultVo> allResults = sceneFutures.stream()
                    .map(CompletableFuture::join)
                    .filter(Objects::nonNull)
                    .map(SceneResult::getAnalysisResultVo)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());

                AnalysisResultVo mergedResult = mergeResults(camera.getCameraId(), allResults);

                frameStates.remove(frameKey);

                return new FrameResult(mergedResult, frameBytes);
            })
            .exceptionally(e -> {
                log.error("处理帧异常: frameKey={}", frameKey, e);
                frameStates.remove(frameKey);
                return null;
            });
    }

    private CompletableFuture<SceneResult> processScene(CameraVo camera, Long taskId,
                                                        FrameBytes frameBytes, Long sceneId,
                                                        FrameState frameState, Mat mat) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                SceneVo scene = sceneService.queryById(sceneId);
                if (scene == null) {
                    log.error("场景不存在: sceneId={}", sceneId);
                    frameState.sceneCompleted();
                    return null;
                }

                AnalysisResultVo result;
                if (scene.getSceneType() == SceneType.PLUGIN) {
                    result = processPluginScene(camera, taskId, frameBytes, scene, mat);
                } else {
                    result = processServiceScene(camera, taskId, frameBytes, scene, mat);
                }

                frameState.sceneCompleted();
                return new SceneResult(sceneId, result);
            } catch (Exception e) {
                log.error("场景处理失败: sceneId={}", sceneId, e);
                frameState.sceneCompleted();
                return null;
            }
        }, inferenceExecutor);
    }

    public AnalysisResultVo processServiceScene(CameraVo camera, Long taskId,
                                                FrameBytes frameBytes, SceneVo scene, Mat mat) {
        // 重要：推理在 inferenceExecutor 中并发执行。
        // 若上游复用/释放了 mat（例如 MatPool/RingBuffer slot 复用），异步线程可能看到 mat 变空或 native pointer 失效。
        // 这里使用 MatPool 获取“稳定帧缓冲”，并做一次 copyTo，避免 Mat.clone() 带来的频繁 native malloc/free。
        if (mat == null || mat.isNull() || mat.empty() || mat.rows() <= 0 || mat.cols() <= 0) {
            log.warn("输入Mat无效: taskId={}, frame={}, sceneId={}, size={}x{}",
                taskId,
                frameBytes != null ? frameBytes.getFrameIndex() : -1,
                scene != null ? scene.getSceneId() : -1,
                mat == null ? 0 : mat.cols(),
                mat == null ? 0 : mat.rows());
            return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
        }

        Set<Long> modelVersionIds = sceneService.getModelVersionIdsBySceneIds(
            Collections.singletonList(scene.getSceneId()));

        if (modelVersionIds == null || modelVersionIds.isEmpty()) {
            return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
        }

        MatPool pool = getOrCreateStableMatPool(mat);
        if (pool == null) {
            return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
        }

        final Mat stableMat = pool.acquire();
        try {
            mat.copyTo(stableMat);
        } catch (Throwable t) {
            log.error("复制Mat到稳定缓冲失败: taskId={}, frame={}, sceneId={}, size={}x{}",
                taskId,
                frameBytes != null ? frameBytes.getFrameIndex() : -1,
                scene != null ? scene.getSceneId() : -1,
                mat.cols(), mat.rows(),
                t);
            try {
                pool.release(stableMat);
            } catch (Throwable ignore) {
            }
            return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
        }

        List<CompletableFuture<AnalysisResultVo>> modelFutures = modelVersionIds.stream()
            .map(modelVersionId -> CompletableFuture.supplyAsync(() ->
                    onnxEnable ?
                        runOnnxInference(camera, taskId, frameBytes, modelVersionId, stableMat, scene.getSceneId()) :
                        runGrpcInference(camera, taskId, frameBytes, modelVersionId, stableMat, scene.getSceneId())
                , inferenceExecutor
            ))
            .collect(Collectors.toList());

        // 延迟归还 stableMat：即使我们超时返回部分结果，也要等异步任务真正结束后再归还，避免推理中途缓冲被复用。
        CompletableFuture<Void> allFuture = CompletableFuture.allOf(modelFutures.toArray(new CompletableFuture[0]));
        AtomicBoolean recycled = new AtomicBoolean(false);
        allFuture.whenComplete((v, ex) -> {
            if (!recycled.compareAndSet(false, true)) {
                return;
            }
            try {
                pool.release(stableMat);
            } catch (Throwable ignore) {
                // best-effort
            }
        });

        try {
            // 延长超时时间至 30 秒，适应大模型 CPU 推理
            allFuture.get(30, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            log.warn("等待模型处理超时30秒: sceneId={}, frame={}, 将使用部分结果",
                scene.getSceneId(), frameBytes.getFrameIndex());
        } catch (Exception e) {
            log.error("等待模型处理异常: sceneId={}, frame={}",
                scene.getSceneId(), frameBytes.getFrameIndex(), e);
        }

        List<AnalysisResultVo> results = modelFutures.stream()
            .map(future -> {
                try {
                    // 延长单个结果获取超时至 5 秒
                    return future.get(5, TimeUnit.SECONDS);
                } catch (TimeoutException e) {
                    log.warn("获取单个模型结果超时5秒: frame={}", frameBytes.getFrameIndex());
                    return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
                } catch (Exception e) {
                    log.error("获取模型结果失败: frame={}", frameBytes.getFrameIndex(), e);
                    return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
                }
            })
            .filter(Objects::nonNull)
            .collect(Collectors.toList());

        return mergeResults(camera.getCameraId(), results);
    }

    private AnalysisResultVo runGrpcInference(CameraVo camera, Long taskId,
                                              FrameBytes frameBytes, Long modelVersionId,
                                              Mat mat, Long sceneId) {
        log.info("执行grpc远程推理,taskId={},modelVersionId={},sceneId={}", taskId, modelVersionId, sceneId);
        String key = String.join(":", "grpc_inference", camera.getCameraId(),
            String.valueOf(taskId), String.valueOf(modelVersionId), String.valueOf(frameBytes.getFrameIndex()));

        if (RedisUtils.hasKey(key)) {
            try {
                return (AnalysisResultVo) RedisUtils.getCacheObject(key);
            } catch (Exception e) {
                log.debug("缓存读取失败: {}", key);
            }
        }

        try {
            ModelVersionVo modelVersion = modelVersionService.selectModelVersionById(modelVersionId);
            if (modelVersion == null) {
                log.error("模型版本不存在: {}", modelVersionId);
                return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
            }

            CameraCondition condition = camera.getCondition();
            float confThreshold = modelVersion.getConf() != null ? modelVersion.getConf() : 0.35f;
            float iouThreshold = 0.45f;

            if (condition != null) {
                if (condition.getConf() != null) {
                    confThreshold = condition.getConf();
                }
                if (condition.getIou() != null) {
                    iouThreshold = condition.getIou();
                }
            }

            // 检查Mat的有效性
            if (mat == null || mat.isNull() || mat.empty()) {
                log.error("Mat无效: taskId={}, frame={}, modelVersionId={}",
                    taskId, frameBytes.getFrameIndex(), modelVersionId);
                return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
            }

            if (mat.rows() <= 0 || mat.cols() <= 0) {
                log.error("Mat尺寸无效: taskId={}, frame={}, size={}x{}",
                    taskId, frameBytes.getFrameIndex(), mat.cols(), mat.rows());
                return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
            }

            // grpc远程调用推理接口
            Ai.PredictParams.Builder params = Ai.PredictParams.newBuilder()
                .setModel(modelVersion.getVersion());

            if (condition != null) {
                Optional.ofNullable(condition.getImgsz()).ifPresent(params::setImgsz);
                Optional.ofNullable(condition.getConf()).ifPresent(params::setConf);
                Optional.ofNullable(condition.getIou()).ifPresent(params::setIou);
            }

            Ai.PredictRequest request = Ai.PredictRequest.newBuilder()
                .setTaskId(String.valueOf(taskId))
                .setFrameId(String.valueOf(frameBytes.getFrameIndex()))
                // 使用本次场景处理的稳定 Mat（避免上游复用/释放导致 frameBytes.getMat() 变空）
                .setJpegBytes(ByteString.copyFrom(OpenCVDrawer.matToJpegBytes(mat)))
                .setViz(false)
                .setIsMask(Boolean.TRUE.equals(camera.getIsMask()))
                .setParams(params.build())
                .build();

            Ai.AnalysisResult grpcResult = inferenceServiceBlockingStub.predict(request);

            // 转为AnalysisResultVo,进行二级三级过滤
            AnalysisResultVo result = convertGrpcResultToAnalysisResult(
                grpcResult, modelVersionId, sceneId, camera.getCameraId(),
                String.valueOf(taskId), String.valueOf(frameBytes.getFrameIndex()),
                modelVersion.getConf()
            );

            // 二级过滤: Label的conf阈值
            result = filterByLabelThreshold(result, modelVersion.getModelId());

            // 三级处理: 为每个Box补充Label和Server信息(用于直播绘制)
            result = enrichBoxesWithLabelAndServer(result, modelVersion.getModelId(), modelVersion.getVersion(), sceneId);

            RedisUtils.setCacheObject(key, result, Duration.ofSeconds(60));

            return result;

        } catch (Exception e) {
            log.error("Grpc模式推理失败: modelVersionId={}, frame={}",
                modelVersionId, frameBytes.getFrameIndex(), e);
            return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
        }
    }

    private AnalysisResultVo runOnnxInference(CameraVo camera, Long taskId,
                                              FrameBytes frameBytes, Long modelVersionId,
                                              Mat mat, Long sceneId) {
        log.debug("执行onnxruntime推理,taskId={},modelVersionId={},sceneId={}", taskId, modelVersionId, sceneId);
        String key = String.join(":", "onnx_inference", camera.getCameraId(),
            String.valueOf(taskId), String.valueOf(modelVersionId), String.valueOf(frameBytes.getFrameIndex()));

        if (RedisUtils.hasKey(key)) {
            try {
                return (AnalysisResultVo) RedisUtils.getCacheObject(key);
            } catch (Exception e) {
                log.debug("缓存读取失败: {}", key);
            }
        }

        try {
            ModelVersionVo modelVersion = modelVersionService.selectModelVersionById(modelVersionId);
            if (modelVersion == null || modelVersion.getPath() == null) {
                log.error("模型版本不存在或路径为空: {}", modelVersionId);
                return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
            }

            OnnxModelSession session = onnxInferenceEngine.loadModel(
                modelVersion.getPath(),
                modelVersion.getVersion(),
                modelVersion.getDevice()
            );

            CameraCondition condition = camera.getCondition();
            float confThreshold = modelVersion.getConf() != null ? modelVersion.getConf() : 0.35f;  // increased threshold to reduce NMS boxes
            float iouThreshold = 0.45f;

            if (condition != null) {
                if (condition.getConf() != null) {
                    confThreshold = condition.getConf();
                }
                if (condition.getIou() != null) {
                    iouThreshold = condition.getIou();
                }
            }

            // 检查Mat的有效性
            if (mat == null || mat.isNull() || mat.empty()) {
                log.error("Mat无效: taskId={}, frame={}, modelVersionId={}",
                    taskId, frameBytes.getFrameIndex(), modelVersionId);
                return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
            }

            if (mat.rows() <= 0 || mat.cols() <= 0) {
                log.error("Mat尺寸无效: taskId={}, frame={}, size={}x{}",
                    taskId, frameBytes.getFrameIndex(), mat.cols(), mat.rows());
                return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
            }

            OnnxInferenceResult onnxResult = onnxInferenceEngine.runInference(
                session, mat, confThreshold, iouThreshold
            );

            // 一级过滤: ModelVersion的conf阈值
            AnalysisResultVo result = convertOnnxResultToAnalysisResult(
                onnxResult, modelVersionId, sceneId, camera.getCameraId(),
                String.valueOf(taskId), String.valueOf(frameBytes.getFrameIndex()),
                modelVersion.getConf()  // ← 传入ModelVersion的conf
            );

            // 二级过滤: Label的conf阈值
            result = filterByLabelThreshold(result, modelVersion.getModelId());

            // 三级处理: 为每个Box补充Label和Server信息(用于直播绘制)
            result = enrichBoxesWithLabelAndServer(result, modelVersion.getModelId(), modelVersion.getVersion(), sceneId);

            RedisUtils.setCacheObject(key, result, Duration.ofSeconds(60));

            // 增加性能监控日志
            if (onnxResult.getTotalMs() > 1000) {
                log.warn("ONNX推理耗时过长: taskId={}, frame={}, model={}, boxes={}, total={}ms (预处理={}ms, 推理={}ms, 后处理={}ms)",
                    taskId, frameBytes.getFrameIndex(), modelVersion.getVersion(),
                    result.getBoxes().size(), onnxResult.getTotalMs(),
                    onnxResult.getPreprocessMs(), onnxResult.getInferenceMs(), onnxResult.getPostprocessMs());
            } else {
                log.debug("ONNX推理完成: taskId={}, frame={}, model={}, boxes={}, time={}ms",
                    taskId, frameBytes.getFrameIndex(), modelVersion.getVersion(),
                    result.getBoxes().size(), onnxResult.getTotalMs());
            }

            return result;

        } catch (Exception e) {
            log.error("ONNX推理失败: modelVersionId={}, frame={}",
                modelVersionId, frameBytes.getFrameIndex(), e);
            return createEmptyResult(camera.getCameraId(), taskId, frameBytes);
        }
    }

    private AnalysisResultVo convertOnnxResultToAnalysisResult(OnnxInferenceResult onnxResult,
                                                               Long modelVersionId, Long sceneId,
                                                               String cameraId, String taskId,
                                                               String frameId,
                                                               Float modelVersionConf) {  // ← ModelVersion的conf
        AnalysisResultVo result = new AnalysisResultVo();
        result.setCameraId(cameraId);
        result.setTaskId(taskId);
        result.setFrameId(frameId);

        AnalysisResultVo.ImageSize imageSize = new AnalysisResultVo.ImageSize();
        imageSize.setWidth(onnxResult.getImageWidth());
        imageSize.setHeight(onnxResult.getImageHeight());
        result.setImageSize(imageSize);

        AnalysisResultVo.TimingInfo timing = new AnalysisResultVo.TimingInfo();
        timing.setPreprocessMs((double) onnxResult.getPreprocessMs());
        timing.setInferenceMs((double) onnxResult.getInferenceMs());
        timing.setPostprocessMs((double) onnxResult.getPostprocessMs());
        timing.setTotalMs((double) onnxResult.getTotalMs());
        result.setTiming(timing);

        // 设置缩放信息
        result.setScaleRatio(onnxResult.getScaleRatio());
        result.setOriginalWidth(onnxResult.getOriginalWidth());
        result.setOriginalHeight(onnxResult.getOriginalHeight());

        // 一级过滤: ModelVersion的conf阈值（同时处理 boxes / polys / maskArea）
        float modelConf = modelVersionConf != null ? modelVersionConf : 0.35f;

        // boxes
        List<AnalysisResultVo.BBox> boxes = onnxResult.getBoxes() == null ? Collections.emptyList() :
            onnxResult.getBoxes().stream()
                .filter(b -> b != null && b.getConfidence() >= modelConf)
                .map(b -> {
                    AnalysisResultVo.BBox vb = new AnalysisResultVo.BBox();
                    vb.setX1(b.getX1());
                    vb.setY1(b.getY1());
                    vb.setX2(b.getX2());
                    vb.setY2(b.getY2());
                    vb.setConfidence(b.getConfidence());
                    vb.setClassId((long) b.getClassId());
                    vb.setSceneId(sceneId);
                    vb.setModelVersionId(modelVersionId);
                    return vb;
                })
                .collect(Collectors.toList());
        result.setBoxes(boxes);

        // polys（实例分割）
        List<AnalysisResultVo.Polygon> polys = onnxResult.getPolygons() == null ? Collections.emptyList() :
            onnxResult.getPolygons().stream()
                .filter(p -> p != null && p.getPoints() != null && !p.getPoints().isEmpty() && p.getConfidence() >= modelConf)
                .map(p -> toVoPolygonFromOnnx(p, sceneId, modelVersionId))
                .collect(Collectors.toList());
        if (!polys.isEmpty()) {
            result.setPolys(polys);
        }

        // maskArea（语义分割/实例分割面积占比）。优先使用 onnxResult.masks（更准确），否则从 polys 估算。
        AnalysisResultVo.MaskAreaInfo maskArea = buildMaskAreaFromOnnxOrPolys(
            onnxResult,
            polys,
            sceneId,
            modelConf
        );
        maskArea = postProcessMaskArea(maskArea, polys, boxes, sceneId, modelVersionId, modelConf);
        if (maskArea != null) {
            result.setMaskArea(maskArea);
        }

        return result;
    }

    private AnalysisResultVo convertGrpcResultToAnalysisResult(Ai.AnalysisResult grpcResult,
                                                               Long modelVersionId, Long sceneId,
                                                               String cameraId, String taskId,
                                                               String frameId,
                                                               Float modelVersionConf) {
        AnalysisResultVo result = new AnalysisResultVo();
        result.setCameraId(cameraId);
        result.setTaskId(taskId);
        result.setFrameId(frameId);

        AnalysisResultVo.ImageSize imageSize = new AnalysisResultVo.ImageSize();
        imageSize.setWidth(grpcResult.getImageSize().getWidth());
        imageSize.setHeight(grpcResult.getImageSize().getHeight());
        result.setImageSize(imageSize);

        AnalysisResultVo.TimingInfo timing = new AnalysisResultVo.TimingInfo();
        timing.setPreprocessMs((double) grpcResult.getTiming().getPreprocessMs());
        timing.setInferenceMs((double) grpcResult.getTiming().getInferenceMs());
        timing.setPostprocessMs((double) grpcResult.getTiming().getPostprocessMs());
        timing.setTotalMs((double) grpcResult.getTiming().getTotalMs());
        result.setTiming(timing);

        // 设置缩放信息
        result.setScaleRatio(grpcResult.getImageSize().getScaleRatio());
        result.setOriginalWidth(grpcResult.getImageSize().getOriginalWidth());
        result.setOriginalHeight(grpcResult.getImageSize().getOriginalHeight());

        float modelConf = modelVersionConf != null ? modelVersionConf : 0.35f;

        // boxes
        List<AnalysisResultVo.BBox> boxes = grpcResult.getBoxesList() == null ? Collections.emptyList() :
            grpcResult.getBoxesList().stream()
                .filter(b -> b != null && b.getConfidence() >= modelConf)
                .map(b -> {
                    AnalysisResultVo.BBox vb = new AnalysisResultVo.BBox();
                    vb.setX1(b.getX1());
                    vb.setY1(b.getY1());
                    vb.setX2(b.getX2());
                    vb.setY2(b.getY2());
                    vb.setConfidence(b.getConfidence());
                    vb.setClassId((long) b.getClassId());
                    long sid = b.getSceneId() > 0 ? b.getSceneId() : sceneId;
                    vb.setSceneId(sid);
                    vb.setModelVersionId(modelVersionId);
                    return vb;
                })
                .collect(Collectors.toList());
        result.setBoxes(boxes);

        // polys
        List<AnalysisResultVo.Polygon> polys = grpcResult.getPolysList() == null ? Collections.emptyList() :
            grpcResult.getPolysList().stream()
                .filter(p -> p != null && p.getPointsList() != null && !p.getPointsList().isEmpty() && p.getConfidence() >= modelConf)
                .map(p -> {
                    AnalysisResultVo.Polygon vp = new AnalysisResultVo.Polygon();
                    List<AnalysisResultVo.Point> pts = p.getPointsList().stream()
                        .map(pt -> {
                            AnalysisResultVo.Point vpt = new AnalysisResultVo.Point();
                            vpt.setX(pt.getX());
                            vpt.setY(pt.getY());
                            return vpt;
                        })
                        .collect(Collectors.toList());
                    vp.setPoints(pts);
                    vp.setConfidence(p.getConfidence());
                    vp.setClassId((long) p.getClassId());
                    long sid = p.getSceneId() > 0 ? p.getSceneId() : sceneId;
                    vp.setSceneId(sid);
                    vp.setModelVersionId(modelVersionId);
                    return vp;
                })
                .collect(Collectors.toList());
        if (!polys.isEmpty()) {
            result.setPolys(polys);
        }

        // maskArea：优先使用 grpcResult.mask_area；若未返回但 polys 存在则估算
        AnalysisResultVo.MaskAreaInfo maskArea = buildMaskAreaFromGrpcOrPolys(grpcResult, polys, sceneId);
        maskArea = postProcessMaskArea(maskArea, polys, boxes, sceneId, modelVersionId, modelConf);
        if (maskArea != null) {
            result.setMaskArea(maskArea);
        }

        return result;
    }


    /**
     * 一级过滤补充：maskArea 需要与 boxes/polys 的阈值过滤保持一致，并补齐 sceneId/modelVersionId 等字段
     * - 若 polys 非空：maskArea.perClassRatios 只保留 polys 中出现的 classId（避免阈值过滤后仍保留无关类别）
     * - 统一补齐：sceneId、modelVersionId
     */
    private AnalysisResultVo.MaskAreaInfo postProcessMaskArea(AnalysisResultVo.MaskAreaInfo maskArea,
                                                              List<AnalysisResultVo.Polygon> polys,
                                                              List<AnalysisResultVo.BBox> boxes,
                                                              Long fallbackSceneId,
                                                              Long modelVersionId,
                                                              float modelConf) {
        if (maskArea == null) {
            return null;
        }

        // allowed class set: prefer polys, fallback to boxes
        Set<Long> allowed;
        if (polys != null && !polys.isEmpty()) {
            allowed = polys.stream().filter(Objects::nonNull)
                .map(AnalysisResultVo.Polygon::getClassId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        } else if (boxes != null && !boxes.isEmpty()) {
            allowed = boxes.stream().filter(Objects::nonNull)
                .map(AnalysisResultVo.BBox::getClassId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        } else {
            allowed = null;
        }

        List<AnalysisResultVo.PerClassRatios> perClass = maskArea.getPerClassRatios();
        if (perClass != null && !perClass.isEmpty()) {
            List<AnalysisResultVo.PerClassRatios> filtered = perClass.stream()
                .filter(Objects::nonNull)
                .filter(r -> r.getClassId() != null)
                .filter(r -> allowed == null || allowed.isEmpty() || allowed.contains(r.getClassId()))
                .peek(r -> {
                    if (r.getSceneId() == null || r.getSceneId() <= 0) {
                        r.setSceneId(fallbackSceneId);
                    }
                    r.setModelVersionId(modelVersionId);
                })
                .collect(Collectors.toList());

            if (filtered.isEmpty()) {
                maskArea.setPerClassRatios(Collections.emptyList());
                maskArea.setOverallRatio(0f);
            } else {
                maskArea.setPerClassRatios(filtered);
                double sum = 0.0;
                for (AnalysisResultVo.PerClassRatios r : filtered) {
                    if (r != null && r.getRatio() != null) {
                        sum += r.getRatio();
                    }
                }
                maskArea.setOverallRatio((float) Math.min(sum, 1.0));
            }
        }

        return maskArea;
    }

    private AnalysisResultVo.Polygon toVoPolygonFromOnnx(OnnxInferenceResult.Polygon p, Long sceneId, Long modelVersionId) {
        AnalysisResultVo.Polygon vp = new AnalysisResultVo.Polygon();
        List<AnalysisResultVo.Point> pts = p.getPoints().stream()
            .map(pt -> {
                AnalysisResultVo.Point vpt = new AnalysisResultVo.Point();
                vpt.setX(pt.getX());
                vpt.setY(pt.getY());
                return vpt;
            })
            .collect(Collectors.toList());
        vp.setPoints(pts);
        vp.setConfidence(p.getConfidence());
        vp.setClassId((long) p.getClassId());
        vp.setSceneId(sceneId);
        vp.setModelVersionId(modelVersionId);
        return vp;
    }

    private AnalysisResultVo.MaskAreaInfo buildMaskAreaFromGrpcOrPolys(Ai.AnalysisResult grpcResult,
                                                                       List<AnalysisResultVo.Polygon> polys,
                                                                       Long fallbackSceneId) {
        if (grpcResult != null) {
            // proto3 message field: hasMaskArea() generally exists, but be tolerant if generated code differs
            boolean hasMaskArea = false;
            try {
                hasMaskArea = grpcResult.hasMaskArea();
            } catch (Throwable ignore) {
                // ignore
            }
            Ai.MaskAreaInfo ma = grpcResult.getMaskArea();
            boolean nonEmpty = ma != null && (ma.getOverallRatio() > 0f || (ma.getPerClassRatiosCount() > 0) || (ma.getPerInstanceRatiosCount() > 0));
            if (hasMaskArea || nonEmpty) {
                AnalysisResultVo.MaskAreaInfo vo = new AnalysisResultVo.MaskAreaInfo();
                vo.setOverallRatio(ma.getOverallRatio());

                if (ma.getPerClassRatiosCount() > 0) {
                    List<AnalysisResultVo.PerClassRatios> perClass = ma.getPerClassRatiosList().stream()
                        .map(p -> {
                            AnalysisResultVo.PerClassRatios r = new AnalysisResultVo.PerClassRatios();
                            r.setClassId((long) p.getClassId());
                            r.setClassName(p.getClassName());
                            r.setRatio((double) p.getRatio());
                            long sid = p.getSceneId() > 0 ? p.getSceneId() : fallbackSceneId;
                            r.setSceneId(sid);
                            // sceneName proto 未提供，保持 null
                            return r;
                        })
                        .collect(Collectors.toList());
                    vo.setPerClassRatios(perClass);
                }

                if (ma.getPerInstanceRatiosCount() > 0) {
                    vo.setPerInstanceRatios(new ArrayList<>(ma.getPerInstanceRatiosList()));
                }
                return vo;
            }
        }

        // fallback: polys -> maskArea (approx)
        if (polys == null || polys.isEmpty()) {
            return null;
        }
        return buildMaskAreaFromPolys(polys, grpcResult != null ? grpcResult.getImageSize().getWidth() : 0,
            grpcResult != null ? grpcResult.getImageSize().getHeight() : 0, fallbackSceneId);
    }

    private AnalysisResultVo.MaskAreaInfo buildMaskAreaFromOnnxOrPolys(OnnxInferenceResult onnxResult,
                                                                       List<AnalysisResultVo.Polygon> polys,
                                                                       Long sceneId,
                                                                       float confThreshold) {
        if (onnxResult != null && onnxResult.getMasks() != null && !onnxResult.getMasks().isEmpty()) {
            // onnx masks already contain per-class ratios (preferred)
            // 若同时有 polys（且已按 conf 过滤），则 maskArea 也按 polys 的 class 集合裁剪，避免“阈值过滤后仍返回不相关类别面积”。
            Set<Long> allowedCls = (polys != null && !polys.isEmpty())
                ? polys.stream().filter(Objects::nonNull).map(AnalysisResultVo.Polygon::getClassId).filter(Objects::nonNull).collect(Collectors.toSet())
                : null;

            AnalysisResultVo.MaskAreaInfo vo = new AnalysisResultVo.MaskAreaInfo();
            List<AnalysisResultVo.PerClassRatios> perClass = new ArrayList<>();
            float overall = 0f;

            for (OnnxInferenceResult.Mask m : onnxResult.getMasks()) {
                if (m == null) {
                    continue;
                }
                long clsId = (long) m.getClassId();
                if (allowedCls != null && !allowedCls.isEmpty() && !allowedCls.contains(clsId)) {
                    continue;
                }

                float ratio = m.getRatio();
                if (ratio <= 0f) {
                    continue;
                }
                AnalysisResultVo.PerClassRatios r = new AnalysisResultVo.PerClassRatios();
                r.setClassId(clsId);
                r.setRatio((double) ratio);
                r.setSceneId(sceneId);
                perClass.add(r);
                overall += ratio;
            }
            if (!perClass.isEmpty()) {
                vo.setPerClassRatios(perClass);
                vo.setOverallRatio(Math.min(overall, 1.0f));
                return vo;
            }
            // 如果裁剪后为空，继续走 polys fallback
        }

        if (polys == null || polys.isEmpty()) {
            return null;
        }
        return buildMaskAreaFromPolys(polys, onnxResult != null ? onnxResult.getImageWidth() : 0,
            onnxResult != null ? onnxResult.getImageHeight() : 0, sceneId);
    }

    private AnalysisResultVo.MaskAreaInfo buildMaskAreaFromPolys(List<AnalysisResultVo.Polygon> polys,
                                                                 int imgW,
                                                                 int imgH,
                                                                 Long fallbackSceneId) {
        if (polys == null || polys.isEmpty()) {
            return null;
        }
        double denom = (imgW > 0 && imgH > 0) ? ((double) imgW) * imgH : 0.0;
        if (denom <= 0.0) {
            // 无法计算比例，仍然返回 perInstanceRatios=0
            AnalysisResultVo.MaskAreaInfo vo = new AnalysisResultVo.MaskAreaInfo();
            vo.setOverallRatio(0f);
            return vo;
        }

        List<Float> perInstance = new ArrayList<>();
        Map<Long, Double> perClassSum = new ConcurrentHashMap<>();
        double overall = 0.0;

        for (AnalysisResultVo.Polygon p : polys) {
            if (p == null || p.getPoints() == null || p.getPoints().size() < 3) {
                continue;
            }
            double area = polygonArea(p.getPoints());
            if (area <= 0.0) {
                continue;
            }
            double ratio = area / denom;
            if (ratio <= 0.0) {
                continue;
            }
            float fr = (float) ratio;
            perInstance.add(fr);
            overall += ratio;
            Long cls = p.getClassId() != null ? p.getClassId() : -1L;
            perClassSum.merge(cls, ratio, Double::sum);
        }

        AnalysisResultVo.MaskAreaInfo vo = new AnalysisResultVo.MaskAreaInfo();
        vo.setOverallRatio((float) Math.min(overall, 1.0));
        vo.setPerInstanceRatios(perInstance);

        List<AnalysisResultVo.PerClassRatios> perClass = perClassSum.entrySet().stream()
            .map(e -> {
                AnalysisResultVo.PerClassRatios r = new AnalysisResultVo.PerClassRatios();
                r.setClassId(e.getKey());
                r.setRatio(e.getValue());
                r.setSceneId(fallbackSceneId);
                return r;
            })
            .collect(Collectors.toList());
        vo.setPerClassRatios(perClass);

        return vo;
    }

    // Shoelace formula
    private static double polygonArea(List<AnalysisResultVo.Point> pts) {
        int n = pts.size();
        double sum = 0.0;
        for (int i = 0; i < n; i++) {
            AnalysisResultVo.Point a = pts.get(i);
            AnalysisResultVo.Point b = pts.get((i + 1) % n);
            if (a == null || b == null || a.getX() == null || a.getY() == null || b.getX() == null || b.getY() == null) {
                continue;
            }
            sum += ((double) a.getX()) * b.getY() - ((double) b.getX()) * a.getY();
        }
        return Math.abs(sum) * 0.5;
    }


    private AnalysisResultVo filterByLabelThreshold(AnalysisResultVo result, Long modelId) {
        Map<String, Float> labelConfMap = labelService.getLabelListConfByModelId(modelId);
        if (labelConfMap == null || labelConfMap.isEmpty() || result == null) {
            return result;
        }

        // boxes
        if (result.getBoxes() != null) {
            List<AnalysisResultVo.BBox> filteredBoxes = result.getBoxes().stream()
                .filter(Objects::nonNull)
                .filter(box -> {
                    if (box.getClassId() == null || box.getConfidence() == null) {
                        return true;
                    }
                    int classId = box.getClassId().intValue();
                    Float th = labelConfMap.get(String.valueOf(classId));
                    return th == null || box.getConfidence() >= th;
                })
                .collect(Collectors.toList());
            result.setBoxes(filteredBoxes);
        }

        // polys
        if (result.getPolys() != null) {
            List<AnalysisResultVo.Polygon> filteredPolys = result.getPolys().stream()
                .filter(Objects::nonNull)
                .filter(poly -> {
                    if (poly.getClassId() == null || poly.getConfidence() == null) {
                        return true;
                    }
                    int classId = poly.getClassId().intValue();
                    Float th = labelConfMap.get(String.valueOf(classId));
                    return th == null || poly.getConfidence() >= th;
                })
                .collect(Collectors.toList());
            result.setPolys(filteredPolys);
        }

        // maskArea：跟随 boxes/polys 的二级过滤结果裁剪（避免 box/poly 被过滤后 maskArea 仍保留该类别）
        if (result.getMaskArea() != null && result.getMaskArea().getPerClassRatios() != null) {
            Set<Long> allowed;
            if (result.getPolys() != null && !result.getPolys().isEmpty()) {
                allowed = result.getPolys().stream().filter(Objects::nonNull)
                    .map(AnalysisResultVo.Polygon::getClassId).filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            } else if (result.getBoxes() != null && !result.getBoxes().isEmpty()) {
                allowed = result.getBoxes().stream().filter(Objects::nonNull)
                    .map(AnalysisResultVo.BBox::getClassId).filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            } else {
                allowed = null;
            }
            if (allowed != null && !allowed.isEmpty()) {
                List<AnalysisResultVo.PerClassRatios> filtered = result.getMaskArea().getPerClassRatios().stream()
                    .filter(Objects::nonNull)
                    .filter(r -> r.getClassId() != null && allowed.contains(r.getClassId()))
                    .collect(Collectors.toList());
                result.getMaskArea().setPerClassRatios(filtered);

                double sum = 0.0;
                for (AnalysisResultVo.PerClassRatios r : filtered) {
                    if (r.getRatio() != null) {
                        sum += r.getRatio();
                    }
                }
                result.getMaskArea().setOverallRatio((float) Math.min(sum, 1.0));
            }
        }

        return result;
    }

    /**
     * 三级处理: 为每个Box补充Label和Server信息(用于直播效果图绘制)
     * classId → Label → Server (拓展多个字段: labelName, serverName, serverRgb)
     * <p>
     * 即使找不到Server也应该保留框，使用默认的Label信息和颜色
     */
    private AnalysisResultVo enrichBoxesWithLabelAndServer(AnalysisResultVo result, Long modelId, String modelVersion, Long sceneId) {
        if (result == null) {
            return null;
        }

        boolean hasBoxes = result.getBoxes() != null && !result.getBoxes().isEmpty();
        boolean hasPolys = result.getPolys() != null && !result.getPolys().isEmpty();
        boolean hasMask = result.getMaskArea() != null && result.getMaskArea().getPerClassRatios() != null
            && !result.getMaskArea().getPerClassRatios().isEmpty();

        if (!hasBoxes && !hasPolys && !hasMask) {
            return result;
        }

        List<LabelVo> labelList = labelService.selectLabelListByModelId(modelId);
        // 根据场景过滤不需要的标签
        String redisKey = String.join(":", FAT_SCENE_LABEL_KEY, sceneId.toString());
        List<Long> sceneLabelIds = new ArrayList<>();
        if (RedisUtils.hasKey(redisKey)) {
            sceneLabelIds = RedisUtils.getCacheObject(redisKey);
        } else {
            sceneLabelIds = labelService.getSceneLabelIds(sceneId);
            RedisUtils.setCacheObject(redisKey, sceneLabelIds, Duration.ofHours(1));
        }

        List<Long> finalSceneLabelIds = sceneLabelIds;
        Map<Integer, LabelVo> labelMap = labelList == null ? Collections.emptyMap() :
            labelList.stream().filter(Objects::nonNull).filter(l -> finalSceneLabelIds.contains(l.getLabelId()))
                .collect(Collectors.toMap(LabelVo::getClassId, Function.identity(), (l1, l2) -> l1));

        Map<Integer, ServerVo> serverCache = new ConcurrentHashMap<>();
        Function<Integer, ServerVo> serverGetter = classId ->
            serverCache.computeIfAbsent(classId,
                cid -> serverService.findServerByCameraAndClassId(result.getCameraId(), cid, modelVersion));

        if (hasBoxes) {
            List<AnalysisResultVo.BBox> validBoxes = new ArrayList<>();
            for (AnalysisResultVo.BBox box : result.getBoxes()) {
                if (box == null || box.getClassId() == null) {
                    continue;
                }
                int classId = box.getClassId().intValue();
                LabelVo label = labelMap.get(classId);

                if (label == null) {
                    continue;
                }

                box.setLabelId(label.getLabelId());
                box.setClassName(label.getClassName());

                ServerVo server = serverGetter.apply(classId);
                if (server != null) {
                    box.setServerId(server.getServerId());
                    box.setServerName(server.getName());
                    box.setRgb(server.getRgb());
                } else {
                    box.setRgb(box.getRgb() != null ? box.getRgb() : "0,255,0");
                    box.setServerName(label != null ? label.getClassName() : box.getClassName());
                }

                validBoxes.add(box);
            }
            result.setBoxes(validBoxes);
        }

        if (hasPolys) {
            List<AnalysisResultVo.Polygon> validPolys = new ArrayList<>();
            for (AnalysisResultVo.Polygon poly : result.getPolys()) {
                if (poly == null || poly.getClassId() == null) {
                    continue;
                }
                int classId = poly.getClassId().intValue();
                LabelVo label = labelMap.get(classId);
                if (label == null) {
                    continue;
                }

                poly.setLabelId(label.getLabelId());
                poly.setClassName(label.getClassName());

                ServerVo server = serverGetter.apply(classId);
                if (server != null) {
                    poly.setServerId(server.getServerId());
                    poly.setServerName(server.getName());
                    poly.setRgb(server.getRgb());
                } else {
                    poly.setRgb(poly.getRgb() != null ? poly.getRgb() : "0,255,0");
                    poly.setServerName(label != null ? label.getClassName() : poly.getClassName());
                }
                validPolys.add(poly);
            }
            result.setPolys(validPolys);
        }

        if (hasMask) {
            List<AnalysisResultVo.PerClassRatios> validPerClass = new ArrayList<>();
            for (AnalysisResultVo.PerClassRatios r : result.getMaskArea().getPerClassRatios()) {
                if (r == null || r.getClassId() == null) {
                    continue;
                }
                int classId = r.getClassId().intValue();
                LabelVo label = labelMap.get(classId);
                if (label == null) {
                    continue;
                }

                r.setLabelId(label.getLabelId());
                r.setClassName(label.getClassName());

                ServerVo server = serverGetter.apply(classId);
                if (server != null) {
                    r.setServerId(server.getServerId());
                    r.setServerName(server.getName());
                    r.setRgb(server.getRgb());
                } else {
                    r.setRgb(r.getRgb() != null ? r.getRgb() : "0,255,0");
                    r.setServerName(label != null ? label.getClassName() : r.getClassName());
                }
                validPerClass.add(r);
            }
            result.getMaskArea().setPerClassRatios(validPerClass);
        }

        return result;
    }

    private AnalysisResultVo mergeResults(String cameraId, List<AnalysisResultVo> results) {
        if (results == null || results.isEmpty()) {
            return new AnalysisResultVo();
        }
        List<AnalysisResultVo> nonNull = results.stream().filter(Objects::nonNull).collect(Collectors.toList());
        if (nonNull.isEmpty()) {
            return new AnalysisResultVo();
        }
        if (nonNull.size() == 1) {
            return nonNull.get(0);
        }

        AnalysisResultVo merged = new AnalysisResultVo();
        merged.setCameraId(cameraId);
        // 优先查找有效的 metadata (防止因首个结果为 emptyVo 导致 metadata 丢失)
        for (AnalysisResultVo r : nonNull) {
            if (merged.getTaskId() == null && r.getTaskId() != null) merged.setTaskId(r.getTaskId());
            if (merged.getFrameId() == null && r.getFrameId() != null) merged.setFrameId(r.getFrameId());
            if (merged.getImageSize() == null && r.getImageSize() != null) merged.setImageSize(r.getImageSize());
        }

        // 兜底
        if (merged.getTaskId() == null) merged.setTaskId(nonNull.get(0).getTaskId());
        if (merged.getFrameId() == null) merged.setFrameId(nonNull.get(0).getFrameId());
        if (merged.getImageSize() == null) merged.setImageSize(nonNull.get(0).getImageSize());

        // boxes / polys：直接拼接（单模型一般不会重复；多模型时允许同时展示）
        List<AnalysisResultVo.BBox> allBoxes = nonNull.stream()
            .filter(r -> r.getBoxes() != null)
            .flatMap(r -> r.getBoxes().stream())
            .filter(Objects::nonNull)
            .collect(Collectors.toList());
        merged.setBoxes(allBoxes);

        List<AnalysisResultVo.Polygon> allPolys = nonNull.stream()
            .filter(r -> r.getPolys() != null)
            .flatMap(r -> r.getPolys().stream())
            .filter(Objects::nonNull)
            .collect(Collectors.toList());
        merged.setPolys(allPolys);

        // maskArea：按 classId 合并 ratio，同时尽量保留已富化的 className/label/server 等字段
        Map<Long, AnalysisResultVo.PerClassRatios> perClassMap = new ConcurrentHashMap<>();
        List<Float> perInstanceAll = new ArrayList<>();

        for (AnalysisResultVo r : nonNull) {
            if (r.getMaskArea() == null) {
                continue;
            }

            if (r.getMaskArea().getPerClassRatios() != null) {
                for (AnalysisResultVo.PerClassRatios pr : r.getMaskArea().getPerClassRatios()) {
                    if (pr == null || pr.getClassId() == null || pr.getRatio() == null) {
                        continue;
                    }
                    perClassMap.compute(pr.getClassId(), (k, exist) -> {
                        if (exist == null) {
                            // 直接复用 pr（减少对象创建）；后续只做 ratio 累加
                            return pr;
                        }
                        exist.setRatio((exist.getRatio() != null ? exist.getRatio() : 0.0) + pr.getRatio());
                        if (exist.getClassName() == null) exist.setClassName(pr.getClassName());
                        if (exist.getLabelId() == null) exist.setLabelId(pr.getLabelId());
                        if (exist.getServerId() == null) exist.setServerId(pr.getServerId());
                        if (exist.getServerName() == null) exist.setServerName(pr.getServerName());
                        if (exist.getRgb() == null) exist.setRgb(pr.getRgb());
                        if (exist.getSceneId() == null) exist.setSceneId(pr.getSceneId());
                        if (exist.getSceneName() == null) exist.setSceneName(pr.getSceneName());
                        if (exist.getModelVersionId() == null) exist.setModelVersionId(pr.getModelVersionId());
                        return exist;
                    });
                }
            }

            if (r.getMaskArea().getPerInstanceRatios() != null) {
                perInstanceAll.addAll(r.getMaskArea().getPerInstanceRatios());
            }
        }

        if (!perClassMap.isEmpty() || !perInstanceAll.isEmpty()) {
            AnalysisResultVo.MaskAreaInfo ma = new AnalysisResultVo.MaskAreaInfo();
            List<AnalysisResultVo.PerClassRatios> perClass = new ArrayList<>(perClassMap.values());
            ma.setPerClassRatios(perClass);
            ma.setPerInstanceRatios(perInstanceAll);

            double sum = 0.0;
            for (AnalysisResultVo.PerClassRatios pr : perClass) {
                if (pr != null && pr.getRatio() != null) {
                    sum += pr.getRatio();
                }
            }
            ma.setOverallRatio((float) Math.min(sum, 1.0));
            merged.setMaskArea(ma);
        }

        AnalysisResultVo.TimingInfo avgTiming = new AnalysisResultVo.TimingInfo();
        double totalMs = nonNull.stream()
            .filter(r -> r.getTiming() != null && r.getTiming().getTotalMs() != null)
            .mapToDouble(r -> r.getTiming().getTotalMs())
            .average()
            .orElse(0.0);
        avgTiming.setTotalMs(totalMs);
        merged.setTiming(avgTiming);

        return merged;
    }

    private AnalysisResultVo processPluginScene(CameraVo camera, Long taskId,
                                                FrameBytes frameBytes, SceneVo scene, Mat mat) {
        try {
            AiPlugin plugin = pluginManager.getPluginByCode(scene.getPluginCode());
            if (plugin == null) {
                log.error("未找到插件: pluginCode={}", scene.getPluginCode());
                return new AnalysisResultVo();
            }

            byte[] jpegBytes = frameBytes.getJpegBytes();
            if (jpegBytes == null) {
                jpegBytes = OpenCVDrawer.matToJpegBytes(mat);
                frameBytes.setJpegBytes(jpegBytes);
            }

            AnalysisResultVo result = plugin.processImageForBytes(
                camera, taskId, frameBytes,
                scene, mat);

            if (result != null && result.getBoxes() != null) {
                result.getBoxes().forEach(box -> box.setSceneId(scene.getSceneId()));
            }
            if (result != null && result.getPolys() != null) {
                result.getPolys().forEach(poly -> poly.setSceneId(scene.getSceneId()));
            }

            return result != null ? result : new AnalysisResultVo();

        } catch (Exception e) {
            log.error("插件场景处理失败: sceneId={}", scene.getSceneId(), e);
            e.printStackTrace();
            return new AnalysisResultVo();
        }
    }

    public void cancelTask(Long taskId) {
        List<String> keysToRemove = new ArrayList<>();
        for (String key : frameStates.keySet()) {
            if (key.contains("_" + taskId + "_")) {
                keysToRemove.add(key);
            }
        }

        for (String key : keysToRemove) {
            frameStates.remove(key);
            log.debug("移除帧状态: {}", key);
        }

        log.debug("已取消任务 {} 的帧聚合处理，移除 {} 个帧状态", taskId, keysToRemove.size());
    }

    public void shutdown() {
        if (inferenceExecutor != null && !inferenceExecutor.isShutdown()) {
            inferenceExecutor.shutdown();
            try {
                if (!inferenceExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                    inferenceExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                inferenceExecutor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }
}
