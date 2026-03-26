package org.dromara.qwen.model.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Tokenize 响应
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class TokenizeResponse {

    /**
     * Token 数量
     */
    private Integer count;

    /**
     * 模型最大长度
     */
    private Integer maxModelLen;

    /**
     * Token IDs
     */
    private List<Integer> tokens;

    /**
     * Token 字符串表示（可选）
     */
    private List<String> tokenStrs;
}
