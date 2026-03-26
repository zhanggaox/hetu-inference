package org.dromara.qwen.model.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Chat 消息模型
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Message {

    /**
     * 消息角色：system, user, assistant, tool
     */
    private String role;

    /**
     * 消息内容，可以是字符串或 ContentPart 列表
     */
    private Object content;

    /**
     * 消息名称（可选）
     */
    private String name;

    /**
     * 工具调用（可选）
     */
    private List<ToolCall> toolCalls;

    /**
     * 工具调用 ID（可选）
     */
    private String toolCallId;

    /**
     * 创建简单文本消息
     */
    public static Message of(String role, String content) {
        return Message.builder()
                .role(role)
                .content(content)
                .build();
    }

    /**
     * 创建用户消息
     */
    public static Message user(String content) {
        return of("user", content);
    }

    /**
     * 创建系统消息
     */
    public static Message system(String content) {
        return of("system", content);
    }

    /**
     * 创建助手消息
     */
    public static Message assistant(String content) {
        return of("assistant", content);
    }

    /**
     * 工具调用内部类
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ToolCall {
        private String id;
        private String type;
        private Function function;

        @Data
        @Builder
        @NoArgsConstructor
        @AllArgsConstructor
        public static class Function {
            private String name;
            private String arguments;
        }
    }
}
