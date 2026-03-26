package org.dromara.crowdedships.plugin.impl;


import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.opencv_core.Mat;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.plugin.AiPlugin;
import org.dromara.ai.runtime.FrameBytes;
import org.dromara.ai.service.IAlgorithmService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.impl.MergeDrawResultService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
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
    public AnalysisResultVo processImageForBytes(CameraVo camera, Long taskId, FrameBytes frameBytes, SceneVo scene, Mat mat) {
        AnalysisResultVo originalResult = algorithmService.doProcessImageForPlugin(camera, taskId, frameBytes, mat, scene.getSceneId());

        // 如果原始结果为空，直接返回
        if (originalResult == null || originalResult.getBoxes() == null || originalResult.getBoxes().isEmpty()) {
            return originalResult;
        }

        // 获取原始框列表
        List<AnalysisResultVo.BBox> boxesList = originalResult.getBoxes();
        List<AnalysisResultVo.BBox> newBoxesList = new ArrayList<>();
        Set<Integer> processedIndices = new HashSet<>(); // 用于跟踪已处理的box索引，避免重复添加

        // 标记所有距离小于阈值的框
        if (boxesList.size() > 1) {
            log.info("boxesList:{}", boxesList.size());
            for (int i = 0; i < boxesList.size(); i++) {
                AnalysisResultVo.BBox box1 = boxesList.get(i);

                for (int j = i + 1; j < boxesList.size(); j++) {
                    if (processedIndices.contains(i) && processedIndices.contains(j)) {
                        continue; // 如果两个box都已经被标记过，则跳过
                    }

                    AnalysisResultVo.BBox box2 = boxesList.get(j);
                    double distance = calculateBoxDistance(box1, box2);

                    if (distance < minDistance) {
                        // 如果box1还没有被标记，则标记它
                        if (!processedIndices.contains(i)) {
                            newBoxesList.add(box1);
                            processedIndices.add(i);
                        }

                        // 如果box2还没有被标记，则标记它
                        if (!processedIndices.contains(j)) {
                            newBoxesList.add(box2);
                            processedIndices.add(j);
                        }
                    }
                }
            }
        }


        // 如果找到了距离小于阈值的框对，则只返回这些框
        if (!newBoxesList.isEmpty()) {
            AnalysisResultVo result = new AnalysisResultVo();
            result.setTiming(originalResult.getTiming());
            result.setBoxes(newBoxesList);
            return result;
        }

        // 否则返回原始结果
        return null;
    }


    /**
     * 计算两个边界框中心点之间的欧几里得距离
     */
    private double calculateBoxDistance(AnalysisResultVo.BBox box1, AnalysisResultVo.BBox box2) {
        // 计算中心点
        double center1X = (box1.getX1() + box1.getX2()) / 2.0;
        double center1Y = (box1.getY1() + box1.getY2()) / 2.0;
        double center2X = (box2.getX1() + box2.getX2()) / 2.0;
        double center2Y = (box2.getY1() + box2.getY2()) / 2.0;

        // 计算欧几里得距离
        double dx = center1X - center2X;
        double dy = center1Y - center2Y;
        return Math.sqrt(dx * dx + dy * dy);
    }


}
