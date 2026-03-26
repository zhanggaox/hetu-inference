package org.dromara.idp.plugin.impl;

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
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;

/**
 * 非法停车
 *
 * @author zhanggaoxue
 * @since 2026-03-01  15:49:05
 */
@Slf4j
@Component
public class IllegalParkingPlugin extends AiPlugin {

    private final IAlgorithmService algorithmService;
    private final MergeDrawResultService mergeDrawResultService;
    private final ICameraService cameraService;

    public IllegalParkingPlugin(IAlgorithmService algorithmService, MergeDrawResultService mergeDrawResultService, ICameraService cameraService) {
        super(algorithmService, mergeDrawResultService, cameraService);
        this.algorithmService = algorithmService;
        this.mergeDrawResultService = mergeDrawResultService;
        this.cameraService = cameraService;
    }

    @Override
    public String getName() {
        return "车辆违停检测";
    }

    @Override
    public String getCode() {
        return "illegal-parking-plugin";
    }

    @Override
    public String getVersion() {
        return "1.0.0";
    }

    @Override
    public ProcessingResult postProcessingHandle(String cameraId, Long taskId, AnalysisResultVo originalResult, ByteArrayInputStream bais, byte[] traceabilityImageBytes, Integer frameNumber) {
        ProcessingResult processingResult = new ProcessingResult();

        if (originalResult == null) {
            return processingResult;
        }

        // 根据原始结果中，筛选黄色禁停线、车辆两种标签，遍历查询车辆是否在警告线内，有重叠则保留该车辆信息
        Long yellowLineLabelId = 2028021759836549123L;
        Long vehicleLabelId = 1981000000010000302L;

        java.util.List<AnalysisResultVo.BBox> allBoxes = originalResult.getBoxes() == null ? new java.util.ArrayList<>() : originalResult.getBoxes();
        java.util.List<AnalysisResultVo.Polygon> allPolys = originalResult.getPolys() == null ? new java.util.ArrayList<>() : originalResult.getPolys();

        java.util.List<AnalysisResultVo.BBox> yellowLinesBoxes = new java.util.ArrayList<>();
        java.util.List<AnalysisResultVo.Polygon> yellowLinesPolys = new java.util.ArrayList<>();
        java.util.List<AnalysisResultVo.BBox> vehiclesBoxes = new java.util.ArrayList<>();
        java.util.List<AnalysisResultVo.Polygon> vehiclesPolys = new java.util.ArrayList<>();

        // 收集目标
        for (AnalysisResultVo.BBox box : allBoxes) {
            if (yellowLineLabelId.equals(box.getLabelId())) {
                yellowLinesBoxes.add(box);
            } else if (vehicleLabelId.equals(box.getLabelId())) {
                vehiclesBoxes.add(box);
            }
        }

        for (AnalysisResultVo.Polygon poly : allPolys) {
            if (yellowLineLabelId.equals(poly.getLabelId())) {
                yellowLinesPolys.add(poly);
            } else if (vehicleLabelId.equals(poly.getLabelId())) {
                vehiclesPolys.add(poly);
            }
        }

        java.util.List<AnalysisResultVo.BBox> finalBoxes = new java.util.ArrayList<>();
        java.util.List<AnalysisResultVo.Polygon> finalPolys = new java.util.ArrayList<>();

        boolean hasIllegalParking = false;

        // 检测重叠
        for (AnalysisResultVo.BBox vehicleBox : vehiclesBoxes) {
            boolean isOverlap = false;
            for (AnalysisResultVo.BBox lineBox : yellowLinesBoxes) {
                if (checkOverlap(vehicleBox, lineBox)) {
                    isOverlap = true;
                    break;
                }
            }
            if (!isOverlap) {
                for (AnalysisResultVo.Polygon linePoly : yellowLinesPolys) {
                    if (checkOverlap(vehicleBox, linePoly)) {
                        isOverlap = true;
                        break;
                    }
                }
            }
            if (isOverlap) {
                finalBoxes.add(vehicleBox);
                hasIllegalParking = true;
            }
        }

        for (AnalysisResultVo.Polygon vehiclePoly : vehiclesPolys) {
            boolean isOverlap = false;
            for (AnalysisResultVo.BBox lineBox : yellowLinesBoxes) {
                if (checkOverlap(lineBox, vehiclePoly)) {
                    isOverlap = true;
                    break;
                }
            }
            if (!isOverlap) {
                for (AnalysisResultVo.Polygon linePoly : yellowLinesPolys) {
                    if (checkOverlap(vehiclePoly, linePoly)) {
                        isOverlap = true;
                        break;
                    }
                }
            }
            if (isOverlap) {
                finalPolys.add(vehiclePoly);
                hasIllegalParking = true;
            }
        }

        originalResult.setBoxes(finalBoxes);
        originalResult.setPolys(finalPolys);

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

                // 只有检测出违章车辆才告警
                processingResult.setCallBack(hasIllegalParking);
                processingResult.setHasResult(true);
            } catch (Exception e) {
                log.error("图片处理异常", e);
                processingResult.setCallBack(false);
            }
        }

        return processingResult;
    }

    private boolean checkOverlap(AnalysisResultVo.BBox b1, AnalysisResultVo.BBox b2) {
        if (b1 == null || b2 == null) return false;
        if (b1.getX1() == null || b1.getY1() == null || b1.getX2() == null || b1.getY2() == null) return false;
        if (b2.getX1() == null || b2.getY1() == null || b2.getX2() == null || b2.getY2() == null) return false;

        java.awt.geom.Rectangle2D.Float r1 = new java.awt.geom.Rectangle2D.Float(b1.getX1(), b1.getY1(), b1.getX2() - b1.getX1(), b1.getY2() - b1.getY1());
        java.awt.geom.Rectangle2D.Float r2 = new java.awt.geom.Rectangle2D.Float(b2.getX1(), b2.getY1(), b2.getX2() - b2.getX1(), b2.getY2() - b2.getY1());
        return r1.intersects(r2);
    }

    private boolean checkOverlap(AnalysisResultVo.BBox b, AnalysisResultVo.Polygon p) {
        if (b == null || p == null || p.getPoints() == null || p.getPoints().isEmpty()) return false;
        if (b.getX1() == null || b.getY1() == null || b.getX2() == null || b.getY2() == null) return false;

        java.awt.geom.Rectangle2D.Float r = new java.awt.geom.Rectangle2D.Float(b.getX1(), b.getY1(), b.getX2() - b.getX1(), b.getY2() - b.getY1());
        java.awt.geom.Path2D.Float path = new java.awt.geom.Path2D.Float();

        boolean first = true;
        for (AnalysisResultVo.Point pt : p.getPoints()) {
            if (pt.getX() == null || pt.getY() == null) continue;
            if (first) {
                path.moveTo(pt.getX(), pt.getY());
                first = false;
            } else {
                path.lineTo(pt.getX(), pt.getY());
            }
        }
        if (first) return false; // No valid points
        path.closePath();
        return path.intersects(r);
    }

    private boolean checkOverlap(AnalysisResultVo.Polygon p1, AnalysisResultVo.Polygon p2) {
        if (p1 == null || p2 == null || p1.getPoints() == null || p2.getPoints() == null || p1.getPoints().isEmpty() || p2.getPoints().isEmpty()) return false;

        java.awt.geom.Path2D.Float path1 = new java.awt.geom.Path2D.Float();
        boolean first1 = true;
        for (AnalysisResultVo.Point pt : p1.getPoints()) {
            if (pt.getX() == null || pt.getY() == null) continue;
            if (first1) {
                path1.moveTo(pt.getX(), pt.getY());
                first1 = false;
            } else {
                path1.lineTo(pt.getX(), pt.getY());
            }
        }
        if (first1) return false;
        path1.closePath();

        java.awt.geom.Path2D.Float path2 = new java.awt.geom.Path2D.Float();
        boolean first2 = true;
        for (AnalysisResultVo.Point pt : p2.getPoints()) {
            if (pt.getX() == null || pt.getY() == null) continue;
            if (first2) {
                path2.moveTo(pt.getX(), pt.getY());
                first2 = false;
            } else {
                path2.lineTo(pt.getX(), pt.getY());
            }
        }
        if (first2) return false;
        path2.closePath();

        java.awt.geom.Area area1 = new java.awt.geom.Area(path1);
        java.awt.geom.Area area2 = new java.awt.geom.Area(path2);
        area1.intersect(area2);
        return !area1.isEmpty();
    }
}
