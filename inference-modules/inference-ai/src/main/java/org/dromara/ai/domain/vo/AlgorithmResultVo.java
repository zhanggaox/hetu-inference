package org.dromara.ai.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 算法分析结果
 *
 * @author zhanggaoxue
 * @since 2025-08-19  16:50:41
 */
@Data
public class AlgorithmResultVo {

    /**
     * 请求成功
     */
    private boolean success;

    /**
     * 消息
     */
    private String message;

    /**
     * 状态码
     */
    private Integer code;

    /**
     * 分析结果
     */
    private Result result;


    @Data
    public static class Result {
        /**
         * 任务ID
         */
        private Long taskId;

        /**
         * 摄像头ID
         */
        private String cameraId;
        /**
         * 原图
         */
        private String originalImageUrl;

        /**
         * 处理后图片路径
         */
        private String processedImageUrl;

        /**
         * 框信息
         */
        private List<BBox> boxes;

        /**
         * 多边形
         */
        private List<Polygon> polys;

        /**
         * 掩码面积信息
         */
        private MaskAreaInfo maskArea;

        /**
         * 自定义信息
         */
        private String custom;

        /**
         * 时间戳
         */
        private Long timestamp;

        /**
         * 图片尺寸
         */
        private ImageSize imageSize;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ImageSize {
        Integer width;
        Integer height;
    }


    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BBox {
        private Float x1;
        private Float y1;
        private Float x2;
        private Float y2;
        private Float confidence;
        private Long classId; // 场景ID
        private String className; // 场景名称
        private Long sceneId;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Polygon {
        private Float confidence;
        private Long classId; // 场景ID
        private String className; // 场景名称
        private List<Point> points;
        private Long sceneId;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Point {
        private Float x;
        private Float y;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MaskAreaInfo {
        /**
         * 总体面积比例
         */
        private Float overallRatio;

        /**
         * 每类别面积比例
         */
        private List<AnalysisResultVo.PerClassRatios> perClassRatios;

        /**
         * 每实例面积比例（可选）
         */
        private List<Float> perInstanceRatios;
    }
}
