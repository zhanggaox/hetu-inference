package org.dromara.qwen.model.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Tokenize Completion 请求（针对 prompt 形式）
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class TokenizeCompletionRequest {

    /**
     * 模型名称
     */
    private String model;

    /**
     * 待编码文本
     */
    private String prompt;

    /**
     * 是否自动添加特殊 token（BOS/EOS 等）
     */
    @Builder.Default
    private Boolean addSpecialTokens = true;

    /**
     * 是否返回每个 token 的字符串表示
     */
    @Builder.Default
    private Boolean returnTokenStrs = false;
}
