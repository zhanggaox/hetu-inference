package org.dromara.idp.plugin.impl;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.ProcessingResult;
import org.dromara.ai.plugin.AiPlugin;
import org.dromara.ai.service.IAlgorithmService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.impl.MergeDrawResultService;
import org.dromara.idp.domain.vo.PluginIdpVo;
import org.dromara.idp.service.IPluginIdpService;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.awt.*;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 人员入侵检测插件实现
 */
@Slf4j
@Component
public class IntrusionDetectionPlugin extends AiPlugin {

    private final IPluginIdpService pluginIdpService;
    private final IAlgorithmService algorithmService;
    private final MergeDrawResultService mergeDrawResultService;
    private final ICameraService cameraService;

    @Lazy
    public IntrusionDetectionPlugin(IPluginIdpService pluginIdpService, IAlgorithmService algorithmService, MergeDrawResultService mergeDrawResultService, ICameraService cameraService) {
        super(algorithmService, mergeDrawResultService, cameraService);
        this.pluginIdpService = pluginIdpService;
        this.algorithmService = algorithmService;
        this.mergeDrawResultService = mergeDrawResultService;
        this.cameraService = cameraService;
    }

    @Override
    public String getName() {
        return "人员入侵检测";
    }

    @Override
    public String getCode() {
        return "intrusion-detection-plugin";
    }

    @Override
    public String getVersion() {
        return "1.0.1";
    }

    @Override
    public ProcessingResult postProcessingHandle(String cameraId, Long taskId, AnalysisResultVo originalResult, ByteArrayInputStream bais, byte[] traceabilityImageBytes, Integer frameNumber) {
        ProcessingResult processingResult = new ProcessingResult();

        if (originalResult == null) {
            return processingResult;
        }

        log.info("处理人员入侵检测任务: cameraId={}, taskId={}", cameraId, taskId);

        // 获取该摄像头配置的围栏信息 todo 如果没有配置围栏信息，则认为整个画布都为有效区域
//        List<PluginIdpVo> fenceList = pluginIdpService.selectByCameraId(cameraId); todo 演示使用，临时注释
        List<PluginIdpVo> fenceList = pluginIdpService.selectVoList();

        // 判断bbox是否在围栏内
        List<AnalysisResultVo.BBox> intrusionBoxes = new ArrayList<>();
        boolean hasIntrusion = false;

        if (originalResult.getBoxes() != null && !originalResult.getBoxes().isEmpty()) {
            int originalWidth = originalResult.getOriginalWidth();
            int originalHeight = originalResult.getOriginalHeight();

            // 围栏信息固定采样640*360，需要根据原始图分辨率等比缩放
            for (AnalysisResultVo.BBox box : originalResult.getBoxes()) {
                // 将bbox坐标从原始分辨率缩放到640*360的参考系中进行比较
                if (isIntrusionScaled(box, fenceList, originalWidth, originalHeight)) {
                    intrusionBoxes.add(box);
                    hasIntrusion = true;
                }
            }
        }

        log.info("人员入侵检测完成: 检测到{}个闯入围栏目标", intrusionBoxes.size());

        // 只保留闯入围栏的bbox
        originalResult.setBoxes(intrusionBoxes);
        originalResult.setPolys(new ArrayList<>());

        // 根据能力合并结果（Server -> Ability）
        AnalysisResultVo analysisResult = mergeDrawResultService.mergeImageResultsByCapability(originalResult, cameraId);
        CameraVo camera = cameraService.getCameraById(cameraId);
        if (analysisResult != null && !analysisResult.getBoxes().isEmpty()) {
            try {
                java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(bais);
                if (image == null) {
                    log.warn("无法解析图片: taskId={}, frame={}", taskId, frameNumber);
                    return processingResult;
                }

                processingResult.setImage(image);

                // 读取溯源图片
                if (traceabilityImageBytes != null && traceabilityImageBytes.length > 0) {
                    processingResult.setTraceabilityImage(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(traceabilityImageBytes)));
                }

                // 根据能力绘制图，并按照场景 ID 和能力名称绘制标签，包含多边形和掩码
                processingResult.setProcessedImage(mergeDrawResultService.drawBounding(
                    processingResult.getImage(),
                    analysisResult,
                    Boolean.TRUE.equals(camera.getIsPoly()),
                    Boolean.TRUE.equals(camera.getIsMask()),
                    true));

                processingResult.setAnalysisResult(analysisResult);

                // 只有检测出入侵人员才告警
                processingResult.setCallBack(hasIntrusion);
                processingResult.setHasResult(true);
            } catch (Exception e) {
                log.error("图片处理异常", e);
                processingResult.setCallBack(false);
            }
        }

