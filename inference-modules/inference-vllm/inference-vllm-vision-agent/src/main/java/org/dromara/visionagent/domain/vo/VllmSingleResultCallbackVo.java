package org.dromara.visionagent.domain.vo;

import lombok.Data;

import java.util.List;

/**
 * VLLM单帧检测结果回调VO
 * 用于每张图片/帧的实时回调
 * 参照 ResultCallBackVo 结构设计
 *
 * @author zhanggaoxue
 * @since 2026-04-23
 */
@Data
public class VllmSingleResultCallbackVo {

    /**
     * 任务ID
     */
    private Long taskId;

    /**
     * 引擎ID
     */
    private String engineId;

    /**
     * 业务ID
     */
    private String businessId;

    /**
     * 明细行ID（图片ID或视频帧ID）
     */
    private Long taskLineId;

    /**
     * 原始文件URL
     */
    private String originalFileUrl;

    /**
     * 原图名称
     */
    private String originalImageName;

    /**
     * 处理后的图片URL
     */
    private String processedImageUrl;

    /**
     * 结果图片名
     */
    private String processedImageName;

    /**
     * 提示词
     */
    private String prompt;

    /**
     * 调用方ID
     */
    private String callerId;

    /**
     * 事件时间
     */
    private String eventTime;

    /**
     * 分析类型 0:静态 1:动态
     */
    private Integer analyzeType;

    /**
     * 事件生成类型 0.自动 1.人工
     */
    private Integer auditType;

    /**
     * 违规数据列表
     */
    private List<ViolationData> violationData;

    /**
     * 图片尺寸
     */
    private ImageSize imageSize;

    /**
     * 扩展字段1
     */
    private String ext1;

    /**
     * 扩展字段2
     */
    private String ext2;

    /**
     * 违规数据
     */
    @Data
    public static class ViolationData {

        /**
         * 场景ID（对应标签ID）
         */
        private Long sceneId;

        /**
         * 场景名称（对应标签名称）
         */
        private String sceneName;

        /**
         * 违规数据详情（检测框列表）
         */
        private List<ViolationDataDetailParam> detail;
    }

    /**
     * 违规数据详情参数
     */
    @Data
    public static class ViolationDataDetailParam {
        /**
         * 点位信息 [x1, y1, x2, y2] XYXY格式坐标
         */
        private List<Integer> rect;

        /**
         * 置信度分数
         */
        private Float score;

        /**
         * 检测框唯一ID
         */
        private String detectionId;
    }

    /**
     * 图片尺寸
     */
    @Data
    public static class ImageSize {
        Integer width;
        Integer height;
    }
}
