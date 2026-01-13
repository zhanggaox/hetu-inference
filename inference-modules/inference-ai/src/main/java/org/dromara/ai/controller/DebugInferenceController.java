package org.dromara.ai.controller;

import cn.hutool.core.io.FileUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.opencv_core.Mat;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.domain.vo.ServerVo;
import org.dromara.ai.onnx.OnnxInferenceEngine;
import org.dromara.ai.onnx.OnnxInferenceResult;
import org.dromara.ai.onnx.OnnxModelSession;
import org.dromara.ai.plugin.PluginManager;
import org.dromara.ai.runtime.FrameAggregator;
import org.dromara.ai.runtime.FrameBytes;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.ILabelService;
import org.dromara.ai.service.IModelVersionService;
import org.dromara.ai.service.ISceneService;
import org.dromara.ai.service.IServerService;
import org.dromara.ai.service.impl.MergeDrawResultService;
import org.dromara.ai.opencv.OpenCVDrawer;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.annotation.PostConstruct;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * CPU调试控制器 - 用于本地验证推理结果
 * 不涉及推流，专注于推理结果验证
 */
@Slf4j
@RestController
@RequestMapping("/debug/inference")
@RequiredArgsConstructor
public class DebugInferenceController {

    private final OnnxInferenceEngine onnxInferenceEngine;
    private final ICameraService cameraService;
    private final ISceneService sceneService;
    private final IModelVersionService modelVersionService;
    private final ILabelService labelService;
    private final IServerService serverService;
    private final MergeDrawResultService mergeDrawResultService;
    private final PluginManager pluginManager;
    private final ObjectMapper objectMapper;

    // 手动创建 FrameAggregator（不使用注入）
    private FrameAggregator frameAggregator;

    @PostConstruct
    public void init() {
        // 手动初始化 FrameAggregator
        this.frameAggregator = new FrameAggregator(
            sceneService,
            pluginManager,
            mergeDrawResultService,
            modelVersionService,
            labelService,
            serverService,
            onnxInferenceEngine
        );
        log.info("DebugInferenceController 初始化完成");
    }

