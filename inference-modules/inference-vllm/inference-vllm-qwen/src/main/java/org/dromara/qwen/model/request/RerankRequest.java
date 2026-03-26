package org.dromara.qwen.model.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Rerank 请求
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RerankRequest {

    /**
     * 模型名称（必填）
     */
    private String model;

    /**
     * 查询语句（必填）
     */
    private String query;

    /**
     * 文档列表（必填）
     */
    private List<String> documents;

    /**
     * 返回前 N 个结果（可选）
     */
    private Integer topN;

    /**
     * 截断 prompt tokens（可选）
     */
    private Integer truncatePromptTokens;

    /**
     * 是否使用 softmax（可选）
     */
    private Boolean softmax;

    /**
     * 激活函数（可选）
     */
    private String activation;

    /**
     * 是否使用激活函数（可选）
     */
    private Boolean useActivation;
}
