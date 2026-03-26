package org.dromara.ai.onnx;

import ai.onnxruntime.*;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.global.opencv_core;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Scalar;
import org.dromara.ai.config.OnnxProperties;
import org.dromara.ai.onnx.postprocess.PostprocessContext;
import org.dromara.ai.onnx.postprocess.PostprocessDispatcher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.stream.Collectors;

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
    // n实例架构 - 每个模型版本维护n个独立的Session
    private final Map<String, List<OnnxModelSession>> modelSessions = new ConcurrentHashMap<>();
    // 轮询计数器：为每个模型版本循环分配实例
    private final Map<String, AtomicLong> sessionRoundRobin = new ConcurrentHashMap<>();

    private enum SelectedEP {CPU, CUDA, ASCEND}

    private final SelectedEP selectedEP;
    /**
     * true 表示启用了加速EP（CUDA 或 Ascend），用于性能日志标签。
     */
    private boolean useGPU = false;
    private int actualNumThreads = 0;
    private int cpuInterThreads = 0;

    private final OnnxProperties onnxProperties;

    public OnnxInferenceEngine(OnnxProperties onnxProperties) throws OrtException {
        this.onnxProperties = onnxProperties;
        this.env = OrtEnvironment.getEnvironment();

        // 诊断日志
        log.info("========== ONNX Runtime 诊断信息 ==========");
        log.info("ORT版本: {}", OrtEnvironment.getAvailableProviders());
        log.info("系统CPU核心数: {}", Runtime.getRuntime().availableProcessors());

        // 自适应线程配置
        int numCores = Runtime.getRuntime().availableProcessors();
        this.actualNumThreads = Math.max(4, numCores);
        this.cpuInterThreads = Math.max(2, this.actualNumThreads / 2);

        Set<OrtProvider> availableProviders = OrtEnvironment.getAvailableProviders();
        log.info("ORT可用Providers: {}", availableProviders);

        // 选择并验证EP（不在构造期绑定具体 deviceId；每个设备会创建独立 SessionOptions）
        this.selectedEP = selectExecutionProvider(availableProviders);
        this.useGPU = (this.selectedEP != SelectedEP.CPU);

        if (this.selectedEP == SelectedEP.CPU) {
            log.info("最终EP选择: CPU (回退/显式CPU)");
            log.info("CPU模式线程配置: intraOp={}, interOp={}", this.actualNumThreads, this.cpuInterThreads);
        } else {
            log.info("最终EP选择: {} (按设备数加载实例，支持每设备多实例)", this.selectedEP);
            log.info("加速模式线程配置: intraOp=4, interOp=2 (可按需调整)");
        }

        log.info("执行模式: PARALLEL (每个SessionOptions内设置)");
        log.info("===========================================");
    }

    /**
     * 仅在构造期选择/验证 EP，不绑定具体 deviceId。
     * 真正创建 Session 时会为每个设备创建独立 SessionOptions。
     */
    private SelectedEP selectExecutionProvider(Set<OrtProvider> availableProviders) {
        if (availableProviders == null || availableProviders.isEmpty()) {
            return SelectedEP.CPU;
        }

        Set<String> providerNames = availableProviders.stream()
            .map(Enum::name)
            .map(String::toLowerCase)
            .collect(Collectors.toSet());

        for (String prefRaw : onnxProperties.getEpPreference()) {
            String pref = prefRaw.trim().toUpperCase();
            switch (pref) {
                case "ASCEND" -> {
                    if (validateAscendAvailable(providerNames)) {
                        return SelectedEP.ASCEND;
                    }
                }
                case "CUDA" -> {
                    if (validateCudaAvailable(providerNames)) {
                        return SelectedEP.CUDA;
                    }
                }
                case "CPU" -> {
                    return SelectedEP.CPU;
                }
                default -> log.warn("未知EP配置: {}", prefRaw);
            }
        }
        return SelectedEP.CPU;
    }

    private boolean validateCudaAvailable(Set<String> providerNames) {
        boolean hasCuda = providerNames.stream().anyMatch(p -> p.contains("cuda"));
        if (!hasCuda) {
            return false;
        }
        // 进一步用临时 options 验证 addCUDA 不会直接抛异常（缺库/驱动等场景）
        try (OrtSession.SessionOptions so = new OrtSession.SessionOptions()) {
            so.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            applyCudaEP(so, 0);
            return true;
        } catch (Exception e) {
            log.warn("✗ CUDA EP验证失败，将回退/尝试其他EP: {}", e.getMessage());
            return false;
        }
    }

    private boolean validateAscendAvailable(Set<String> providerNames) {
        boolean hasAscend = providerNames.stream().anyMatch(provider ->
            provider.contains("acl") || provider.contains("ascend") || provider.contains("cann") || provider.contains("npu")
        );
        if (!hasAscend) {
            return false;
        }
        // 用临时 options 验证可加载 Ascend EP
        try (OrtSession.SessionOptions so = new OrtSession.SessionOptions()) {
            so.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            applyAscendEP(so, 0);
            return true;
        } catch (Exception e) {
            log.warn("✗ Ascend EP验证失败，将回退/尝试其他EP: {}", e.getMessage());
            return false;
        }
    }

    private void applyCudaEP(OrtSession.SessionOptions so, int deviceId) throws OrtException {
        so.addCUDA(deviceId);
        so.setMemoryPatternOptimization(true);
    }

    private void applyAscendEP(OrtSession.SessionOptions so, int deviceId) throws Exception {
        // 兼容不同 onnxruntime-ascend 版本的 SessionOptions 接口差异
        try {
            Method addEp = so.getClass().getMethod("addExecutionProvider", String.class);
            addEp.invoke(so, "ACLExecutionProvider");
            return;
        } catch (NoSuchMethodException ignore) {
            // try next
        }

        String[] candidates = new String[]{"addACL", "addAscend", "addNPU", "addCANN"};
        for (String methodName : candidates) {
            try {
                Method method = so.getClass().getMethod(methodName, int.class);
                method.invoke(so, deviceId);
                return;
            } catch (NoSuchMethodException ignore) {
                // try next
            }
        }
        throw new IllegalStateException("Ascend EP未找到可用的SessionOptions方法");
    }

    private OrtSession.SessionOptions buildSessionOptionsForDevice(int deviceId) throws OrtException {
        OrtSession.SessionOptions so = new OrtSession.SessionOptions();
        try {
            so.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            so.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.PARALLEL);

            if (selectedEP == SelectedEP.CPU) {
                so.setIntraOpNumThreads(this.actualNumThreads);
                so.setInterOpNumThreads(this.cpuInterThreads);
                return so;
            }

            // 加速模式：线程数通常由 EP 内部调度更合理，避免与业务线程池互相抢占
            so.setIntraOpNumThreads(4);
            so.setInterOpNumThreads(2);

            if (selectedEP == SelectedEP.CUDA) {
                applyCudaEP(so, deviceId);
            } else if (selectedEP == SelectedEP.ASCEND) {
                try {
                    applyAscendEP(so, deviceId);
                } catch (Exception e) {
                    try {
                        so.close();
                    } catch (Exception ignore) {
                    }
                    throw new OrtException("Ascend EP配置失败(deviceId=" + deviceId + "): " + e.getMessage());
                }
            }
            return so;
        } catch (OrtException e) {
            try {
                so.close();
            } catch (Exception ignore) {
            }
            throw e;
        } catch (Exception e) {
            try {
                so.close();
            } catch (Exception ignore) {
            }
            throw new OrtException("构建SessionOptions失败: " + e.getMessage());
        }
    }