    /**
     * 简单推理测试 - 直接使用ONNX引擎
     *
     * @param modelPath  模型路径（例如：/models/yolov8n.onnx）
     * @param conf       置信度阈值（默认0.25）
     * @param iou        IOU阈值（默认0.45）
     * @param saveResult 是否保存结果图片到本地
     * @return 推理结果JSON
     */
    @PostMapping("/simple")
    public Map<String, Object> simpleInference(
        @RequestParam("imagePath") String imagePath,
        @RequestParam("modelPath") String modelPath,
        @RequestParam(value = "conf", defaultValue = "0.45") float conf,
        @RequestParam(value = "iou", defaultValue = "0.45") float iou,
        @RequestParam(value = "saveResult", defaultValue = "true") boolean saveResult
    ) {
        Map<String, Object> result = new HashMap<>();
        long startTime = System.currentTimeMillis();

        try {
            log.info("=== 开始CPU推理调试 ===");
            log.info("模型路径: {}", modelPath);
            log.info("置信度阈值: {}", conf);
            log.info("IOU阈值: {}", iou);

            // 1. 读取图片
            File file = new File(imagePath);
            byte[] imageBytes = FileUtil.readBytes(file);
            Mat mat = OpenCVDrawer.jpegBytesToMat(imageBytes);
            log.info("图片尺寸: {}x{}", mat.cols(), mat.rows());

            // 2. 加载模型
            OnnxModelSession session = onnxInferenceEngine.loadModel(modelPath, "debug");
            log.info("模型加载成功");

            // 3. 执行推理
            OnnxInferenceResult onnxResult = onnxInferenceEngine.runInference(session, mat, conf, iou);
            log.info("推理完成，检测到 {} 个目标", onnxResult.getBoxes().size());

//            // 一级过滤: ModelVersion的conf阈值
//            AnalysisResultVo analysisResult = convertOnnxResultToAnalysisResult(
//                onnxResult, 1998298442034147329L, 1998662244812509185L, "19512058661277FFFFF",
//                String.valueOf(1998656294756077570L), "1",conf
//            );
//
//            // 二级过滤: Label的conf阈值
//            analysisResult = filterByLabelThreshold(analysisResult, 1998291564839399426L);
//
//            // 三级处理: 为每个Box补充Label和Server信息(用于直播绘制)
//            analysisResult = enrichBoxesWithLabelAndServer(analysisResult, 1998291564839399426L, "algae-detect-v1.0.0");

            // 4. 构建返回结果
            result.put("success", true);
            result.put("imageSize", Map.of(
                "width", onnxResult.getImageWidth(),
                "height", onnxResult.getImageHeight()
            ));
            result.put("timing", Map.of(
                "preprocessMs", onnxResult.getPreprocessMs(),
                "inferenceMs", onnxResult.getInferenceMs(),
                "postprocessMs", onnxResult.getPostprocessMs(),
                "totalMs", onnxResult.getTotalMs()
            ));
            result.put("boxCount", onnxResult.getBoxes().size());
            result.put("boxes", onnxResult.getBoxes());

            // 5. 保存结果图片（如果需要）
            if (saveResult && !onnxResult.getBoxes().isEmpty()) {
                String outputPath = saveResultImage(imageBytes, onnxResult);
                result.put("outputImagePath", outputPath);
                log.info("结果图片已保存: {}", outputPath);
            }

            long totalTime = System.currentTimeMillis() - startTime;
            result.put("totalProcessTimeMs", totalTime);
            log.info("=== CPU推理调试完成，总耗时: {}ms ===", totalTime);

        } catch (Exception e) {
            log.error("推理失败", e);
            result.put("success", false);
            result.put("error", e.getMessage());
        }

        return result;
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

        // 一级过滤: ModelVersion的conf阈值
        float modelConf = modelVersionConf != null ? modelVersionConf : 0.25f;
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
                    box.setRgb(server.getRgb());  // ← 使用业server的rgb绘制直播（归上API时）
                }
//                log.debug("标签富化: classId={}, labelName={}, serverName={}, rgb={}",
//                    classId, label.getClassName(), server.getName(), server.getRgb());
            }
        });

        return result;
    }

    /**
     * 完整流程测试 - 使用FrameAggregator
     *
     * @param file       上传的图片
     * @param cameraId   相机ID
     * @param sceneId    场景ID
     * @param saveResult 是否保存结果图片
     * @return 推理结果JSON
     */
    @PostMapping("/full")
    public Map<String, Object> fullInference(
        @RequestParam("file") MultipartFile file,
        @RequestParam("cameraId") String cameraId,
        @RequestParam("sceneId") Long sceneId,
        @RequestParam(value = "saveResult", defaultValue = "true") boolean saveResult
    ) {
        Map<String, Object> result = new HashMap<>();
        long startTime = System.currentTimeMillis();

        try {
            log.info("=== 开始完整流程调试 ===");
            log.info("相机ID: {}, 场景ID: {}", cameraId, sceneId);

            // 1. 读取相机和场景信息
            CameraVo camera = cameraService.getCameraById(cameraId);
            if (camera == null) {
                result.put("success", false);
                result.put("error", "相机不存在: " + cameraId);
                return result;
            }

            SceneVo scene = sceneService.queryById(sceneId);
            if (scene == null) {
                result.put("success", false);
                result.put("error", "场景不存在: " + sceneId);
                return result;
            }

            // 2. 读取图片
            byte[] imageBytes = file.getBytes();
            Mat mat = OpenCVDrawer.jpegBytesToMat(imageBytes);
            FrameBytes frame = new FrameBytes(1, imageBytes);
            frame.setMat(mat);

            log.info("图片尺寸: {}x{}", mat.cols(), mat.rows());

            // 3. 执行推理
            Long taskId = System.currentTimeMillis();
            AnalysisResultVo analysisResult = frameAggregator.processServiceScene(
                camera, taskId, frame, scene, mat);

            log.info("推理完成，检测到 {} 个框，{} 个多边形",
                analysisResult.getBoxes() != null ? analysisResult.getBoxes().size() : 0,
                analysisResult.getPolys() != null ? analysisResult.getPolys().size() : 0);

            // 4. 构建返回结果
            result.put("success", true);
            result.put("cameraId", analysisResult.getCameraId());
            result.put("traceId", analysisResult.getTraceId());
            result.put("frameId", analysisResult.getFrameId());
            result.put("imageSize", analysisResult.getImageSize());
            result.put("timing", analysisResult.getTiming());
            result.put("boxCount", analysisResult.getBoxes() != null ? analysisResult.getBoxes().size() : 0);
            result.put("polyCount", analysisResult.getPolys() != null ? analysisResult.getPolys().size() : 0);
            result.put("boxes", analysisResult.getBoxes());
            result.put("polys", analysisResult.getPolys());
            result.put("maskArea", analysisResult.getMaskArea());

            // 5. 打印详细结果（方便调试）
            log.info("推理结果详情:");
            log.info("  - TraceId: {}", analysisResult.getTraceId());
            log.info("  - FrameId: {}", analysisResult.getFrameId());
            if (analysisResult.getBoxes() != null) {
                analysisResult.getBoxes().forEach(box -> {
                    log.info("  - Box: classId={}, className={}, conf={}, bbox=[{}, {}, {}, {}]",
                        box.getClassId(), box.getClassName(), box.getConfidence(),
                        box.getX1(), box.getY1(), box.getX2(), box.getY2());
                });
            }

            // 6. 保存结果图片（如果需要）
            if (saveResult && analysisResult.getBoxes() != null && !analysisResult.getBoxes().isEmpty()) {
                String outputPath = saveResultImageFromAnalysis(imageBytes, analysisResult);
                result.put("outputImagePath", outputPath);
                log.info("结果图片已保存: {}", outputPath);
            }

            long totalTime = System.currentTimeMillis() - startTime;
            result.put("totalProcessTimeMs", totalTime);
            log.info("=== 完整流程调试完成，总耗时: {}ms ===", totalTime);

        } catch (Exception e) {
            log.error("推理失败", e);
            result.put("success", false);
            result.put("error", e.getMessage());
            result.put("stackTrace", e.getStackTrace());
        }

        return result;
    }

    /**
     * 保存推理结果图片（ONNX原始结果）
     */
    private String saveResultImage(byte[] originalImageBytes, AnalysisResultVo onnxResult) throws Exception {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(originalImageBytes));
        Graphics2D g2d = image.createGraphics();
        g2d.setStroke(new BasicStroke(2));

        // 绘制检测框
        onnxResult.getBoxes().forEach(box -> {
            g2d.setColor(Color.RED);
            int x = Math.round(box.getX1());
            int y = Math.round(box.getY1());
            int w = Math.round(box.getX2() - box.getX1());
            int h = Math.round(box.getY2() - box.getY1());
            g2d.drawRect(x, y, w, h);

            // 绘制标签
            String label = String.format("%s: %.2f", box.getClassName(), box.getConfidence());
            g2d.setColor(Color.YELLOW);
            g2d.setFont(new Font("Arial", Font.BOLD, 12));
            g2d.drawString(label, x, y - 5);
        });

        g2d.dispose();

        // 保存到临时目录
        String outputDir ="F:\\testaictrl\\image\\inference_debug";
        new File(outputDir).mkdirs();
        String outputPath = outputDir + File.separator + "result_" + System.currentTimeMillis() + ".jpg";
        ImageIO.write(image, "jpg", new File(outputPath));

        return outputPath;
    }

    private String saveResultImage(byte[] originalImageBytes, OnnxInferenceResult onnxResult) throws Exception {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(originalImageBytes));
        Graphics2D g2d = image.createGraphics();
        g2d.setStroke(new BasicStroke(2));

        // 绘制检测框
        onnxResult.getBoxes().forEach(box -> {
            g2d.setColor(Color.RED);
            int x = Math.round(box.getX1());
            int y = Math.round(box.getY1());
            int w = Math.round(box.getX2() - box.getX1());
            int h = Math.round(box.getY2() - box.getY1());
            g2d.drawRect(x, y, w, h);

            // 绘制标签
            String label = String.format("%s: %.2f", box.getClassId(), box.getConfidence());
            g2d.setColor(Color.YELLOW);
            g2d.setFont(new Font("Arial", Font.BOLD, 12));
            g2d.drawString(label, x, y - 5);
        });

        g2d.dispose();

        // 保存到临时目录
        String outputDir ="F:\\testaictrl\\image\\inference_debug";
        new File(outputDir).mkdirs();
        String outputPath = outputDir + File.separator + "result_" + System.currentTimeMillis() + ".jpg";
        ImageIO.write(image, "jpg", new File(outputPath));

        return outputPath;
    }

    /**
     * 保存推理结果图片（AnalysisResultVo）
     */
    private String saveResultImageFromAnalysis(byte[] originalImageBytes, AnalysisResultVo analysisResult) throws Exception {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(originalImageBytes));
        Graphics2D g2d = image.createGraphics();
        g2d.setStroke(new BasicStroke(2));

        // 绘制检测框
        if (analysisResult.getBoxes() != null) {
            analysisResult.getBoxes().forEach(box -> {
                g2d.setColor(Color.RED);
                int x = Math.round(box.getX1());
                int y = Math.round(box.getY1());
                int w = Math.round(box.getX2() - box.getX1());
                int h = Math.round(box.getY2() - box.getY1());
                g2d.drawRect(x, y, w, h);

                // 绘制标签
                String label = String.format("%s(ID:%d): %.2f",
                    box.getClassName() != null ? box.getServerName() : "Unknown",
                    box.getClassId(),
                    box.getConfidence());
                g2d.setColor(Color.YELLOW);
                g2d.setFont(new Font("Arial", Font.BOLD, 12));
                g2d.drawString(label, x, y - 5);
            });
        }

        // 绘制多边形
        if (analysisResult.getPolys() != null) {
            analysisResult.getPolys().forEach(poly -> {
                g2d.setColor(Color.GREEN);
                if (poly.getPoints() != null && poly.getPoints().size() > 1) {
                    for (int i = 0; i < poly.getPoints().size() - 1; i++) {
                        AnalysisResultVo.Point p1 = poly.getPoints().get(i);
                        AnalysisResultVo.Point p2 = poly.getPoints().get(i + 1);
                        g2d.drawLine(Math.round(p1.getX()), Math.round(p1.getY()),
                                    Math.round(p2.getX()), Math.round(p2.getY()));
                    }
                    // 连接最后一个点和第一个点
                    if (poly.getPoints().size() > 2) {
                        AnalysisResultVo.Point first = poly.getPoints().get(0);
                        AnalysisResultVo.Point last = poly.getPoints().get(poly.getPoints().size() - 1);
                        g2d.drawLine(Math.round(last.getX()), Math.round(last.getY()),
                                    Math.round(first.getX()), Math.round(first.getY()));
                    }
                }
            });
        }

        g2d.dispose();

        // 保存到临时目录
        String outputDir = System.getProperty("user.home") + File.separator + "inference_debug";
//        new File(outputDir).mkdirs();
        String outputPath = outputDir + File.separator + "result_" + System.currentTimeMillis() + ".jpg";
//        ImageIO.write(image, "jpg", new File(outputPath));

        return outputPath;
    }
//
//    /**
//     * 获取ONNX引擎状态
//     */
//    @GetMapping("/status")
//    public Map<String, Object> getStatus() {
//        Map<String, Object> status = new HashMap<>();
//        status.put("cudaAvailable", onnxInferenceEngine.isCudaAvailable());
//        status.put("deviceInfo", onnxInferenceEngine.isCudaAvailable() ? "CUDA" : "CPU");
//        status.put("timestamp", System.currentTimeMillis());
//        return status;
//    }
}
