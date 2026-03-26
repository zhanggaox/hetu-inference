package org.dromara.visionagent.domain.bo;

import lombok.Data;

import java.util.List;

/**
 * 批量URL图片检测请求体（供外部平台调用）
 *
 * @author zhanggaoxue
 * @since 2026-03-05
 */
@Data
public class BatchUrlDetectBo {

    /**
     * 下游业务唯一ID
     */
    private String businessId;

    /**
     * 检测提示词
     */
    private String prompt;

    /**
     * 图片URL列表
     */
    private List<String> imageUrls;

    /**
     * 回调地址（可选，任务完成后回调）
     */
    private String callbackUrl;

    /**
     * 调用方ID（可选）
     */
    private String callerId;

    /**
     * 扩展字段1
     */
    private String ext1;

    /**
     * 扩展字段2
     */
    private String ext2;
}
