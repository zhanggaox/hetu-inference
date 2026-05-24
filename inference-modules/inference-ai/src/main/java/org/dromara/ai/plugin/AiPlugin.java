package org.dromara.ai.plugin;

import org.bytedeco.opencv.opencv_core.Mat;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.ProcessingResult;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.runtime.FrameBytes;
import org.dromara.ai.service.IAlgorithmService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.impl.MergeDrawResultService;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

/**
 * AiPlugin AI插件接口
 *
 * @author zhanggaoxue
 * @since 2025-11-24  15:50:21
 */
public abstract class AiPlugin {

    private final IAlgorithmService algorithmService;
    private final MergeDrawResultService mergeDrawResultService;
    private final ICameraService cameraService;

    protected AiPlugin(IAlgorithmService algorithmService, MergeDrawResultService mergeDrawResultService, ICameraService cameraService) {
        this.algorithmService = algorithmService;
        this.mergeDrawResultService = mergeDrawResultService;
        this.cameraService = cameraService;
    }

    abstract public String getName();

    abstract public String getCode();

    abstract public String getVersion();

    /**
     * 单场景推理及处理流程
     *
     * @param camera
     * @param taskId
     * @param frameBytes
     * @param scene
     * @param mat
     * @return
     */
    public AnalysisResultVo processImageForBytes(CameraVo camera, Long taskId, FrameBytes frameBytes, SceneVo scene, Mat mat) {
        return algorithmService.doProcessImageForPlugin(camera, taskId, frameBytes, mat, scene.getSceneId());
    }

    /**
     * 单帧推理完成后处理流程
     *
     * @param cameraId
     * @param taskId
     * @param originalResult
     * @param bais
     * @param traceabilityImageBytes
     * @param frameNumber
     * @return
     */
    public ProcessingResult postProcessingHandle(String cameraId, Long taskId, AnalysisResultVo originalResult, ByteArrayInputStream bais, byte[] traceabilityImageBytes, Integer frameNumber) {
        ProcessingResult processingResult = new ProcessingResult();

        // 先根据能力合并结果（Server -> Ability），确保 className 是能力名
        AnalysisResultVo mergedResult = mergeDrawResultService.mergeImageResultsByCapability(originalResult, cameraId);

        CameraVo camera = cameraService.getCameraById(cameraId);
        if (mergedResult != null && !mergedResult.getBoxes().isEmpty()) {
            try {
                BufferedImage image = ImageIO.read(bais);
                if (image == null) {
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
                    mergedResult,  // ← 使用合并后的结果
                    Boolean.TRUE.equals(camera.getIsPoly()),
                    Boolean.TRUE.equals(camera.getIsMask()),
                    true));

                processingResult.setAnalysisResult(mergedResult);  // ← 使用合并后的结果

                processingResult.setCallBack(true);
                processingResult.setHasResult(true);
            } catch (Exception e) {
                processingResult.setCallBack(false);
            }
        }

        return processingResult;
    }
}
