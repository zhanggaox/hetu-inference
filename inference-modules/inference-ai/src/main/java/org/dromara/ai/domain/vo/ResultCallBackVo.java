package org.dromara.ai.domain.vo;

import lombok.Builder;
import lombok.Data;
import org.dromara.ai.enumeration.AnalyzeType;
import org.dromara.ai.enumeration.AuditType;

import java.util.List;
import java.util.Map;

/**
 * 回调
 *
 * @author zhanggaoxue
 * @since 2025-07-21  10:21:19
 */
@Data
//@JsonIgnoreProperties(ignoreUnknown = true)
public class ResultCallBackVo {

    /**
     * 任务ID
     */
    private Long taskId;

    /**
     * 引擎ID
     */
    private String engineId;

    /**
     * 图片时间
     */
    private String imageTime;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 摄像头名称
     */
    private String cameraName;

    /**
     * 原图图片url
     */
    private String originalImageUrl;

    /**
     * 原图名称
     */
    private String originalImageName;

    /**
     * 原始对比图
     */
    private String comparisonImageUrl;

    /**
     * 结果图片url
     */
    private String processedImageUrl;

    /**
     * 结果图片名
     */
    private String processedImageName;

    /**
     * 事件时间
     */
    private String eventTime;

    /**
     * 分析类型 0:静态 1:动态
     */
    private AnalyzeType analyzeType;

    /**
     * 事件生成类型 0.自动 1.人工
     */
    private AuditType auditType;

    /**
     * 预置位ID
     */
    private String presetId;

    /**
     * 违规数据
     */
    private List<ViolationData> violationData;

    /**
     * 掩码点位信息
     */
    private List<Polygon> polygonData;

    /**
     * 遮罩区域信息
     */
    private MaskAreaInfo maskArea;

    // 经度
    private Double lon;

    // 纬度
    private Double lat;

    /**
     * 自定义属性
     */
    private String custom;

    /**
     * 图片接入自定义参数
     */
    private String imageExt;

    /**
     * 图片尺寸
     */
    private ImageSize imageSize;

    /**
     * 是否完成静态分析
     */
    private Boolean hetuStaticAnalysisFinish;

    @Data
    public static class ViolationData {

        /**
         * 场景ID
         */
        private Long sceneId;

        /**
         * 场景名称
         */
        private String sceneName;

        /**
         * 违规数据详情
         */
        private List<ViolationDataDetailParam> detail;

    }

    @Data
    public static class ViolationDataDetailParam {
        /**
         * 点位信息
         */
        private List<Integer> rect;
    }

    @Data
    public static class MaskAreaInfo {
        // 总体面积比例
        private Float overallRatio;
        // 每类别面积比例
        private List<PerClassRatios> perClassRatios;
        // 每实例面积比例（可选）
        private List<Float> perInstanceRatios;
    }

    @Data
    public static class PerClassRatios {
        private Long sceneId;
        private String sceneName;
        private Double ratio;
    }

    @Data
    public static class ImageSize {
        Integer width;
        Integer height;
    }

    @Data
    public static class Polygon {
        private Long sceneId; // 场景ID
        private String sceneName; // 场景名称
        private List<Point> points;
    }

    @Data
    public static class Point {
        private Float x;
        private Float y;
    }
}
