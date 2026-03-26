package org.dromara.cyanobacteria.plugin.impl;

import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.ProcessingResult;
import org.dromara.ai.plugin.AiPlugin;
import org.dromara.ai.service.IAlgorithmService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.impl.MergeDrawResultService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

@Slf4j
@Component
public class CyanobacteriaPlugin extends AiPlugin {

    private final MergeDrawResultService mergeDrawResultService;
    private final ICameraService cameraService;
    private final IAlgorithmService algorithmService;

    @Value("${plugin.cyanobacteria.mask-ratio-threshold:0.15}")
    private double threshold;

    @Lazy
    public CyanobacteriaPlugin(MergeDrawResultService mergeDrawResultService, ICameraService cameraService, IAlgorithmService algorithmService) {
        super(algorithmService, mergeDrawResultService, cameraService);
        this.mergeDrawResultService = mergeDrawResultService;
        this.cameraService = cameraService;
        this.algorithmService = algorithmService;
    }

    @Override
    public String getName() {
        return "苏州东山蓝藻插件";
    }

    @Override
    public String getCode() {
        return "szds-blue-algo-plugin";
    }

    @Override
    public String getVersion() {
        return "1.0.0";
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
                    false));

                processingResult.setAnalysisResult(analysisResult);

                // 设置回调标志，总占比达到阈值则为true
                processingResult.setCallBack(analysisResult.getMaskArea().getOverallRatio() >= threshold);
                processingResult.setHasResult(true);
            } catch (Exception e) {
                processingResult.setCallBack(false);
            }
        }

        return processingResult;
    }
}
