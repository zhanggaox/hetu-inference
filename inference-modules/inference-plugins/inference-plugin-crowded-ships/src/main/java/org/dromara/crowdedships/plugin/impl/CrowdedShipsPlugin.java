package org.dromara.crowdedships.plugin.impl;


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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Component
public class CrowdedShipsPlugin extends AiPlugin {

    @Value("${plugin.crowded-ships-distance}")
    private double minDistance;


    private final IAlgorithmService algorithmService;
    private final MergeDrawResultService mergeDrawResultService;
    private final ICameraService cameraService;

    @Lazy
    public CrowdedShipsPlugin(MergeDrawResultService mergeDrawResultService, ICameraService cameraService, IAlgorithmService algorithmService) {
        super(algorithmService, mergeDrawResultService, cameraService);
        this.algorithmService = algorithmService;
        this.mergeDrawResultService = mergeDrawResultService;
        this.cameraService = cameraService;

    }


    @Override
    public String getName() {
        return "船只密集";
    }

    @Override
    public String getCode() {
        return "crowded-ships-plugin";
    }

    @Override
    public String getVersion() {
        return "1.0.0";
    }

    @Override
    public ProcessingResult postProcessingHandle(String cameraId, Long taskId, AnalysisResultVo originalResult, ByteArrayInputStream bais, byte[] traceabilityImageBytes, Integer frameNumber) {
        ProcessingResult processingResult = new ProcessingResult();

        // 如果原始结果为空，直接返回
        if (originalResult == null || originalResult.getBoxes() == null || originalResult.getBoxes().isEmpty()) {
            return processingResult;
        }

        List<AnalysisResultVo.BBox> boxesList = originalResult.getBoxes();

        // 如果总数不足3个，不可能构成聚集
        if (boxesList.size() < 3) {
            return processingResult;
        }

        // 执行聚集逻辑判断
        List<AnalysisResultVo.BBox> crowdedBoxes = filterCrowdedShips(boxesList);

        // 如果没有检测到聚集，直接返回空结果，不执行后续绘图等操作
        if (crowdedBoxes.isEmpty()) {
            return processingResult;
        }

        // 构建过滤后的 AnalysisResultVo
        AnalysisResultVo filteredResult = new AnalysisResultVo();
        filteredResult.setTiming(originalResult.getTiming());
        filteredResult.setBoxes(crowdedBoxes);
        filteredResult.setTaskId(originalResult.getTaskId());
        filteredResult.setImageSize(originalResult.getImageSize());
        filteredResult.setCameraId(originalResult.getCameraId());
        filteredResult.setFrameId(originalResult.getFrameId());
        filteredResult.setTimestamp(originalResult.getTimestamp());
        filteredResult.setIou(originalResult.getIou());

        log.info("检测到船只聚集，涉及 {} 艘船，开始执行后处理流程", crowdedBoxes.size());

        // 进行后续的合并、绘图和溯源处理
        CameraVo camera = cameraService.getCameraById(cameraId);
        if (camera == null) {
            return processingResult;
        }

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

            // 先根据能力合并结果（Server -> Ability），确保 className 是能力名
            AnalysisResultVo mergedResult = mergeDrawResultService.mergeImageResultsByCapability(filteredResult, cameraId);

            // 根据能力绘制图，并按照场景 ID 和能力名称绘制标签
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
            log.error("船只聚集插件后处理异常", e);
            processingResult.setCallBack(false);
        }

        return processingResult;
    }

    /**
     * 筛选出聚集的船只框（组内数量 >= 3）
     */
    private List<AnalysisResultVo.BBox> filterCrowdedShips(List<AnalysisResultVo.BBox> boxesList) {
        Map<Integer, Set<Integer>> groups = new HashMap<>();

        // 每个框先属于自己的组
        for (int i = 0; i < boxesList.size(); i++) {
            Set<Integer> group = new HashSet<>();
            group.add(i);
            groups.put(i, group);
        }

        // 两两比较，合并组
        for (int i = 0; i < boxesList.size(); i++) {
            for (int j = i + 1; j < boxesList.size(); j++) {
                double distance = calculateBoxDistance(boxesList.get(i), boxesList.get(j));
                if (distance < minDistance) {
                    mergeGroups(groups, i, j);
                }
            }
        }

        // 收集所有满足条件（组成员数 >= 3）的框
        List<AnalysisResultVo.BBox> crowdedBoxes = new ArrayList<>();
        Set<Integer> processedIndices = new HashSet<>();

        for (Map.Entry<Integer, Set<Integer>> entry : groups.entrySet()) {
            int rootIndex = entry.getKey();
            if (!processedIndices.contains(rootIndex) && entry.getValue().size() >= 3) {
                for (int index : entry.getValue()) {
                    crowdedBoxes.add(boxesList.get(index));
                    processedIndices.add(index);
                }
            }
        }

        return crowdedBoxes;
    }

    /**
     * 合并两个索引所在的组
     */
    private void mergeGroups(Map<Integer, Set<Integer>> groups, int i, int j) {
        Set<Integer> groupI = findGroup(groups, i);
        Set<Integer> groupJ = findGroup(groups, j);

        if (groupI != groupJ) {
            groupI.addAll(groupJ);
            for (int index : groupJ) {
                groups.put(index, groupI);
            }
        }
    }

    /**
     * 查找索引所在的组集合
     */
    private Set<Integer> findGroup(Map<Integer, Set<Integer>> groups, int index) {
        return groups.get(index);
    }

    /**
     * 计算两个边界框中心点之间的欧几里得距离
     */
    private double calculateBoxDistance(AnalysisResultVo.BBox box1, AnalysisResultVo.BBox box2) {
        double center1X = (box1.getX1() + box1.getX2()) / 2.0;
        double center1Y = (box1.getY1() + box1.getY2()) / 2.0;
        double center2X = (box2.getX1() + box2.getX2()) / 2.0;
        double center2Y = (box2.getY1() + box2.getY2()) / 2.0;

        double dx = center1X - center2X;
        double dy = center1Y - center2Y;
        return Math.sqrt(dx * dx + dy * dy);
    }
}
