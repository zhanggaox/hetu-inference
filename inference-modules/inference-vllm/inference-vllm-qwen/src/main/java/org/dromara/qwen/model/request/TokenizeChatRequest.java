package org.dromara.qwen.model.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Tokenize Chat 请求（针对 messages 形式）
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class TokenizeChatRequest {

    /**
     * 模型名称
     */
    private String model;

    /**
     * Chat 消息列表
     */
    private List<Message> messages;

    /**
     * 是否在模板末尾追加生成提示段
     */
    @Builder.Default
    private Boolean addGenerationPrompt = true;

    /**
     * 让最后一条消息保持开放式（用于 prefill）
     */
    @Builder.Default
    private Boolean continueFinalMessage = false;

    /**
     * 是否添加特殊 token
     */
    @Builder.Default
    private Boolean addSpecialTokens = false;

    /**
     * 是否返回 token 字符串表示
     */
    @Builder.Default
    private Boolean returnTokenStrs = false;

    /**
     * 自定义 chat 模板
     */
    private String chatTemplate;

    /**
     * Chat 模板参数
     */
    private Map<String, Object> chatTemplateKwargs;

    /**
     * 工具列表
     */
    private List<Object> tools;

    /**
     * 多模态处理器参数
     */
    private Map<String, Object> mmProcessorKwargs;
}
