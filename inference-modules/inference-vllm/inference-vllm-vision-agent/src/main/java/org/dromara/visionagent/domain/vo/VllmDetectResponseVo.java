package org.dromara.visionagent.domain.vo;

import lombok.Data;

import java.util.List;

/**
 * VllmDetectResponseVo
 *
 * @author zhanggaoxue
 * @since 2026-02-26  16:44:28
 */
@Data
public class VllmDetectResponseVo {
    private String taskId;
    private String frameId;
    private String cameraId;
    private List<BBox> boxes;
    private List<Polygon> polys;
    private ImageSize imageSize;
    private TimingInfo timing;
    private MaskAreaInfo maskArea;
    private Long timestamp;
    private Double iou;

    // 缩放信息
    private double scaleRatio = 1.0;    // 原始/缩放比例
    private int originalWidth;          // 原始宽度
    private int originalHeight;         // 原始高度

    @Data
    public static class BBox {
        private Float x1;
        private Float y1;
        private Float x2;
        private Float y2;
        private Float confidence;
        private Long classId;
        private String className;
        private String rgb;
        private Long sceneId;
        private Long labelId;        // ← label ID(用于后续查询Ability)
        private Long serverId;       // ← server ID(绘制直播效果图)
        private String serverName;   // ← server名称
        private Long modelVersionId; // ← model version ID(用于推須结果匹配)
    }

    @Data
    public static class Polygon {
        private List<Point> points;
        private Float confidence;
        private Long classId;
        private String className;
        private String rgb;
        private Long sceneId;

        // 与BBox保持一致的扩展信息（便于按server渲染、后续能力匹配）
        private Long labelId;
        private Long serverId;
        private String serverName;
        private Long modelVersionId;
    }

    @Data
    public static class Point {
        Float x;
        Float y;
    }

    @Data
    public static class ImageSize {
        Integer width;
        Integer height;
    }

    @Data
    public static class TimingInfo {
        // 解码时间
        private Double decodeMs;
        // 预处理时间
        private Double preprocessMs;
        // 推理时间
        private Double inferenceMs;
        // 后处理时间
        private Double postprocessMs;
        // IO时间
        private Double ioMs;
        // 总时间
        private Double totalMs;
    }

    @Data
    public static class MaskAreaInfo {
        // 总体面积比例
        private Float overallRatio;
        // 每类别面积比例
        private List<PerClassRatios> perClassRatios;
        // 每实例面积比例
        private List<Float> perInstanceRatios;
    }

    @Data
    public static class PerClassRatios {
        private Long classId;
        private String className;
        private Double ratio;
        private Long sceneId;
        private String sceneName;

        // 与BBox保持一致的扩展信息（便于按server渲染/聚合）
        private Long labelId;
        private Long serverId;
        private String serverName;
        private String rgb;
        private Long modelVersionId;
    }
}
