package org.dromara.visionagent.domain.bo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.dromara.visionagent.domain.vo.DetectionBoxVo;

import java.util.List;

/**
 * VLLM检测结果回调消息
 * 用于Redis MQ单线程串行回调
 *
 * @author zhanggaoxue
 * @since 2026-04-23
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VllmCallbackMessage {

    /**
     * 引擎ID
     */
    private String engineId;

    /**
     * 任务ID
     */
    private Long taskId;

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
     * 处理后的图片OSS ID
     */
    private Long processedImageOssId;

    /**
     * 检测框数量
     */
    private Integer detectionCount;

    /**
     * 处理耗时（毫秒）
     */
    private Long processingTime;

    /**
     * 回调URL
     */
    private String callbackUrl;

    /**
     * 调用方ID
     */
    private String callerId;

    /**
     * 提示词
     */
    private String prompt;

    /**
     * 扩展字段1
     */
    private String ext1;

    /**
     * 扩展字段2
     */
    private String ext2;

    /**
     * 创建时间戳
     */
    private Long timestamp;

    /**
     * 检测框列表
     */
    private List<DetectionBoxVo> detectionBoxes;
}
