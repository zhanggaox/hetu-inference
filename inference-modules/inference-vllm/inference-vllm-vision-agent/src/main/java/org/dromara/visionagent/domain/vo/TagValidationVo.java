package org.dromara.visionagent.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 标签验证结果VO
 *
 * @author zhanggaoxue
 * @since 2026-04-16
 */
@Data
public class TagValidationVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 标签名称
     */
    private String tag;

    /**
     * 是否有效
     */
    private Boolean isValid;

    /**
     * 标准化后的标签
     */
    private String normalizedTag;

    /**
     * 无效原因
     */
    private String reason;
}
