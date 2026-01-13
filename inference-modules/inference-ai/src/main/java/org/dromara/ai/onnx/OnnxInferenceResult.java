package org.dromara.ai.onnx;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * ONNX推理结果
 * 支持检测框、分割多边形、实例掩码等多种输出
 *
 * @author zhanggaoxue
 * @since 2025-12-25
 */
@Data
public class OnnxInferenceResult {

    private List<DetectionBox> boxes = new ArrayList<>();
    private List<Polygon> polygons = new ArrayList<>();
    private List<Mask> masks = new ArrayList<>();
    private int imageWidth;
    private int imageHeight;
    private long preprocessMs;
    private long inferenceMs;
    private long postprocessMs;
    private long totalMs;

    // 缩放信息
    private double scaleRatio = 1.0;  // 原始/缩放比例
    private int originalWidth;        // 原始宽度
    private int originalHeight;       // 原始高度

    @Data
    public static class DetectionBox {
        private float x1;
        private float y1;
        private float x2;
        private float y2;
        private float confidence;
        private int classId;

        public DetectionBox(float x1, float y1, float x2, float y2, float confidence, int classId) {
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
            this.confidence = confidence;
            this.classId = classId;
        }
    }

    /**
     * 多边形（用于实例分割）
     */
    @Data
    public static class Polygon {
        private List<Point> points;
        private float confidence;
        private int classId;

        public Polygon(List<Point> points, float confidence, int classId) {
            this.points = points;
            this.confidence = confidence;
            this.classId = classId;
        }
    }

    /**
     * 点坐标
     */
    @Data
    public static class Point {
        private float x;
        private float y;

        public Point(float x, float y) {
            this.x = x;
            this.y = y;
        }
    }

    /**
     * 掩码信息（用于语义分割）
     */
    @Data
    public static class Mask {
        private int classId;
        private float ratio;  // 占比
        private byte[][] maskData;  // 掩码数据（可选）

        public Mask(int classId, float ratio) {
            this.classId = classId;
            this.ratio = ratio;
        }
    }
}