//    private List<Integer> resolveInstanceDeviceIds() {
//        return switch (selectedEP) {
//            case CUDA -> detectCudaDeviceIds();
//            case ASCEND -> detectAscendDeviceIds();
//            case CPU -> List.of(-1);
//        };
//    }

//    private List<Integer> detectCudaDeviceIds() {
//        String visible = System.getenv("CUDA_VISIBLE_DEVICES");
//        if (visible != null && !visible.trim().isEmpty()) {
//            // CUDA_VISIBLE_DEVICES 会重映射 device index（进程内从 0..n-1）
//            int n = (int) java.util.Arrays.stream(visible.split(","))
//                .map(String::trim)
//                .filter(s -> !s.isEmpty())
//                .count();
//            if (n <= 0) {
//                return List.of(0);
//            }
//            log.info("检测到 CUDA_VISIBLE_DEVICES={}，将按进程可见设备数加载 {} 个实例", visible, n);
//            return rangeList(0, n);
//        }
//
//        int count = countByCommand(new String[]{"bash", "-lc", "nvidia-smi -L 2>/dev/null | grep -c '^GPU' || true"});
//        if (count > 0) {
//            log.info("检测到 nvidia-smi GPU 数量={}，将按设备数加载实例", count);
//            return rangeList(0, count);
//        }
//
//        // 回退：单实例
//        log.warn("未检测到 GPU 设备列表，将回退为单实例 CUDA");
//        return List.of(0);
//    }

