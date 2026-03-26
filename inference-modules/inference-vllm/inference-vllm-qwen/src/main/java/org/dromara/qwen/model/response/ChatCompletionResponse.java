package org.dromara.qwen.model.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.dromara.qwen.model.request.Message;

import java.util.List;

/**
 * Chat Completion 响应
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatCompletionResponse {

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
    private List<Choice> choices;

    /**
     * Token 使用统计
     */
    private Usage usage;

    /**
     * 系统指纹
     */
    private String systemFingerprint;

    /**
     * 选项内部类
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Choice {
        /**
         * 选项索引
         */
        private Integer index;

        /**
         * 消息
         */
        private Message message;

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
     * 获取第一个选项的消息内容
     */
    public String getContent() {
        if (choices != null && !choices.isEmpty() && choices.get(0).getMessage() != null) {
            Object content = choices.get(0).getMessage().getContent();
            return content != null ? content.toString() : null;
        }
        return null;
    }
}
