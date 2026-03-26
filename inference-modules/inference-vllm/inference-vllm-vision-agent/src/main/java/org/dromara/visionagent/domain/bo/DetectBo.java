package org.dromara.visionagent.domain.bo;

import lombok.Data;

/**
 * 目标检测请求体
 *
 * @author zhanggaoxue
 * @since 2026-02-26  14:02:54
 */
@Data
public class DetectBo {

    /**
     * 下游业务唯一ID
     */
    private String businessId;

    /**
     * 检测内容
     */
    private String prompt;

    /**
     * 图片地址
     */
    private String imageUrl;

    /**
     * 视频地址
     */
    private String videoUrl;

    /**
     * 回调地址
     */
    private String callbackUrl;

    /**
     * 扩展字段1
     */
    private String ext1;

    /**
     * 扩展字段2
     */
    private String ext2;
}
