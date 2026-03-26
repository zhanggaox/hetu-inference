package org.dromara.qwen.model.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Score 响应
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ScoreResponse {

    /**
     * 分数数据列表
     */
    private List<ScoreData> data;

    /**
     * 模型名称
     */
    private String model;

    /**
     * Token 使用统计
     */
    private Usage usage;

    /**
     * 分数数据内部类
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ScoreData {
        /**
         * 索引
         */
        private Integer index;

        /**
         * 对象类型
         */
        private String object;

        /**
         * 分数（0~1）
         */
        private Double score;
    }
}