//    private List<Integer> detectAscendDeviceIds() {
//        String visible = System.getenv("ASCEND_VISIBLE_DEVICES");
//        if (visible != null && !visible.trim().isEmpty()) {
//            int n = (int) java.util.Arrays.stream(visible.split(","))
//                .map(String::trim)
//                .filter(s -> !s.isEmpty())
//                .count();
//            if (n <= 0) {
//                return List.of(0);
//            }
//            log.info("检测到 ASCEND_VISIBLE_DEVICES={}，将按进程可见设备数加载 {} 个实例", visible, n);
//            return rangeList(0, n);
//        }
//
//        // 尝试从 /dev/davinciX 枚举（容器内通常也会映射这类设备节点）
//        File devDir = new File("/dev");
//        String[] devs = devDir.list((dir, name) -> name != null && name.matches("davinci\\d+"));
//        if (devs != null && devs.length > 0) {
//            List<Integer> ids = new ArrayList<>();
//            for (String n : devs) {
//                try {
//                    ids.add(Integer.parseInt(n.replace("davinci", "")));
//                } catch (Exception ignore) {
//                }
//            }
//            ids = ids.stream().distinct().sorted().toList();
//            if (!ids.isEmpty()) {
//                log.info("检测到 /dev/davinci* 设备：{}，将按设备数加载实例", ids);
//                return ids;
//            }
//        }
//
//        // 回退：单实例
//        log.warn("未检测到 Ascend 设备列表，将回退为单实例 Ascend");
//        return List.of(0);
//    }

//    private int countByCommand(String[] cmd) {
//        try {
//            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
//            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
//                String line = br.readLine();
//                p.waitFor();
//                if (line == null) return 0;
//                return Integer.parseInt(line.trim());
//            }
//        } catch (Exception e) {
//            return 0;
//        }
//    }

//    private List<Integer> rangeList(int startInclusive, int endExclusive) {
//        if (endExclusive <= startInclusive) return List.of();
//        List<Integer> ids = new ArrayList<>(endExclusive - startInclusive);
//        for (int i = startInclusive; i < endExclusive; i++) {
//            ids.add(i);
//        }
//        return ids;
//    }

    /**
     * 每设备加载的实例数（每卡n实例）。
     * 优先级：System property -> Env -> 反射读取 OnnxProperties(若存在) -> 默认1
     * <p>
     * 支持键：
     * - system property: onnx.instancesPerDevice 或 ONNX_INSTANCES_PER_DEVICE
     * - env: ONNX_INSTANCES_PER_DEVICE
     */
