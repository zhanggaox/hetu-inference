package org.dromara.ai.onnx;

import ai.onnxruntime.*;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.global.opencv_core;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Scalar;
import org.dromara.ai.onnx.postprocess.PostprocessContext;
import org.dromara.ai.onnx.postprocess.PostprocessDispatcher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ONNX Runtime推理引擎
 * 负责模型加载、推理执行
 *
 * @author zhanggaoxue
 * @since 2025-12-25
 */
@Slf4j
@Component
public class OnnxInferenceEngine {

    private final OrtEnvironment env;
    // 三实例架构 - 每个模型版本维护三个独立的Session
    private final Map<String, List<OnnxModelSession>> modelSessions = new ConcurrentHashMap<>();
    // 轮询计数器：为每个模型版本循环分配实例
    private final Map<String, AtomicLong> sessionRoundRobin = new ConcurrentHashMap<>();
    private final OrtSession.SessionOptions sessionOptions;
    private boolean useGPU = false;
    private int actualNumThreads = 0;
    private static final int NUM_MODEL_INSTANCES = 1;  // 每个模型加载3个实例
    @Value("${onnx.warn-threshold-ms:100}")
    private long inferenceWarnThresholdMs;

    public OnnxInferenceEngine() throws OrtException {
        this.env = OrtEnvironment.getEnvironment();
        this.sessionOptions = new OrtSession.SessionOptions();

        // 诊断日志
        log.info("========== ONNX Runtime 诊断信息 ==========");
        log.info("ORT版本: {}", OrtEnvironment.getAvailableProviders());
        log.info("系统CPU核心数: {}", Runtime.getRuntime().availableProcessors());

        try {
            sessionOptions.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);

            // 自适应线程配置
            int numCores = Runtime.getRuntime().availableProcessors();
            this.actualNumThreads = Math.max(4, numCores);

            // 尝试启用CUDA
            boolean gpuAvailable = false;
            try {
                sessionOptions.addCUDA(0);
                gpuAvailable = true;
                this.useGPU = true;
                log.info("CUDA GPU已启用 (device=0)");
                log.info("启用内存模式优化");
                sessionOptions.setMemoryPatternOptimization(true);

                // GPU模式：减少CPU线程竞争
                sessionOptions.setIntraOpNumThreads(4);
                sessionOptions.setInterOpNumThreads(2);
                log.info("GPU模式线程配置: intraOp=4, interOp=2");

            } catch (Exception e) {
                log.warn("✗ CUDA不可用，回退到CPU推理");
                log.warn("  原因: {}", e.getMessage());
                this.useGPU = false;

                // CPU模式：充分利用CPU线程
                sessionOptions.setIntraOpNumThreads(this.actualNumThreads);
                sessionOptions.setInterOpNumThreads(Math.max(2, this.actualNumThreads / 2));
                log.info("CPU模式线程配置: intraOp={}, interOp={}",
                    this.actualNumThreads, Math.max(2, this.actualNumThreads / 2));
            }

            sessionOptions.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.PARALLEL);
            log.info("执行模式: PARALLEL");
            log.info("===========================================");

        } catch (Exception e) {
            log.error("初始化ONNX Session配置失败", e);
            throw e;
        }
    }

    public OnnxModelSession loadModel(String modelPath, String modelVersion) throws OrtException {
        if (modelSessions.containsKey(modelVersion)) {
            log.debug("模型已加载，轮询返回第{}个实例: {}",
                (sessionRoundRobin.get(modelVersion).get() % NUM_MODEL_INSTANCES) + 1, modelVersion);
            return getNextSession(modelVersion);
        }

        synchronized (modelSessions) {
            if (modelSessions.containsKey(modelVersion)) {
                return getNextSession(modelVersion);
            }

            log.info("开始加载ONNX模型的{}个实例: version={}, path={}", NUM_MODEL_INSTANCES, modelVersion, modelPath);

            try {
                List<OnnxModelSession> sessions = new ArrayList<>();

                // 加载3个模型实例
                for (int i = 0; i < NUM_MODEL_INSTANCES; i++) {
                    OrtSession session = env.createSession(modelPath, sessionOptions);

                    Map<String, NodeInfo> inputInfo = session.getInputInfo();
                    Map<String, NodeInfo> outputInfo = session.getOutputInfo();

                    String inputName = inputInfo.keySet().iterator().next();
                    String outputName = outputInfo.keySet().iterator().next();

                    TensorInfo inputTensorInfo = (TensorInfo) inputInfo.get(inputName).getInfo();
                    long[] inputShape = inputTensorInfo.getShape();

                    OnnxModelSession modelSession = new OnnxModelSession(
                        session,
                        modelVersion + "#" + (i + 1),
                        inputName,
                        outputName,
                        inputShape
                    );

                    sessions.add(modelSession);
                    log.info("模型实例{}加载成功: version={}, inputShape={}", i + 1, modelVersion, inputShape);
                }

                modelSessions.put(modelVersion, sessions);
                sessionRoundRobin.put(modelVersion, new AtomicLong(0));

                log.info(" 模型加载完成（3个实例）: version={}, inputShape={}",
                    modelVersion, sessions.get(0).getInputShape());

                return getNextSession(modelVersion);
            } catch (Exception e) {
                log.error("模型加载失败: version={}, path={}", modelVersion, modelPath, e);
                throw e;
            }
        }
    }

    /**
     * V6轮询获取下一个可用的模型实例
     * 支持多路视频共享同一模型时，3个实例均衡分配
     */
    public OnnxModelSession getNextSession(String modelVersion) {
        List<OnnxModelSession> sessions = modelSessions.get(modelVersion);
        if (sessions == null || sessions.isEmpty()) {
            throw new RuntimeException("模型未加载: " + modelVersion);
        }

        AtomicLong counter = sessionRoundRobin.computeIfAbsent(modelVersion, k -> new AtomicLong(0));
        long index = counter.getAndIncrement() % NUM_MODEL_INSTANCES;

        OnnxModelSession session = sessions.get((int) index);
        log.debug("轮询分配模型实例{}: version={}", (int) index + 1, modelVersion);
        return session;
    }

    public void unloadModel(String modelVersion) {
        List<OnnxModelSession> sessions = modelSessions.remove(modelVersion);
        sessionRoundRobin.remove(modelVersion);

        if (sessions != null) {
            for (int i = 0; i < sessions.size(); i++) {
                try {
                    sessions.get(i).close();
                    log.info("模型实例{}已卸载: {}", i + 1, modelVersion);
                } catch (Exception e) {
                    log.error("卸载模型实例{}{{}}{失败}: {}", i + 1, modelVersion, e);
                }
            }
            log.info(" 模型的所有实例已帶需: {}", modelVersion);
        }
    }

    /**
     * 预热模型：执行一次虚拟推理，确保模型真正加载到GPU显存
     */
    public void warmupModel(OnnxModelSession modelSession) {
        try {
            // 创建一个640x640的虚拟图像（全零）
            Mat dummyMat = new Mat(640, 640, opencv_core.CV_8UC3, new Scalar(0, 0, 0, 0));

            log.debug("执行预热推理: version={}, inputShape={}",
                modelSession.getModelVersion(), modelSession.getInputShape());

            // 执行一次完整的推理流程（预处理 + 推理 + 后处理）
            OnnxInferenceResult result = runInference(modelSession, dummyMat, 0.25f, 0.45f);

            log.info("预热推理成功: version={}, 耗时={}ms (预处理={}ms, 推理={}ms, 后处理={}ms), 检测框={}",
                modelSession.getModelVersion(),
                result.getTotalMs(),
                result.getPreprocessMs(),
                result.getInferenceMs(),
                result.getPostprocessMs(),
                result.getBoxes().size());

            // 释放虚拟图像
            dummyMat.release();

        } catch (Exception e) {
            log.warn("预热推理失败（不影响模型加载）: version={}, error={}",
                modelSession.getModelVersion(), e.getMessage());
        }
    }

    public OnnxInferenceResult runInference(OnnxModelSession modelSession, Mat inputMat,
                                            float confThreshold, float iouThreshold) throws OrtException {

        long startTime = System.nanoTime();

        // Ultralytics YOLOv11 预处理：letterbox + BGR->RGB + /255 + NCHW
        long preprocessStart = System.nanoTime();
        int modelH = (int) modelSession.getInputShape()[2];
        int modelW = (int) modelSession.getInputShape()[3];

        OnnxPreprocessor.PreprocessResult preprocessResult =
            OnnxPreprocessor.preprocessUltralyticsYolo(inputMat, modelW, modelH);

        float[] preprocessedData = preprocessResult.getNchw();
        long[] actualShape = preprocessResult.getShape();
        long preprocessMs = (System.nanoTime() - preprocessStart) / 1_000_000;

        // 张量分配
        long tensorAllocStart = System.nanoTime();
        FloatBuffer buffer = FloatBuffer.wrap(preprocessedData);

        // actualShape 已由预处理返回（{1,3,modelH,modelW}）

        OnnxTensor inputTensor = OnnxTensor.createTensor(
            env,
            buffer,
            actualShape
        );
        long tensorAllocMs = (System.nanoTime() - tensorAllocStart) / 1_000_000;

        // 推理
        long inferenceStart = System.nanoTime();
        Map<String, OnnxTensor> inputs = new HashMap<>();
        inputs.put(modelSession.getInputName(), inputTensor);
        OrtSession.Result result = modelSession.getSession().run(inputs);
        long inferenceMs = (System.nanoTime() - inferenceStart) / 1_000_000;

        // 后处理（Ultralytics YOLOv11）
        long postprocessStart = System.nanoTime();

        // 先取出所有输出到 Java 对象，再关闭 ORT 资源（segment 等任务需要 det+proto 多输出）
        Map<String, Object> ortOutputs = new HashMap<>();
        for (Map.Entry<String, OnnxValue> e : result) {
            ortOutputs.put(e.getKey(), e.getValue().getValue());
        }
        Object rawOutput = result.get(0).getValue();

        inputTensor.close();
        result.close();
        PostprocessDispatcher dispatcher = new PostprocessDispatcher();

        PostprocessContext ctx = new PostprocessContext();
        ctx.setOrtOutput(rawOutput);
        // 兼容：如果 PostprocessContext 支持多输出（如 segment 的 det+proto），则注入全部输出
        try {
            ctx.getClass().getMethod("setOrtOutputs", Map.class).invoke(ctx, ortOutputs);
        } catch (NoSuchMethodException ignore) {
            // 老版本没有该字段，忽略
        } catch (Exception ex) {
            log.warn("注入 ortOutputs 失败，将仅使用第一个输出做后处理: {}", ex.toString());
        }

        ctx.setPre(preprocessResult); // Ultralytics 预处理结果（含 gain/pad）
        ctx.setConfThres(confThreshold);
        ctx.setIouThres(iouThreshold);
        ctx.setTopK(3000);
        ctx.setMaxNms(30000);
        ctx.setMaxDet(300);

        // 明确指定模型类型，避免启发式误判
        modelSession.getSession().getMetadata().getCustomMetadataValue("modelType")
            .ifPresent(modelType -> ctx.getMeta().put("modelType", modelType));
        modelSession.getSession().getMetadata().getCustomMetadataValue("modelNc")
            .ifPresent(modelNc -> ctx.getMeta().put("modelNc", modelNc));
        modelSession.getSession().getMetadata().getCustomMetadataValue("agnostic_nms")
            .ifPresent(agnostic_nms -> ctx.getMeta().put("agnostic_nms", Boolean.valueOf(agnostic_nms)));
        modelSession.getSession().getMetadata().getCustomMetadataValue("nms")
            .ifPresent(nms -> {
                boolean builtIn = Boolean.valueOf(nms);
                // nms=true 表示模型内置 NMS，可跳过后处理 NMS
                ctx.getMeta().put("nms", builtIn);
                // 兼容后处理包的其他键名
                ctx.getMeta().put("builtInNms", builtIn);
            });
        modelSession.getSession().getMetadata().getCustomMetadataValue("task")
            .ifPresent(task -> ctx.getMeta().put("task", task));

        // 如果 onnx 输出是 logits（非 0~1），则设 true
//        ctx.setApplySigmoid(true);

        // todo 根据本次推理所需标签填，只要 person（classId=0）可加速：
//         ctx.setTargetClasses(new int[]{0});

        OnnxInferenceResult inferenceResult = dispatcher.dispatch(ctx);

        long postprocessMs = (System.nanoTime() - postprocessStart) / 1_000_000;

        long totalMs = (System.nanoTime() - startTime) / 1_000_000;

        // 诊断日志（仅在推理耗时>100ms时输出）
        if (totalMs > inferenceWarnThresholdMs) {
            log.warn("[性能诊断] 推理耗时过长: total={}ms (预处理={}ms, 张量分配={}ms, 推理={}ms [{}}], 后处理={}ms), GPU={}",
                totalMs, preprocessMs, tensorAllocMs, inferenceMs, useGPU ? "GPU" : "CPU", postprocessMs, useGPU);
        } else {
            log.debug("推理耗时: total={}ms (预处理={}ms, 张量分配={}ms, 推理={}ms, 后处理={}ms)",
                totalMs, preprocessMs, tensorAllocMs, inferenceMs, postprocessMs);
        }

        inferenceResult.setPreprocessMs(preprocessMs);
        inferenceResult.setInferenceMs(inferenceMs);
        inferenceResult.setPostprocessMs(postprocessMs);
        inferenceResult.setTotalMs(totalMs);

        // 设置缩放信息
        inferenceResult.setScaleRatio(preprocessResult.getGain());
        inferenceResult.setOriginalWidth(preprocessResult.getOriginalWidth());
        inferenceResult.setOriginalHeight(preprocessResult.getOriginalHeight());

        return inferenceResult;
    }

    /**
     * 转置YOLO输出: [features, detections] -> [detections, features]
     * YOLO11输出格式为 [84, 8400]，需要转置为 [8400, 84]
     */
    private float[][] transposeYoloOutput(float[][] input, int numFeatures, int numDetections) {
        float[][] transposed = new float[numDetections][numFeatures];

        for (int i = 0; i < numFeatures; i++) {
            for (int j = 0; j < numDetections; j++) {
                transposed[j][i] = input[i][j];
            }
        }

        log.debug("YOLO输出转置完成: [{}][{}] -> [{}][{}]",
            numFeatures, numDetections, numDetections, numFeatures);

        return transposed;
    }

    @PreDestroy
    public void cleanup() {
        log.info("开始清理ONNX模型资源...");
        modelSessions.forEach((key, sessions) -> {
            for (int i = 0; i < sessions.size(); i++) {
                try {
                    sessions.get(i).close();
                    log.debug("关闭模型实例{}: {}", i + 1, key);
                } catch (Exception e) {
                    log.error("关闭模型实例{}失败: {}", i + 1, key, e);
                }
            }
        });
        modelSessions.clear();
        sessionRoundRobin.clear();

        try {
            sessionOptions.close();
        } catch (Exception e) {
            log.error("关闭SessionOptions失败", e);
        }

        log.info("ONNX资源清理完成");
    }
}
