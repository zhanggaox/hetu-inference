package org.dromara.qwen.model.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Chat Completion 流式响应块
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatCompletionChunk {

    /**
     * 响应 ID
     */
    private String id;

    /**
     * 对象类型
     */
    private String object;

    /**
     * 创建时间戳
     */
    private Long created;

    /**
     * 模型名称
     */
    private String model;

    /**
     * 选项列表
     */
    private List<ChoiceDelta> choices;

    /**
     * Token 使用统计（仅在最后一个块中）
     */
    private Usage usage;

    /**
     * 系统指纹
     */
    private String systemFingerprint;

    /**
     * 选项增量内部类
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ChoiceDelta {
        /**
         * 选项索引
         */
        private Integer index;

        /**
         * 增量消息
         */
        private Delta delta;

        /**
         * 完成原因
         */
        private String finishReason;

        /**
         * Logprobs
         */
        private Object logprobs;
    }

    /**
     * 增量消息内部类
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Delta {
        /**
         * 角色
         */
        private String role;

        /**
         * 内容
         */
        private String content;

        /**
         * 工具调用
         */
        private List<Object> toolCalls;
    }

    /**
     * 获取第一个选项的内容
     */
    public String getContent() {
        if (choices != null && !choices.isEmpty()
                && choices.get(0).getDelta() != null) {
            return choices.get(0).getDelta().getContent();
        }
        return null;
    }
}
