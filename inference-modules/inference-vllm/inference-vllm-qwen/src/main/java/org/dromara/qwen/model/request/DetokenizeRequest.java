package org.dromara.qwen.model.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Detokenize 请求
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DetokenizeRequest {

    /**
     * 模型名称
     */
    private String model;

    /**
     * Token IDs
     */
    private List<Integer> tokens;
}
