package org.dromara.ai.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.vo.AbilityVo;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.SceneAbilityVo;
import org.dromara.ai.domain.vo.ServerVo;
import org.dromara.ai.enumeration.AbilityStatus;
import org.dromara.ai.enumeration.ServerType;
import org.dromara.ai.service.IAbilityService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.ISceneService;
import org.dromara.ai.service.IServerService;
import org.dromara.ai.util.FontUtils;
import org.dromara.common.core.utils.StringUtils;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * AI识别结果合并服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MergeDrawResultService {

    private final IServerService serverService;
    private final ICameraService cameraService;
    private final IAbilityService abilityService;
    private final ISceneService sceneService;

    /**
     * 合并图像结果 - 根据能力合并
     */
    public AnalysisResultVo mergeImageResultsByCapability(AnalysisResultVo resp, String cameraId) {
        // 获取摄像头关联的场景ID列表
        List<Long> sceneIds = cameraService.getSceneIdsByCameraId(cameraId);

        // 获取所有相关能力ID
        Set<Long> abilityIds = new HashSet<>();
        Map<Long, List<Long>> abilityToServersMap = new HashMap<>(); // abilityId -> serverIds
        Map<Long, Set<Long>> serverToAbilitiesMap = new HashMap<>(); // serverId -> abilityIds (用于检查唯一性)

        for (Long sceneId : sceneIds) {
            List<SceneAbilityVo> sceneAbilities = sceneService.selectSceneAbilityListBySceneId(sceneId);
            for (SceneAbilityVo sceneAbility : sceneAbilities) {
                Long abilityId = sceneAbility.getAbilityId();
                abilityIds.add(abilityId);

                // 获取能力对应的服务ID列表
                List<Long> serverIds = abilityService.selectServerIdsByAbilityId(abilityId);
                List<Long> allServerIds = new ArrayList<>(serverIds);

                // 处理复合服务
                for (Long serverId : serverIds) {
                    ServerVo server = serverService.selectServerById(serverId);
                    if (server != null && server.getType() == ServerType.COMPOSITE && server.getChildToList() != null) {
                        allServerIds.addAll(server.getChildToList());
                    }
                }

                abilityToServersMap.put(abilityId, allServerIds);

                // 构建服务到能力的映射
                for (Long serverId : allServerIds) {
                    serverToAbilitiesMap.computeIfAbsent(serverId, k -> new HashSet<>()).add(abilityId);
                }
            }
        }

        // 创建新的结果对象
        AnalysisResultVo filteredResult = new AnalysisResultVo();
        filteredResult.setTaskId(resp.getTaskId());
        filteredResult.setFrameId(resp.getFrameId());
        filteredResult.setCameraId(resp.getCameraId());
        filteredResult.setTimestamp(resp.getTimestamp());
        filteredResult.setIou(resp.getIou());

        // 处理边界框 - 只保留在任一能力中出现且在所有能力中唯一的框
        if (resp.getBoxes() != null) {
            List<AnalysisResultVo.BBox> filteredBoxes = new ArrayList<>();

            // resp.getBoxes()根据SceneId分组
            Map<Long, List<AnalysisResultVo.BBox>> boxesBySceneId = resp.getBoxes().stream()
                .collect(Collectors.groupingBy(AnalysisResultVo.BBox::getSceneId));

            for (List<AnalysisResultVo.BBox> bBoxes : boxesBySceneId.values()) {
                for (AnalysisResultVo.BBox box : bBoxes) {
                    Long serverId = box.getServerId();
                    Set<Long> abilitiesForServer = serverToAbilitiesMap.get(serverId);

                    // 检查条件：在任一能力中出现且在所有能力中唯一
                    if (abilitiesForServer != null && abilitiesForServer.size() == 1) {
                        // 获取对应的能力ID
                        Long abilityId = abilitiesForServer.iterator().next();

                        // 更新框信息为能力信息
                        AbilityVo ability = abilityService.queryById(abilityId);
                        if (ability != null && AbilityStatus.ENABLE.equals(ability.getStatus())) {
                            box.setClassId(abilityId);
                            box.setClassName(ability.getName());
                            box.setRgb(ability.getRgb());
                            box.setSceneId(box.getSceneId());
                            filteredBoxes.add(box);
                        }
                    }
                }
            }

            filteredResult.setBoxes(filteredBoxes);
        }

        // 处理多边形 - 只保留在任一能力中出现且在所有能力中唯一的多边形
        if (resp.getPolys() != null) {
            List<AnalysisResultVo.Polygon> filteredPolys = new ArrayList<>();

            // resp.getPolys()根据SceneId分组
            Map<Long, List<AnalysisResultVo.Polygon>> polysBySceneId = resp.getPolys().stream()
                .collect(Collectors.groupingBy(AnalysisResultVo.Polygon::getSceneId));

            for (List<AnalysisResultVo.Polygon> polygonList : polysBySceneId.values()) {
                for (AnalysisResultVo.Polygon poly : polygonList) {
                    Long serverId = poly.getServerId();
                    Set<Long> abilitiesForServer = serverToAbilitiesMap.get(serverId);

                    // 检查条件：在任一能力中出现且在所有能力中唯一
                    if (abilitiesForServer != null && abilitiesForServer.size() == 1) {
                        // 获取对应的能力ID
                        Long abilityId = abilitiesForServer.iterator().next();

                        // 更新多边形信息为能力信息
                        AbilityVo ability = abilityService.queryById(abilityId);
                        if (ability != null && AbilityStatus.ENABLE.equals(ability.getStatus())) {
                            poly.setClassId(abilityId);
                            poly.setClassName(ability.getName());
                            poly.setRgb(ability.getRgb());
                            poly.setSceneId(poly.getSceneId());
                            filteredPolys.add(poly);
                        }
                    }
                }
            }

            filteredResult.setPolys(filteredPolys);
        }

        // 处理图像尺寸信息
        filteredResult.setImageSize(resp.getImageSize());

        // 处理时间信息
        filteredResult.setTiming(resp.getTiming());

        // 处理掩码区域信息
        if (resp.getMaskArea() != null) {
            AnalysisResultVo.MaskAreaInfo maskAreaInfo = new AnalysisResultVo.MaskAreaInfo();
            maskAreaInfo.setOverallRatio(resp.getMaskArea().getOverallRatio());
            maskAreaInfo.setPerInstanceRatios(resp.getMaskArea().getPerInstanceRatios());

            // 处理每类别的面积比例 - 只保留在任一能力中出现且在所有能力中唯一的类别
            if (resp.getMaskArea().getPerClassRatios() != null) {
                List<AnalysisResultVo.PerClassRatios> filteredClassRatios = new ArrayList<>();

                // resp.getMaskArea().getPerClassRatios()根据SceneId分组
                Map<Long, List<AnalysisResultVo.PerClassRatios>> classRatiosBySceneId = resp.getMaskArea().getPerClassRatios().stream()
                    .collect(Collectors.groupingBy(AnalysisResultVo.PerClassRatios::getSceneId));

                for (List<AnalysisResultVo.PerClassRatios> classRatioList : classRatiosBySceneId.values()) {
                    for (AnalysisResultVo.PerClassRatios classRatio : classRatioList) {
                        Long serverId = classRatio.getServerId();
                        Set<Long> abilitiesForServer = serverToAbilitiesMap.get(serverId);

                        // 检查条件：在任一能力中出现且在所有能力中唯一
                        if (abilitiesForServer != null && abilitiesForServer.size() == 1) {
                            // 获取对应的能力ID
                            Long abilityId = abilitiesForServer.iterator().next();

                            // 更新类别比例信息为能力信息
                            AbilityVo ability = abilityService.queryById(abilityId);
                            if (ability != null && AbilityStatus.ENABLE.equals(ability.getStatus())) {
                                classRatio.setClassId(abilityId);
                                classRatio.setClassName(ability.getName());
                                classRatio.setSceneId(classRatio.getSceneId());
                                filteredClassRatios.add(classRatio);
                            }
                        }
                    }
                }

                maskAreaInfo.setPerClassRatios(filteredClassRatios);
            }

            filteredResult.setMaskArea(maskAreaInfo);
        }

        return filteredResult;
    }

    /**
     * 合并多个边界框为一个边界框
     *
     * @param boxes     边界框列表
     * @param abilityId 能力ID
     * @return 合并后的边界框
     */
    private AnalysisResultVo.BBox mergeBoxes(List<AnalysisResultVo.BBox> boxes, Long abilityId) {
        if (boxes.isEmpty()) {
            return null;
        }

        // 使用第一个框作为基础
        AnalysisResultVo.BBox mergedBox = new AnalysisResultVo.BBox();
        mergedBox.setClassId(abilityId); // 设置为能力ID

        // 获取能力信息
        AbilityVo ability = abilityService.queryById(abilityId);
        if (ability != null) {
            mergedBox.setClassName(ability.getName());
        }

        mergedBox.setRgb(ability.getRgb());

        // 计算合并后的边界框坐标
        float minX1 = Float.MAX_VALUE, minY1 = Float.MAX_VALUE;
        float maxX2 = Float.MIN_VALUE, maxY2 = Float.MIN_VALUE;
        float maxConfidence = Float.MIN_VALUE;
        String rgb = null;

        for (AnalysisResultVo.BBox box : boxes) {
            minX1 = Math.min(minX1, box.getX1());
            minY1 = Math.min(minY1, box.getY1());
            maxX2 = Math.max(maxX2, box.getX2());
            maxY2 = Math.max(maxY2, box.getY2());
            maxConfidence = Math.max(maxConfidence, box.getConfidence());
            if (rgb == null) {
                rgb = box.getRgb();
            }
        }

        mergedBox.setX1(minX1);
        mergedBox.setY1(minY1);
        mergedBox.setX2(maxX2);
        mergedBox.setY2(maxY2);
        mergedBox.setConfidence(maxConfidence);
        mergedBox.setRgb(rgb);

        return mergedBox;
    }

    /**
     * 合并多个多边形为一个多边形
     *
     * @param polygons  多边形列表
     * @param abilityId 能力ID
     * @return 合并后的多边形
     */
    private AnalysisResultVo.Polygon mergePolygons(List<AnalysisResultVo.Polygon> polygons, Long abilityId) {
        if (polygons.isEmpty()) {
            return null;
        }

        // 使用第一个多边形作为基础
        AnalysisResultVo.Polygon mergedPolygon = new AnalysisResultVo.Polygon();
        mergedPolygon.setClassId(abilityId); // 设置为能力ID

        // 获取能力信息
        AbilityVo ability = abilityService.queryById(abilityId);
        if (ability != null) {
            mergedPolygon.setClassName(ability.getName());
        }

        // 合并所有点
        List<AnalysisResultVo.Point> allPoints = new ArrayList<>();
        float maxConfidence = Float.MIN_VALUE;
        String rgb = ability.getRgb();

        for (AnalysisResultVo.Polygon polygon : polygons) {
            if (polygon.getPoints() != null) {
                allPoints.addAll(polygon.getPoints());
            }
            maxConfidence = Math.max(maxConfidence, polygon.getConfidence());
            if (rgb == null) {
                rgb = polygon.getRgb();
            }
        }

        mergedPolygon.setPoints(allPoints);
        mergedPolygon.setConfidence(maxConfidence);
        mergedPolygon.setRgb(rgb);

        return mergedPolygon;
    }

    /**
     * 合并多个类别比例为一个类别比例
     *
     * @param ratios    类别比例列表
     * @param abilityId 能力ID
     * @return 合并后的类别比例
     */
    private AnalysisResultVo.PerClassRatios mergeClassRatios(List<AnalysisResultVo.PerClassRatios> ratios, Long abilityId) {
        if (ratios.isEmpty()) {
            return null;
        }

        AnalysisResultVo.PerClassRatios mergedRatio = new AnalysisResultVo.PerClassRatios();
        mergedRatio.setClassId(abilityId); // 设置为能力ID
        mergedRatio.setSceneId(ratios.get(0).getSceneId());

        // 获取能力信息
        AbilityVo ability = abilityService.queryById(abilityId);
        if (ability != null) {
            mergedRatio.setClassName(ability.getName());
        }

        // 计算平均比例
        double totalRatio = 0;
        for (AnalysisResultVo.PerClassRatios ratio : ratios) {
            totalRatio += ratio.getRatio();
        }
        mergedRatio.setRatio(totalRatio / ratios.size());

        return mergedRatio;
    }

    public BufferedImage drawBounding(BufferedImage image, AnalysisResultVo result, boolean isPoly, boolean isMask, boolean isFillPolyColor) {
        BufferedImage newImage = null;

        if (isPoly) {
            newImage = drawBoundingPolys(image, result, isFillPolyColor);
        }

        newImage = drawBoundingBoxes(newImage == null ? image : newImage, result);

        if (isMask) {
            newImage = drawBoundingMaskArea(newImage, result);
        }

        return newImage;
    }

    /**
     * 在字节数组上直接绘制边界框
     */
    public byte[] drawBoundingBoxesOnBytes(byte[] jpegBytes, AnalysisResultVo result) {
        try {
            // 字节数组转换为BufferedImage
            BufferedImage image;
            try (ByteArrayInputStream bais = new ByteArrayInputStream(jpegBytes)) {
                image = ImageIO.read(bais);
                if (image == null) {
                    log.error("无法读取JPEG图像");
                    return jpegBytes; // 返回原始数据
                }
            }

            // 绘制边界框
            BufferedImage processedImage = drawBoundingBoxes(image, result);

            // 转换回字节数组
            try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                ImageIO.write(processedImage, "jpg", baos);
                return baos.toByteArray();
            }
        } catch (Exception e) {
            log.error("在字节数组上绘制边界框失败", e);
            return jpegBytes;
        }
    }

    /**
     * 直接处理帧字节数组
     */
    public byte[] processFrameBytesDirectly(byte[] jpegBytes, AnalysisResultVo result) {
        if (result == null || result.getBoxes() == null || result.getBoxes().isEmpty()) {
            return jpegBytes; // 没有检测结果，直接返回原始数据
        }

        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpegBytes));
            if (image == null) {
                log.warn("无法解析JPEG图像");
                return jpegBytes;
            }

            BufferedImage processedImage = drawBoundingBoxes(image, result);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(processedImage, "jpg", baos);
            return baos.toByteArray();
        } catch (IOException e) {
            log.error("处理帧字节数组失败", e);
            return jpegBytes;
        }
    }

    public BufferedImage drawBoundingBoxes(BufferedImage image, AnalysisResultVo result) {
        try {
            AnalysisResultVo.ImageSize imageSize = result.getImageSize();
            int imgW = image.getWidth();
            int imgH = image.getHeight();

            // 计算缩放比例 (当前图片尺寸 / 推理结果尺寸)
            // 防御：若 imageSize 为空或 <=0，则认为无需缩放(scale=1.0)
            double resultW = (imageSize != null && imageSize.getWidth() > 0) ? imageSize.getWidth() : imgW;
            double resultH = (imageSize != null && imageSize.getHeight() > 0) ? imageSize.getHeight() : imgH;

            double scaleX = (double) imgW / resultW;
            double scaleY = (double) imgH / resultH;

            BufferedImage processedImage = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_RGB);
            Graphics2D g2d = processedImage.createGraphics();
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2d.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            // 先绘制原始图像
            g2d.drawImage(image, 0, 0, null);
            g2d.setStroke(new BasicStroke(2));

            // 绘制每个边界框
            if (result.getBoxes() != null) {
                for (AnalysisResultVo.BBox box : result.getBoxes()) {
                    // 解析RGB颜色
                    String[] rgb = StringUtils.trimAll(box.getRgb()).split(",");
                    int r = 255, gVal = 0, b = 0;
                    if (rgb.length >= 3) {
                        r = Integer.parseInt(rgb[0]);
                        gVal = Integer.parseInt(rgb[1]);
                        b = Integer.parseInt(rgb[2]);
                    }

                    // 边界框为不透明颜色
                    g2d.setColor(new Color(r, gVal, b));

                    // 应用缩放
                    int x1 = (int) Math.round(box.getX1() * scaleX);
                    int y1 = (int) Math.round(box.getY1() * scaleY);
                    int x2 = (int) Math.round(box.getX2() * scaleX);
                    int y2 = (int) Math.round(box.getY2() * scaleY);

                    int boxWidth = x2 - x1;
                    int boxHeight = y2 - y1;

                    // 绘制边界框
                    g2d.drawRect(x1, y1, boxWidth, boxHeight);

                    // 计算字体大小 (使用当前图片尺寸的对角线)
                    double diagonal = Math.sqrt(imgW * imgW + imgH * imgH);
                    int fontSize = Math.max(14, Math.min(40, (int) (diagonal / 80)));

                    // 使用中文字体（不会有中文乱码）
                    Font font = FontUtils.getChineseFont("youai", fontSize).deriveFont(Font.BOLD);
                    g2d.setFont(font);
                    FontMetrics metrics = g2d.getFontMetrics();

                    // 构建标签文本（使用能力名称）
                    String label = box.getClassName() + "_" + String.format("%.2f", box.getConfidence());
                    int labelWidth = metrics.stringWidth(label);
                    int labelHeight = metrics.getHeight();

                    // 计算标签位置（紧贴边界框左上方）
                    int labelX = x1;
                    int labelY = y1 - 2; // 紧贴边界框顶部，只留2像素间隔

                    // 程序探测：自动位移，确保标签不超出图像边界
                    if (labelX < 0) {
                        labelX = 0;
                    }
                    if (labelX + labelWidth > imgW) {
                        labelX = imgW - labelWidth - 2;
                    }
                    if (labelY < labelHeight) {
                        labelY = y2 + labelHeight + 2; // 如果上方放不下，放到下方，也只留2像素间隔
                    }

                    // 绘制标签背景矩形（使用边界框相同的颜色，半透明）
                    int bgX = labelX - 2;
                    int bgY = labelY - labelHeight - 2;
                    int bgWidth = labelWidth + 4;
                    int bgHeight = labelHeight + 4;

                    g2d.setColor(new Color(r, gVal, b, 200)); // 使用边界框颜色，200透明度
                    g2d.fillRect(bgX, bgY, bgWidth, bgHeight);

                    // 绘制中文文本（白色，不会乱码）
                    g2d.setColor(Color.WHITE);
                    int textY = labelY - metrics.getDescent();
                    g2d.drawString(label, labelX, textY);
                }
            }

            g2d.dispose();
            return processedImage;
        } catch (Exception e) {
            log.error("绘制边界框时发生异常", e);
            return image;
        }
    }

    public BufferedImage drawBoundingPolys(BufferedImage image, AnalysisResultVo result, boolean isFillPolyColor) {
        try {
            AnalysisResultVo.ImageSize imageSize = result.getImageSize();
            int imgW = image.getWidth();
            int imgH = image.getHeight();

            // 计算缩放比例
            double resultW = (imageSize != null && imageSize.getWidth() > 0) ? imageSize.getWidth() : imgW;
            double resultH = (imageSize != null && imageSize.getHeight() > 0) ? imageSize.getHeight() : imgH;
            double scaleX = (double) imgW / resultW;
            double scaleY = (double) imgH / resultH;

            // BUG FIX: 使用 image 的尺寸创建 bufferedImage，而不是 imageSize
            BufferedImage processedImage = new BufferedImage(imgW, imgH, BufferedImage.TYPE_3BYTE_BGR);
            Graphics2D g2d = processedImage.createGraphics();
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2d.drawImage(image, 0, 0, null);
            g2d.setStroke(new BasicStroke(3));

            // 绘制多边形
            if (result.getPolys() != null) {

                for (AnalysisResultVo.Polygon polygon : result.getPolys()) {
                    String[] rgb = StringUtils.trimAll(polygon.getRgb()).split(",");
                    if (rgb.length >= 3) {
                        g2d.setColor(new Color(
                            Integer.parseInt(rgb[0]),
                            Integer.parseInt(rgb[1]),
                            Integer.parseInt(rgb[2]),
                            80));
                    } else {
                        g2d.setColor(new Color(0, 255, 0, 80)); // 默认绿色
                    }

                    List<AnalysisResultVo.Point> points = polygon.getPoints();

                    // 只有当多边形至少有3个点时才绘制
                    if (points.size() >= 3) {
                        // 创建多边形
                        int[] xPoints = new int[points.size()];
                        int[] yPoints = new int[points.size()];
                        // 将Ai.Point转换为绘图所需的坐标数组 (应用缩放)
                        for (int i = 0; i < points.size(); i++) {
                            xPoints[i] = (int) Math.round(points.get(i).getX() * scaleX);
                            yPoints[i] = (int) Math.round(points.get(i).getY() * scaleY);
                        }
                        // 绘制多边形
                        g2d.drawPolygon(xPoints, yPoints, points.size());
                        // 填充多边形
                        if (isFillPolyColor) {
                            g2d.fillPolygon(xPoints, yPoints, points.size());
                        }
                    }
                }
            }

            g2d.dispose();
            return processedImage;
        } catch (Exception e) {
            log.error("绘制多边形时发生异常", e);
            return image; // 返回原始图像
        }
    }

    public BufferedImage drawBoundingMaskArea(BufferedImage image, AnalysisResultVo result) {
        try {
            AnalysisResultVo.ImageSize imageSize = result.getImageSize();
            int imgW = image.getWidth();
            int imgH = image.getHeight();

            BufferedImage processedImage = new BufferedImage(imgW, imgH, BufferedImage.TYPE_3BYTE_BGR);
            Graphics2D g2d = processedImage.createGraphics();
            // 启用抗锯齿
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2d.drawImage(image, 0, 0, null);
            g2d.setStroke(new BasicStroke(3));

            // 绘制掩码占比面积文字
            if (result.getMaskArea() != null && !result.getMaskArea().getPerClassRatios().isEmpty()) {
                List<String> maskInfoLines = new ArrayList<>();
                result.getMaskArea().getPerClassRatios().forEach(ratio -> {
                    maskInfoLines.add(ratio.getClassName() + "占比: " + String.format("%.2f%%", ratio.getRatio() * 100));
                });

                if (!maskInfoLines.isEmpty()) {
                    // 改进掩码信息字体大小计算 (使用当前图对角线)
                    double diagonal = Math.sqrt(imgW * imgW + imgH * imgH);
                    int maskFontSize = Math.max(14, Math.min(28, (int) (diagonal / 60)));

                    // 使用加粗字体
                    Font maskFont = FontUtils.getChineseFont("youai", maskFontSize).deriveFont(Font.PLAIN);
                    g2d.setFont(maskFont);
                    FontMetrics maskMetrics = g2d.getFontMetrics();

                    int infoHeight = maskMetrics.getHeight();
                    int lineHeight = infoHeight + 5;
                    int maxWidth = 0;

                    // 计算最长行的宽度
                    for (String line : maskInfoLines) {
                        int lineWidth = maskMetrics.stringWidth(line);
                        if (lineWidth > maxWidth) {
                            maxWidth = lineWidth;
                        }
                    }

                    // 设置右下角位置 (使用当前图尺寸)
                    int x = imgW - maxWidth - 10; // 右边距10像素
                    int startY = imgH - 10 - (lineHeight * maskInfoLines.size()); // 下边距10像素
                    int cornerRadius = 8; // 圆角半径

                    // 绘制半透明圆角灰色背景
                    g2d.setColor(new Color(64, 64, 64, 192)); // 半透明深灰色背景
                    for (int i = 0; i < maskInfoLines.size(); i++) {
                        String line = maskInfoLines.get(i);
                        int y = startY + (i * lineHeight);
                        // 绘制每行圆角背景
                        g2d.fillRoundRect(x - 8, y - maskMetrics.getAscent() - 4, maxWidth + 16, lineHeight + 2, cornerRadius, cornerRadius);
                    }

                    // 绘制浅灰色文字
                    g2d.setColor(new Color(220, 220, 220)); // 浅灰色文字
                    for (int i = 0; i < maskInfoLines.size(); i++) {
                        String line = maskInfoLines.get(i);
                        int y = startY + (i * lineHeight) - maskMetrics.getAscent() + (lineHeight / 2) + (maskMetrics.getAscent() / 2) - (maskMetrics.getDescent() / 2);
                        g2d.drawString(line, x, y);
                    }
                }
            }

            g2d.dispose();
            return processedImage;
        } catch (Exception e) {
            log.error("绘制掩码区域时发生异常", e);
            return image; // 返回原始图像
        }
    }

}
