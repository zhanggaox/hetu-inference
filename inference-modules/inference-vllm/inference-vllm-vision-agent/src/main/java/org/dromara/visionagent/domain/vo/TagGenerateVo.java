package org.dromara.visionagent.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 标签生成响应VO
 *
 * @author zhanggaoxue
 * @since 2026-04-16
 */
@Data
public class TagGenerateVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 原始中文提示词
     */
    private String originalPrompt;

    /**
     * 翻译后的英文标签列表
     */
    private List<String> englishTags;

    /**
     * 原始翻译文本
     */
    private String rawTranslation;

    /**
     * 翻译置信度
     */
    private Float confidence;

    /**
     * 标签验证结果
     */
    private List<TagValidationVo> tagValidations;
}
