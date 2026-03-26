package org.dromara.qwen.model.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Rerank 响应
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RerankResponse {

    /**
     * 排序结果列表
     */
    private List<RerankResult> results;

    /**
     * Token 使用统计
     */
    private Usage usage;

    /**
     * 排序结果内部类
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class RerankResult {
        /**
         * 原文档索引
         */
        private Integer index;

        /**
         * 文档对象
         */
        private Document document;

        /**
         * 相关性分数
         */
        private Double relevanceScore;
    }

    /**
     * 文档内部类
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Document {
        /**
         * 文档文本
         */
        private String text;
    }
}