        return processingResult;
    }

    /**
     * 判断bbox是否在围栏内（考虑坐标系缩放）
     *
     * @param box            检测框（原始分辨率）
     * @param fenceList      围栏列表（640*360分辨率）
     * @param originalWidth  原始图像宽度
     * @param originalHeight 原始图像高度
     * @return 是否闯入
     */
    private boolean isIntrusionScaled(AnalysisResultVo.BBox box, List<PluginIdpVo> fenceList, int originalWidth, int originalHeight) {
        // 如果没有配置围栏信息，则认为所有区域都为有效区域
        if (fenceList == null || fenceList.isEmpty()) {
            return true;
        }

        // 将bbox坐标从原始分辨率缩放到640*360的参考系中
        float scaleW = 640.0f / originalWidth;
        float scaleH = 360.0f / originalHeight;

        // 计算缩放后的bbox中心点
        float centerX = ((box.getX1() + box.getX2()) / 2) * scaleW;
        float centerY = ((box.getY1() + box.getY2()) / 2) * scaleH;

        // 检查中心点是否在任何一个围栏内（围栏已在640*360坐标系中）
        for (PluginIdpVo fence : fenceList) {
            if (isPointInPolygon(centerX, centerY, fence.getFenceInfo())) {
                return true;
            }
        }

        return false;
    }

    /**
     * 围栏点信息
     */
    @Data
    public static class FencePoint {
        private int x;
        private int y;
    }

    /**
     * 判断点是否在多边形内
     *
     * @param x         点的x坐标
     * @param y         点的y坐标
     * @param fenceInfo 围栏信息（点列表）
     * @return 是否在多边形内
     */
    private boolean isPointInPolygon(float x, float y, List<FencePoint> fenceInfo) {
        try {
            if (fenceInfo.size() < 3) {
                return false;
            }

            List<Point> polygon = new ArrayList<>();
            for (FencePoint fencePoint : fenceInfo) {
                polygon.add(new Point(fencePoint.getX(), fencePoint.getY()));
            }

            return isPointInPolygonFloat(x, y, polygon);
        } catch (Exception e) {
            log.error("解析围栏信息失败", e);
            return false;
        }
    }

    /**
     * 判断点是否在多边形内（射线法）
     *
     * @param x       点的x坐标
     * @param y       点的y坐标
     * @param polygon 多边形顶点列表
     * @return 是否在多边形内
     */
    private boolean isPointInPolygonFloat(float x, float y, List<Point> polygon) {
        int n = polygon.size();
        boolean inside = false;

        Point p1 = polygon.get(0);
        for (int i = 1; i <= n; i++) {
            Point p2 = polygon.get(i % n);
            if (y > Math.min(p1.y, p2.y)) {
                if (y <= Math.max(p1.y, p2.y)) {
                    if (x <= Math.max(p1.x, p2.x)) {
                        double xIntersection = (y - p1.y) * (p2.x - p1.x) / (p2.y - p1.y) + p1.x;
                        if (p1.x == p2.x || x <= xIntersection) {
                            inside = !inside;
                        }
                    }
                }
            }
            p1 = p2;
        }

        return inside;
    }
}
