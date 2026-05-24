package org.dromara.visionagent.domain.bo;

import lombok.Data;

/**
 * 标签生成请求体
 *
 * @author zhanggaoxue
 * @since 2026-04-16
 */
@Data
public class TagGenerateBo {

    /**
     * 下游业务唯一ID
     */
    private String businessId;

    /**
     * 检测提示词（中文）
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
}
