package org.dromara.idp.plugin.impl;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.CyanobacteriaResultVO;
import org.dromara.ai.domain.vo.ResultCallBackVo;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.plugin.AiPlugin;
import org.dromara.ai.service.IAlgorithmService;
import org.dromara.ai.service.ISceneService;
import org.dromara.ai.service.impl.MergeDrawResultService;
import org.dromara.idp.domain.vo.PluginIdpVo;
import org.dromara.idp.service.IPluginIdpService;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * 人员入侵检测插件实现
 */
@Slf4j
@Component
public class IntrusionDetectionPlugin implements AiPlugin {

    private final IPluginIdpService pluginIdpService;
    private final ISceneService sceneService;
    private final MergeDrawResultService mergeDrawResultService;
    private final IAlgorithmService algorithmService;

    @Lazy
    public IntrusionDetectionPlugin(IPluginIdpService pluginIdpService, ISceneService sceneService, MergeDrawResultService mergeDrawResultService, IAlgorithmService algorithmService) {
        this.pluginIdpService = pluginIdpService;
        this.sceneService = sceneService;
        this.mergeDrawResultService = mergeDrawResultService;
        this.algorithmService = algorithmService;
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
        return "1.0.0";
    }

    public AnalysisResultVo processImageForBytes(CameraVo camera, Long taskId, String frameIndex, byte[] jpegBytes, SceneVo scene) {
        log.info("处理人员入侵检测任务: cameraId={}, traceId={}", camera.getCameraId(), taskId);
        // 获取该摄像头配置的围栏信息
        List<PluginIdpVo> fenceList = pluginIdpService.selectByCameraId(camera.getCameraId());
        if (fenceList == null || fenceList.isEmpty()) {
            log.warn("未配置围栏信息: cameraId={}", camera.getCameraId());
            // 返回空结果
            AnalysisResultVo emptyResult = new AnalysisResultVo();
            emptyResult.setTraceId(String.valueOf(taskId));
            emptyResult.setFrameId(frameIndex);
            return emptyResult;
        }

        AnalysisResultVo originalResult = algorithmService.doProcessImageForPlugin(camera, taskId, frameIndex, jpegBytes, scene.getSceneId());

        // 判断bbox是否在围栏内
        List<AnalysisResultVo.BBox> intrusionBoxes = new ArrayList<>();

        if (originalResult.getBoxes() != null && !originalResult.getBoxes().isEmpty()) {
            for (AnalysisResultVo.BBox box : originalResult.getBoxes()) {
                // 检查每个bbox是否在任何一个围栏内
                if (isIntrusion(box, fenceList)) {
                    intrusionBoxes.add(box);
                }
            }
        }

        // 构建返回结果，只包含闯入围栏的bbox
        AnalysisResultVo result = new AnalysisResultVo();
        result.setTraceId(originalResult.getTraceId());
        result.setFrameId(originalResult.getFrameId());
        result.setCameraId(originalResult.getCameraId());
        result.setBoxes(intrusionBoxes);
        result.setPolys(new ArrayList<>()); // 空多边形
        result.setImageSize(originalResult.getImageSize());
        result.setTiming(originalResult.getTiming());

        log.info("人员入侵检测完成: 检测到{}个闯入围栏目标", intrusionBoxes.size());

        return result;
    }

    /**
     * 判断bbox是否在围栏内
     *
     * @param box       检测框
     * @param fenceList 围栏列表
     * @return 是否闯入
     */
    private boolean isIntrusion(AnalysisResultVo.BBox box, List<PluginIdpVo> fenceList) {
        // 计算bbox的中心点
        float centerX = (box.getX1() + box.getX2()) / 2;
        float centerY = (box.getY1() + box.getY2()) / 2;

        // 检查中心点是否在任何一个围栏内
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
