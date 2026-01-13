package org.dromara.ai.runtime;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.opencv_core.Mat;
import org.dromara.ai.domain.CameraCondition;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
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
import org.dromara.ai.service.*;
import org.dromara.ai.service.impl.MergeDrawResultService;
import org.dromara.common.redis.utils.RedisUtils;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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
    private final MergeDrawResultService mergeDrawResultService;
    private final IModelVersionService modelVersionService;
    private final ILabelService labelService;
    private final IServerService serverService;
    private final OnnxInferenceEngine onnxInferenceEngine;

    private final Map<String, FrameState> frameStates = new ConcurrentHashMap<>();
    private final ExecutorService inferenceExecutor;

    public FrameAggregator(ISceneService sceneService, PluginManager pluginManager,
                           MergeDrawResultService mergeDrawResultService,
                           IModelVersionService modelVersionService,
                           ILabelService labelService,
                           IServerService serverService,
                           OnnxInferenceEngine onnxInferenceEngine) {
        this.sceneService = sceneService;
        this.pluginManager = pluginManager;
        this.mergeDrawResultService = mergeDrawResultService;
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
        Set<Long> modelVersionIds = sceneService.getModelVersionIdsBySceneIds(
            Collections.singletonList(scene.getSceneId()));

        if (modelVersionIds == null || modelVersionIds.isEmpty()) {
            return new AnalysisResultVo();
        }

        List<CompletableFuture<AnalysisResultVo>> modelFutures = modelVersionIds.stream()
            .map(modelVersionId -> CompletableFuture.supplyAsync(() ->
                    runOnnxInference(camera, taskId, frameBytes, modelVersionId, mat, scene.getSceneId()),
                inferenceExecutor
            ))
            .collect(Collectors.toList());

        try {
            // 延长超时时间至 30 秒，适应大模型 CPU 推理
            CompletableFuture.allOf(modelFutures.toArray(new CompletableFuture[0]))
                .get(30, TimeUnit.SECONDS);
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
                    return new AnalysisResultVo();
                } catch (Exception e) {
                    log.error("获取模型结果失败: frame={}", frameBytes.getFrameIndex(), e);
                    return new AnalysisResultVo();
                }
            })
            .filter(Objects::nonNull)
            .collect(Collectors.toList());

        return mergeResults(camera.getCameraId(), results);
    }

    private AnalysisResultVo runOnnxInference(CameraVo camera, Long taskId,
                                              FrameBytes frameBytes, Long modelVersionId,
                                              Mat mat, Long sceneId) {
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
                return new AnalysisResultVo();
            }

            OnnxModelSession session = onnxInferenceEngine.loadModel(
                modelVersion.getPath(),
                modelVersion.getVersion()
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
                return new AnalysisResultVo();
            }

            if (mat.rows() <= 0 || mat.cols() <= 0) {
                log.error("Mat尺寸无效: taskId={}, frame={}, size={}x{}",
                    taskId, frameBytes.getFrameIndex(), mat.cols(), mat.rows());
                return new AnalysisResultVo();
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
            result = enrichBoxesWithLabelAndServer(result, modelVersion.getModelId(), modelVersion.getVersion());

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
            return new AnalysisResultVo();
        }
    }

    private AnalysisResultVo convertOnnxResultToAnalysisResult(OnnxInferenceResult onnxResult,
                                                               Long modelVersionId, Long sceneId,
                                                               String cameraId, String traceId,
                                                               String frameId,
                                                               Float modelVersionConf) {  // ← ModelVersion的conf
        AnalysisResultVo result = new AnalysisResultVo();
        result.setCameraId(cameraId);
        result.setTraceId(traceId);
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

        // 一级过滤: ModelVersion的conf阈值
        float modelConf = modelVersionConf != null ? modelVersionConf : 0.35f;  // increased default threshold
        List<AnalysisResultVo.BBox> boxes = onnxResult.getBoxes().stream()
            .filter(box -> box.getConfidence() >= modelConf)  // ← 第一层过滤
            .map(box -> {
                AnalysisResultVo.BBox voBox = new AnalysisResultVo.BBox();
                voBox.setX1(box.getX1());
                voBox.setY1(box.getY1());
                voBox.setX2(box.getX2());
                voBox.setY2(box.getY2());
                voBox.setConfidence(box.getConfidence());
                voBox.setClassId((long) box.getClassId());
                voBox.setSceneId(sceneId);
                voBox.setModelVersionId(modelVersionId);  // ← 保存ModelVersionId用于后续查询
                return voBox;
            })
            .collect(Collectors.toList());
        result.setBoxes(boxes);

        return result;
    }

    private AnalysisResultVo filterByLabelThreshold(AnalysisResultVo result, Long modelId) {
        Map<Integer, Float> labelConfMap = labelService.getLabelListConfByModelId(modelId);

        if (result.getBoxes() != null) {
            List<AnalysisResultVo.BBox> filteredBoxes = result.getBoxes().stream()
                .filter(box -> {
                    int classId = box.getClassId().intValue();
                    if (labelConfMap.containsKey(classId)) {
                        return box.getConfidence() >= labelConfMap.get(classId);
                    }
                    return true;
                })
                .collect(Collectors.toList());
            result.setBoxes(filteredBoxes);
        }

        return result;
    }

    /**
     * 三级处理: 为每个Box补充Label和Server信息(用于直播效果图绘制)
     * classId → Label → Server (拓展多个字段: labelName, serverName, serverRgb)
     *
     * 即使找不到Server也应该保留框，使用默认的Label信息和颜色
     */
    private AnalysisResultVo enrichBoxesWithLabelAndServer(AnalysisResultVo result, Long modelId, String modelVersion) {
        if (result.getBoxes() == null || result.getBoxes().isEmpty()) {
            return result;
        }

        // 查询模型的所有标签（class_id → label_name）
        List<org.dromara.ai.domain.vo.LabelVo> labelList = labelService.selectLabelListByModelId(modelId);
        Map<Integer, org.dromara.ai.domain.vo.LabelVo> labelMap = labelList.stream()
            .collect(Collectors.toMap(
                org.dromara.ai.domain.vo.LabelVo::getClassId,
                Function.identity(),
                (l1, l2) -> l1
            ));

        // 处理每个Box，确保都有标签和颜色（即使没有Server也保留）
        result.getBoxes().forEach(box -> {
            int classId = box.getClassId().intValue();
            org.dromara.ai.domain.vo.LabelVo label = labelMap.get(classId);

            if (label != null) {
                // 设置label信息
                box.setLabelId(label.getLabelId());
                box.setClassName(label.getClassName());  // label_name

                // 查询该label的server(绘制直播效果图时使用server的rgb)
                ServerVo server = serverService.findServerByCameraAndClassId(result.getCameraId(), classId, modelVersion);
                if (server != null) {
                    box.setServerId(server.getServerId());
                    box.setServerName(server.getName());
                    box.setRgb(server.getRgb());  // ← 使用server的rgb绘制直播
                    log.debug("标签富化: classId={}, labelName={}, serverName={}, rgb={}",
                        classId, label.getClassName(), server.getName(), server.getRgb());
                } else {
                    // 即使没有Server也保留框，使用默认颜色
                    box.setRgb("0,255,0");  // 默认绿色
                    box.setServerName(label.getClassName());  // 使用label名作为显示名
                    log.debug("未找到Server，保留框: classId={}, labelName={}, rgb={}",
                        classId, label.getClassName(), box.getRgb());
                }
            } else {
                // Label也不存在，使用默认值
                box.setClassName("Unknown");
                box.setRgb("0,255,0");  // 默认绿色
                box.setServerName("Unknown");
                log.debug("未找到Label，使用默认值: classId={}", classId);
            }
        });

        return result;
    }

    private AnalysisResultVo mergeResults(String cameraId, List<AnalysisResultVo> results) {
        if (results == null || results.isEmpty()) {
            return new AnalysisResultVo();
        }

        if (results.size() == 1) {
            return results.get(0);
        }

        AnalysisResultVo merged = new AnalysisResultVo();
        merged.setCameraId(cameraId);
        merged.setTraceId(results.get(0).getTraceId());
        merged.setFrameId(results.get(0).getFrameId());
        merged.setImageSize(results.get(0).getImageSize());

        List<AnalysisResultVo.BBox> allBoxes = results.stream()
            .filter(r -> r.getBoxes() != null)
            .flatMap(r -> r.getBoxes().stream())
            .collect(Collectors.toList());
        merged.setBoxes(allBoxes);

        List<AnalysisResultVo.Polygon> allPolys = results.stream()
            .filter(r -> r.getPolys() != null)
            .flatMap(r -> r.getPolys().stream())
            .collect(Collectors.toList());
        merged.setPolys(allPolys);

        AnalysisResultVo.TimingInfo avgTiming = new AnalysisResultVo.TimingInfo();
        double totalMs = results.stream()
            .filter(r -> r.getTiming() != null)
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

            AnalysisResultVo result = plugin.processImageForBytesV2(
                camera, taskId, String.valueOf(frameBytes.getFrameIndex()),
                jpegBytes, scene, mat);

            if (result != null && result.getBoxes() != null) {
                result.getBoxes().forEach(box -> box.setSceneId(scene.getSceneId()));
            }
            if (result != null && result.getPolys() != null) {
                result.getPolys().forEach(poly -> poly.setSceneId(scene.getSceneId()));
            }

            return result != null ? result : new AnalysisResultVo();

        } catch (Exception e) {
            log.error("插件场景处理失败: sceneId={}", scene.getSceneId(), e);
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
