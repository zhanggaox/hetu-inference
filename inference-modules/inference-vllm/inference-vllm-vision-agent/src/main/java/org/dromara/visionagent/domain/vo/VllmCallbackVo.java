package org.dromara.visionagent.domain.vo;

import lombok.Data;

import java.util.List;

/**
 * VLLM检测任务回调VO
 *
 * @author zhanggaoxue
 * @since 2026-04-20
 */
@Data
public class VllmCallbackVo {

    /**
     * 任务ID
     */
    private Long taskId;

    /**
     * 外部平台会话ID
     */
    private String externalSessionId;

    /**
     * 业务ID
     */
    private String businessId;

    /**
     * 提示词
     */
    private String prompt;

    /**
     * 调用方ID
     */
    private String callerId;

    /**
     * 总图片数量
     */
    private Integer totalCount;

    /**
     * 已完成数量
     */
    private Integer completedCount;

    /**
     * 失败数量
     */
    private Integer errorCount;

    /**
     * 任务状态: COMPLETED, ERROR
     */
    private String taskStatus;

    /**
     * 完成时间
     */
    private String completeTime;

    /**
     * 检测结果明细列表
     */
    private List<DetectionDetail> detectionDetails;

    /**
     * 扩展字段1
     */
    private String ext1;

    /**
     * 扩展字段2
     */
    private String ext2;

    /**
     * 检测结果明细
     */
    @Data
    public static class DetectionDetail {

        /**
         * 明细行ID
         */
        private Long taskLineId;

        /**
         * 原始图片URL
         */
        private String originalImageUrl;

        /**
         * 处理后图片URL
         */
        private String processedImageUrl;

        /**
         * 检测框数量
         */
        private Integer detectionCount;

        /**
         * 处理耗时（毫秒）
         */
        private Long processingTime;

        /**
         * 明细状态: COMPLETED, ERROR
         */
        private String lineStatus;

        /**
         * 错误信息
         */
        private String errorMessage;
    }
}
