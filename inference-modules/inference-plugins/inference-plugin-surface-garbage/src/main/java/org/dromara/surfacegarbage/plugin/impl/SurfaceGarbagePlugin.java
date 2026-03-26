package org.dromara.surfacegarbage.plugin.impl;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.opencv_core.Mat;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.ProcessingResult;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.plugin.AiPlugin;
import org.dromara.ai.runtime.FrameBytes;
import org.dromara.ai.service.IAlgorithmService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.impl.MergeDrawResultService;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class SurfaceGarbagePlugin extends AiPlugin {

    private final MergeDrawResultService mergeDrawResultService;
    private final ICameraService cameraService;
    private final IAlgorithmService algorithmService;

    @Lazy
    public SurfaceGarbagePlugin(MergeDrawResultService mergeDrawResultService, ICameraService cameraService, IAlgorithmService algorithmService) {
        super(algorithmService, mergeDrawResultService, cameraService);
        this.mergeDrawResultService = mergeDrawResultService;
        this.cameraService = cameraService;
        this.algorithmService = algorithmService;
    }

    @Override
    public String getName() {
        return "通榆河水草插件";
    }

    @Override
    public String getCode() {
        return "tyh-surface-garbage-plugin";
    }

    @Override
    public String getVersion() {
        return "1.0.0";
    }

    @Override
    public AnalysisResultVo processImageForBytes(CameraVo camera, Long taskId, FrameBytes frameBytes, SceneVo scene, Mat mat) {

        AnalysisResultVo analysisResultVo = super.processImageForBytes(camera, taskId, frameBytes, scene, mat);

        // 按照BBox计算框的总面积占比及每类面积占比 填入AnalysisResultVo.maskArea
        calculateAndSetAreaRatios(analysisResultVo);

        return analysisResultVo;
    }

    /**
     * 计算BBox的面积占比并设置到AnalysisResultVo中
     */
    private void calculateAndSetAreaRatios(AnalysisResultVo analysisResultVo) {
        List<AnalysisResultVo.BBox> boxes = analysisResultVo.getBoxes();
        AnalysisResultVo.ImageSize imageSize = analysisResultVo.getImageSize();

        if (boxes == null || boxes.isEmpty() || imageSize == null) {
            // 如果没有检测框或图像尺寸为空，则设置空的maskArea
            AnalysisResultVo.MaskAreaInfo maskAreaInfo = new AnalysisResultVo.MaskAreaInfo();
            maskAreaInfo.setOverallRatio(0.0f);
            maskAreaInfo.setPerClassRatios(new ArrayList<>());
            maskAreaInfo.setPerInstanceRatios(new ArrayList<>());
            analysisResultVo.setMaskArea(maskAreaInfo);
            return;
        }

        int imageWidth = imageSize.getWidth();
        int imageHeight = imageSize.getHeight();
        int totalImageArea = imageWidth * imageHeight;

        if (totalImageArea <= 0) {
            // 如果图像面积无效，则设置空的maskArea
            AnalysisResultVo.MaskAreaInfo maskAreaInfo = new AnalysisResultVo.MaskAreaInfo();
            maskAreaInfo.setOverallRatio(0.0f);
            maskAreaInfo.setPerClassRatios(new ArrayList<>());
            maskAreaInfo.setPerInstanceRatios(new ArrayList<>());
            analysisResultVo.setMaskArea(maskAreaInfo);
            return;
        }

        // 存储每个类别的面积总和
        Map<String, Double> classAreas = new HashMap<>();
        List<Float> perInstanceRatios = new ArrayList<>();
        double totalDetectedArea = 0.0;

        // 计算每个BBox的面积和占比
        for (AnalysisResultVo.BBox box : boxes) {
            // 计算单个BBox的面积
            double boxWidth = Math.abs(box.getX2() - box.getX1());
            double boxHeight = Math.abs(box.getY2() - box.getY1());
            double boxArea = boxWidth * boxHeight;

            // 计算该BBox占图像总面积的比例
            float instanceRatio = (float) (boxArea / totalImageArea);
            perInstanceRatios.add(instanceRatio);

            // 累加到总体检测面积
            totalDetectedArea += boxArea;

            // 按类别累加面积
            String className = box.getClassName();
            if (className != null) {
                classAreas.put(className, classAreas.getOrDefault(className, 0.0) + boxArea);
            }
        }

        // 创建MaskAreaInfo对象
        AnalysisResultVo.MaskAreaInfo maskAreaInfo = new AnalysisResultVo.MaskAreaInfo();

        // 计算总体占比
        float overallRatio = (float) (totalDetectedArea / totalImageArea);
        maskAreaInfo.setOverallRatio(overallRatio);

        // 计算每类占比
        List<AnalysisResultVo.PerClassRatios> perClassRatiosList = new ArrayList<>();
        for (Map.Entry<String, Double> entry : classAreas.entrySet()) {
            String className = entry.getKey();
            Double classTotalArea = entry.getValue();

            AnalysisResultVo.PerClassRatios perClassRatio = new AnalysisResultVo.PerClassRatios();
            perClassRatio.setClassName(className);
            perClassRatio.setRatio(classTotalArea / totalImageArea);

            // 尝试从第一个具有相同类名的BBox获取其他属性
            for (AnalysisResultVo.BBox box : boxes) {
                if (className.equals(box.getClassName())) {
                    perClassRatio.setClassId(box.getClassId());
                    perClassRatio.setSceneId(box.getSceneId());
                    perClassRatio.setLabelId(box.getLabelId());
                    perClassRatio.setServerId(box.getServerId());
                    perClassRatio.setServerName(box.getServerName());
                    perClassRatio.setRgb(box.getRgb());
                    perClassRatio.setModelVersionId(box.getModelVersionId());
                    break;
                }
            }

            perClassRatiosList.add(perClassRatio);
        }

        maskAreaInfo.setPerClassRatios(perClassRatiosList);
        maskAreaInfo.setPerInstanceRatios(perInstanceRatios);

        analysisResultVo.setMaskArea(maskAreaInfo);
    }

    @Override
    public ProcessingResult postProcessingHandle(String cameraId, Long taskId, AnalysisResultVo originalResult, ByteArrayInputStream bais, byte[] traceabilityImageBytes, Integer frameNumber) {
        ProcessingResult processingResult = new ProcessingResult();
        // 根据能力合并结果（Server -> Ability）
        AnalysisResultVo analysisResult = mergeDrawResultService.mergeImageResultsByCapability(originalResult, cameraId);
        CameraVo camera = cameraService.getCameraById(cameraId);
        if (analysisResult != null && !analysisResult.getBoxes().isEmpty()) {
            try {
                BufferedImage image = ImageIO.read(bais);
                if (image == null) {
                    log.warn("无法解析图片: taskId={}, frame={}", taskId, frameNumber);
                    return processingResult;
                }

                processingResult.setImage(image);

                // 读取溯源图片
                if (traceabilityImageBytes != null && traceabilityImageBytes.length > 0) {
                    processingResult.setTraceabilityImage(ImageIO.read(new ByteArrayInputStream(traceabilityImageBytes)));
                }

                // 根据能力绘制图，并按照场景 ID 和能力名称绘制标签，包含多边形和掩码
                processingResult.setProcessedImage(mergeDrawResultService.drawBounding(
                    processingResult.getImage(),
                    analysisResult,
                    true,
                    true,
                    true));

                processingResult.setAnalysisResult(analysisResult);

                // 设置回调标志，总占比达到15%阈值则为true
                processingResult.setCallBack(analysisResult.getMaskArea().getOverallRatio() >= 0.15);
                processingResult.setHasResult(true);
            } catch (Exception e) {
                processingResult.setCallBack(false);
            }
        }

        return processingResult;
    }
}
