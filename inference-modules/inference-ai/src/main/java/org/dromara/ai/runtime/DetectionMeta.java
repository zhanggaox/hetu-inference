package org.dromara.ai.runtime;

import lombok.Data;
import org.dromara.ai.domain.vo.AnalysisResultVo;

import java.util.ArrayList;
import java.util.List;

/**
 * 轻量级检测元数据
 *
 * 核心原则：
 * 1. 只存bbox坐标、置信度、标签（不存图片）
 * 2. 使用frameId作为唯一标识
 * 3. 配合Caffeine缓存自动过期
 *
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Data
public class DetectionMeta {

    /**
     * 帧ID（全局唯一）
     */
    private long frameId;

    /**
     * PTS时间戳（微秒）
     */
    private long ptsUs;

    /**
     * 任务ID
     */
    private Long taskId;

    /**
     * 相机ID
     */
    private String cameraId;

    /**
     * 检测框列表
     */
    private List<BBox> boxes;

    /**
     * 创建时间（用于框保持年龄判断）
     */
    private long createTimeMs;

    /**
     * 缩放比例（原始分辨率 / 缩放后分辨率）
     * 用于推流时框坐标还原
     * 例：原始1280x960缩放到640x640，则 scaleRatio = 2.0
     */
    private double scaleRatio = 1.0;

    /**
     * 原始帧的宽度（未缩放）
     */
    private int originalWidth;

    /**
     * 原始帧的高度（未缩放）
     */
    private int originalHeight;

    /**
     * 检测框
     */
    @Data
    public static class BBox {
        /**
         * 跟踪ID（用于跨帧同一目标识别）。
         *
         * 说明：
         * - 该字段由 runtime/tracking 下的 Tracker 在 onDetections/update 过程中赋值。
         * - 推理原始输出通常不包含 trackId。
         */
        private Integer trackId;
        private float x1;
        private float y1;
        private float x2;
        private float y2;
        private float confidence;
        private String label;
        private String rgb;  // 颜色 "0,255,0"

        /**
         * 场景ID（用于按场景去重配置）
         */
        private Long sceneId;

        public BBox(float x1, float y1, float x2, float y2,
                    float confidence, String label, String rgb) {
            this.trackId = null;
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
            this.confidence = confidence;
            this.label = label;
            this.rgb = rgb;
            this.sceneId = null;
        }
    }

    /**
     * 从AI分析结果转换（新版本：支持缩放比例）
     */
    public static DetectionMeta fromAnalysisResult(long frameId, long ptsUs,
                                                   Long taskId, String cameraId,
                                                   AnalysisResultVo result,
                                                   double scaleRatio,
                                                   int originalWidth,
                                                   int originalHeight) {
        DetectionMeta meta = new DetectionMeta();
        meta.setFrameId(frameId);
        meta.setPtsUs(ptsUs);
        meta.setTaskId(taskId);
        meta.setCameraId(cameraId);
        meta.setCreateTimeMs(System.currentTimeMillis());
        meta.setScaleRatio(scaleRatio);  // 记录缩放比例
        meta.setOriginalWidth(originalWidth);
        meta.setOriginalHeight(originalHeight);

        // 转换检测框
        List<BBox> boxes = new ArrayList<>();
        if (result.getBoxes() != null) {
            for (AnalysisResultVo.BBox box : result.getBoxes()) {
                BBox detectionBox = new BBox(
                    box.getX1(),
                    box.getY1(),
                    box.getX2(),
                    box.getY2(),
                    box.getConfidence(),
                    box.getClassName(),
                    box.getRgb()  // 使用server配置的rgb
                );
                // 设置场景ID（用于按场景去重配置）
                detectionBox.setSceneId(box.getSceneId());
                boxes.add(detectionBox);
            }
        }
        meta.setBoxes(boxes);

        return meta;
    }

    /**
     * 旧的方法（兼容性）
     */
    public static DetectionMeta fromAnalysisResult(long frameId, long ptsUs,
                                                   Long taskId, String cameraId,
                                                   AnalysisResultVo result) {
        return fromAnalysisResult(frameId, ptsUs, taskId, cameraId, result, 1.0, 0, 0);
    }

    /**
     * 获取年龄（毫秒）
     */
    public long getAgeMs() {
        return System.currentTimeMillis() - createTimeMs;
    }

    @Override
    public String toString() {
        return String.format("DetectionMeta{id=%d, pts=%d, boxes=%d, age=%dms}",
            frameId, ptsUs, boxes != null ? boxes.size() : 0, getAgeMs());
    }
}