//    private int resolveInstancesPerDevice() {
//        Integer v = parsePositiveInt(System.getProperty("onnx.instancesPerDevice"));
//        if (v == null) v = parsePositiveInt(System.getProperty("ONNX_INSTANCES_PER_DEVICE"));
//        if (v == null) v = parsePositiveInt(System.getenv("ONNX_INSTANCES_PER_DEVICE"));
//
//        // 兼容：若 OnnxProperties 后续新增了该字段，不强依赖编译期getter
//        if (v == null) {
//            v = reflectPositiveIntGetter(onnxProperties, "getInstancesPerDevice");
//        }
//        if (v == null) {
//            v = reflectPositiveIntGetter(onnxProperties, "getInstancePerDevice");
//        }
//        if (v == null) {
//            v = reflectPositiveIntGetter(onnxProperties, "getNumInstancesPerDevice");
//        }
//        if (v == null) {
//            v = reflectPositiveIntGetter(onnxProperties, "getNumModelInstancesPerDevice");
//        }
//
//        int n = (v == null) ? 1 : v;
//        return Math.max(1, n);
//    }
//    private Integer parsePositiveInt(String s) {
//        if (s == null) return null;
//        try {
//            int v = Integer.parseInt(s.trim());
//            return v > 0 ? v : null;
//        } catch (Exception e) {
//            return null;
//        }
//    }
//
//    private Integer reflectPositiveIntGetter(Object obj, String methodName) {
//        if (obj == null) return null;
//        try {
//            var m = obj.getClass().getMethod(methodName);
//            Object r = m.invoke(obj);
//            if (r == null) return null;
//            if (r instanceof Number n) {
//                int v = n.intValue();
//                return v > 0 ? v : null;
//            }
//            return null;
//        } catch (Exception ignore) {
//            return null;
//        }
//    }

    /**
     * 加载模型到指定设备
     * @param modelPath 模型文件路径
     * @param modelVersion 模型版本号
     * @param deviceSpec 设备规格（逗号分隔的设备 ID 列表，如"0,1"表示在 GPU0 和 GPU1 上各部署一个实例）
     *                   如果为 null 或空字符串，则默认使用设备 0
     * @return 轮询返回第一个模型实例
     * @throws OrtException 加载失败时抛出
     */
    public OnnxModelSession loadModel(String modelPath, String modelVersion, String deviceSpec) throws OrtException {
        if (modelSessions.containsKey(modelVersion)) {
            int n = modelSessions.getOrDefault(modelVersion, List.of()).size();
            if (n > 0) {
                log.debug("模型已加载，轮询返回第{}个实例：{}",
                    (sessionRoundRobin.get(modelVersion).get() % n) + 1, modelVersion);
            }
            return getNextSession(modelVersion);
        }

        synchronized (modelSessions) {
            if (modelSessions.containsKey(modelVersion)) {
                return getNextSession(modelVersion);
            }

            // 解析设备 ID 列表：null 或空字符串时默认为设备 0
            List<Integer> deviceIds = parseDeviceIds(deviceSpec);

            if (deviceIds.isEmpty()) {
                // 如果没有指定设备或解析失败，默认使用设备 0
                deviceIds = resolveDefaultDeviceId();
            }

            int numInstances = deviceIds.size();
            log.info("开始加载 ONNX 模型的{}个实例：version={}, path={}, ep={}, devices={}",
                numInstances, modelVersion, modelPath, selectedEP, deviceIds);

            try {
                List<OnnxModelSession> sessions = new ArrayList<>();
                int instanceCounter = 0;

                // 每个设备加载 1 个实例
                for (int deviceId : deviceIds) {
                    instanceCounter++;
                    OrtSession session;
                    try (OrtSession.SessionOptions so = buildSessionOptionsForDevice(deviceId)) {
                        session = env.createSession(modelPath, so);
                    }

                    Map<String, NodeInfo> inputInfo = session.getInputInfo();
                    Map<String, NodeInfo> outputInfo = session.getOutputInfo();

                    String inputName = inputInfo.keySet().iterator().next();
                    String outputName = outputInfo.keySet().iterator().next();

                    TensorInfo inputTensorInfo = (TensorInfo) inputInfo.get(inputName).getInfo();
                    long[] inputShape = inputTensorInfo.getShape();

                    String instanceTag;
                    if (selectedEP == SelectedEP.CPU) {
                        instanceTag = "cpu" + instanceCounter;
                    } else {
                        instanceTag = "dev" + deviceId;
                    }

                    OnnxModelSession modelSession = new OnnxModelSession(
                        session,
                        modelVersion + "#" + instanceTag,
                        inputName,
                        outputName,
                        inputShape
                    );

                    sessions.add(modelSession);
                    log.info("模型实例{}加载成功：version={}, deviceId={}, inputShape={}",
                        instanceCounter, modelVersion, deviceId, inputShape);
                }

                modelSessions.put(modelVersion, sessions);
                sessionRoundRobin.put(modelVersion, new AtomicLong(0));

                log.info("模型加载完成：version={}, inputShape={}, 实例数={}",
                    modelVersion, sessions.get(0).getInputShape(), sessions.size());

                return getNextSession(modelVersion);
            } catch (Exception e) {
                log.error("模型加载失败：version={}, path={}, deviceSpec={}", modelVersion, modelPath, deviceSpec, e);
                throw e;
            }
        }
    }

    /**
     * 解析设备 ID 字符串
     * @param deviceSpec 设备规格字符串（逗号分隔，如"0,1"或"0, 1"）
     * @return 设备 ID 列表，如果为空或解析失败则返回空列表
     */
    private List<Integer> parseDeviceIds(String deviceSpec) {
        if (deviceSpec == null || deviceSpec.trim().isEmpty()) {
            return List.of();
        }

        try {
            List<Integer> deviceIds = java.util.Arrays.stream(deviceSpec.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Integer::parseInt)
                .toList();

            if (deviceIds.isEmpty()) {
                log.debug("设备规格字符串为空，将使用默认设备：{}", deviceSpec);
                return List.of();
            }

            log.info("解析设备规格：{} -> {}", deviceSpec, deviceIds);

            // 验证设备 ID 是否合法（仅在日志级别输出警告，不阻止加载）
            validateDeviceIds(deviceIds);

            return deviceIds;
        } catch (Exception e) {
            log.warn("解析设备 ID 失败：{}, error={}", deviceSpec, e.getMessage());
            return List.of();
        }
    }

    /**
     * 验证设备 ID 的合法性
     * @param deviceIds 设备 ID 列表
     */
    private void validateDeviceIds(List<Integer> deviceIds) {
        if (selectedEP == SelectedEP.CPU) {
            return;
        }

        for (Integer deviceId : deviceIds) {
            if (deviceId < 0) {
                log.warn("无效的设备 ID: {}, 将被忽略", deviceId);
                continue;
            }

            boolean isValid = switch (selectedEP) {
                case CUDA -> validateCudaDevice(deviceId);
                case ASCEND -> validateAscendDevice(deviceId);
                default -> true;
            };

            if (!isValid) {
                log.warn("设备 ID={} 在当前系统中可能不可用 (EP={})", deviceId, selectedEP);
            }
        }
    }

    /**
     * 验证 CUDA 设备是否存在
     */
    private boolean validateCudaDevice(int deviceId) {
        // 检查 CUDA_VISIBLE_DEVICES 环境变量
        String visible = System.getenv("CUDA_VISIBLE_DEVICES");
        if (visible != null && !visible.trim().isEmpty()) {
            List<Integer> visibleIds = java.util.Arrays.stream(visible.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Integer::parseInt)
                .toList();
            // CUDA_VISIBLE_DEVICES 会重映射设备 ID（进程内从 0..n-1）
            return deviceId >= 0 && deviceId < visibleIds.size();
        }

        // 尝试通过 nvidia-smi 检查
        try {
            Process p = new ProcessBuilder("bash", "-lc",
                "nvidia-smi -q -i " + deviceId + " 2>/dev/null | grep -c '^GPU' || true")
                .redirectErrorStream(true)
                .start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = br.readLine();
                p.waitFor();
                if (line != null && Integer.parseInt(line.trim()) > 0) {
                    return true;
                }
            }
        } catch (Exception e) {
            log.debug("验证 CUDA 设备 {} 失败：{}", deviceId, e.getMessage());
        }

        return false;
    }

    /**
     * 验证 Ascend 设备是否存在
     */
    private boolean validateAscendDevice(int deviceId) {
        // 检查 ASCEND_VISIBLE_DEVICES 环境变量
        String visible = System.getenv("ASCEND_VISIBLE_DEVICES");
        if (visible != null && !visible.trim().isEmpty()) {
            List<Integer> visibleIds = java.util.Arrays.stream(visible.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Integer::parseInt)
                .toList();
            return deviceId >= 0 && deviceId < visibleIds.size();
        }

        // 尝试检查 /dev/davinciX 设备节点
        File deviceNode = new File("/dev/davinci" + deviceId);
        if (deviceNode.exists()) {
            return true;
        }

        // 尝试列举所有 davinci 设备
        File devDir = new File("/dev");
        String[] devs = devDir.list((dir, name) -> name != null && name.matches("davinci\\d+"));
        if (devs != null) {
            for (String dev : devs) {
                try {
                    int id = Integer.parseInt(dev.replace("davinci", ""));
                    if (id == deviceId) {
                        return true;
                    }
                } catch (Exception ignore) {
                }
            }
        }

        return false;
    }

    /**
     * 解析默认设备 ID
     * @return 默认设备 ID 列表（仅包含设备 0）
     */
    private List<Integer> resolveDefaultDeviceId() {
        int defaultDeviceId = 0;
        log.info("未指定设备或使用默认设备：deviceId={}, EP={}", defaultDeviceId, selectedEP);
        return List.of(defaultDeviceId);
    }

    /**
     * 轮询获取下一个可用的模型实例
     * 支持多路视频共享同一模型时，按已加载实例数均衡分配
     */
    public OnnxModelSession getNextSession(String modelVersion) {
        List<OnnxModelSession> sessions = modelSessions.get(modelVersion);
        if (sessions == null || sessions.isEmpty()) {
            throw new RuntimeException("模型未加载: " + modelVersion);
        }

        AtomicLong counter = sessionRoundRobin.computeIfAbsent(modelVersion, k -> new AtomicLong(0));
        long index = counter.getAndIncrement() % sessions.size();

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
            log.info(" 模型的所有实例已卸载: {}", modelVersion);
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

    public void warmupModel(String modelVersion) {
        try {
            List<OnnxModelSession> sessions = modelSessions.get(modelVersion);
            if (sessions == null || sessions.isEmpty()) {
                log.warn("模型版本不存在，无法预热: {}", modelVersion);
                return;
            }

            log.info("开始并发预热模型实例: version={}, 实例数量={}", modelVersion, sessions.size());

            for (OnnxModelSession session : sessions) {
                // 每个线程创建自己的虚拟图像以避免资源竞争
                Mat dummyMat = new Mat(640, 640, opencv_core.CV_8UC3, new Scalar(0, 0, 0, 0));

                log.debug("执行预热推理: version={}, inputShape={}, sessionIdentifier={}",
                    session.getModelVersion(), session.getInputShape(), session.hashCode());

                try {
                    // 执行一次完整的推理流程（预处理 + 推理 + 后处理）
                    OnnxInferenceResult result = runInference(session, dummyMat, 0.25f, 0.45f);

                    log.info("预热推理成功: version={}, sessionIdentifier={}, 耗时={}ms (预处理={}ms, 推理={}ms, 后处理={}ms), 检测框={}",
                        session.getModelVersion(),
                        session.hashCode(),
                        result.getTotalMs(),
                        result.getPreprocessMs(),
                        result.getInferenceMs(),
                        result.getPostprocessMs(),
                        result.getBoxes().size());
                } catch (Exception e) {
                    log.error("预热推理失败: version={}, sessionIdentifier={}, error={}",
                        session.getModelVersion(), session.hashCode(), e.getMessage(), e);
                } finally {
                    // 在当前线程中释放虚拟图像
                    dummyMat.release();
                }
            }

            log.info("所有模型实例预热完成: version={}", modelVersion);

        } catch (Exception e) {
            log.warn("预热推理失败（不影响模型加载）: version={}, error={}",
                modelVersion, e.getMessage(), e);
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

        // 将输出shape信息传递给后处理上下文
        ctx.getMeta().put("outputShapes", getOutputShapes(modelSession.getSession()));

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
        if (totalMs > onnxProperties.getInferenceWarnThresholdMs()) {
            log.warn("[性能诊断] 推理耗时过长: total={}ms (预处理={}ms, 张量分配={}ms, 推理={}ms [{}], 后处理={}ms)",
                totalMs, preprocessMs, tensorAllocMs, inferenceMs, selectedEP, postprocessMs);
        } else {
            log.debug("推理耗时: total={}ms (预处理={}ms, 张量分配={}ms, 推理={}ms, 后处理={}ms)",
                totalMs, preprocessMs, tensorAllocMs, inferenceMs, postprocessMs);
        }

        inferenceResult.setPreprocessMs(preprocessMs);
        inferenceResult.setInferenceMs(inferenceMs);
        inferenceResult.setPostprocessMs(postprocessMs);
        inferenceResult.setTotalMs(totalMs);

        // 设置缩放信息
        // 注意：后处理器（AbstractYoloPostprocessor）已经把检测框从 letterbox/model 坐标
        // original 坐标系。这里不能再把 scaleRatio 反向写成 gain，
        // 否则下游如果按 scaleRatio 做坐标换算，会出现二次缩放。
        if (inferenceResult.getOriginalWidth() <= 0) {
            inferenceResult.setOriginalWidth(preprocessResult.getOriginalWidth());
        }
        if (inferenceResult.getOriginalHeight() <= 0) {
            inferenceResult.setOriginalHeight(preprocessResult.getOriginalHeight());
        }
        if (!(inferenceResult.getScaleRatio() > 0.0)) {
            float gain = preprocessResult.getGain();
            inferenceResult.setScaleRatio(gain > 1e-9f ? (1.0 / gain) : 1.0);
        }

        return inferenceResult;
    }

    /**
     * 获取模型输出的形状信息
     */
    private Map<String, long[]> getOutputShapes(OrtSession session) {
        try {
            Map<String, long[]> outputShapes = new HashMap<>();
            Map<String, ai.onnxruntime.NodeInfo> outputInfo = session.getOutputInfo();

            for (Map.Entry<String, ai.onnxruntime.NodeInfo> entry : outputInfo.entrySet()) {
                String outputName = entry.getKey();
                ai.onnxruntime.NodeInfo nodeInfo = entry.getValue();

                if (nodeInfo.getInfo() instanceof ai.onnxruntime.TensorInfo) {
                    ai.onnxruntime.TensorInfo tensorInfo = (ai.onnxruntime.TensorInfo) nodeInfo.getInfo();
                    long[] shape = tensorInfo.getShape();
                    outputShapes.put(outputName, shape);
                }
            }

            return outputShapes;
        } catch (Exception e) {
            log.warn("获取模型输出形状信息失败: {}", e.getMessage());
            return new HashMap<>();
        }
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

        log.info("ONNX资源清理完成");
    }
}
