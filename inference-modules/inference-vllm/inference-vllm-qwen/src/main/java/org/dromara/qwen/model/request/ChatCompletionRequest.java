package org.dromara.qwen.model.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Chat Completion 请求
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatCompletionRequest {

    // ========== 必填字段 ==========

    /**
     * 模型名称
     */
    private String model;

    /**
     * 消息列表
     */
    private List<Message> messages;

    // ========== 采样/生成控制 ==========

    /**
     * 温度参数 (0.0-2.0)
     */
    private Double temperature;

    /**
     * Top-p 采样
     */
    private Double topP;

    /**
     * Top-k 采样
     */
    private Integer topK;

    /**
     * Min-p 采样
     */
    private Double minP;

    /**
     * 最大生成 token 数
     */
    private Integer maxTokens;

    /**
     * 最大完成 token 数（别名）
     */
    private Integer maxCompletionTokens;

    /**
     * 最小生成 token 数
     */
    private Integer minTokens;

    /**
     * 停止词
     */
    private List<String> stop;

    /**
     * 停止 token IDs
     */
    private List<Integer> stopTokenIds;

    /**
     * 忽略 EOS token
     */
    private Boolean ignoreEos;

    /**
     * 在输出中包含停止字符串
     */
    private Boolean includeStopStrInOutput;

    /**
     * 返回候选数量
     */
    private Integer n;

    /**
     * Best of（从 n 个候选中选最好的）
     */
    private Integer bestOf;

    // ========== 处罚项 ==========

    /**
     * 频率处罚
     */
    private Double frequencyPenalty;

    /**
     * 存在处罚
     */
    private Double presencePenalty;

    /**
     * 重复处罚
     */
    private Double repetitionPenalty;

    /**
     * 长度处罚
     */
    private Double lengthPenalty;

    // ========== 流式 ==========

    /**
     * 是否流式输出
     */
    private Boolean stream;

    /**
     * 流式选项
     */
    private StreamOptions streamOptions;

    // ========== 日志与可解释性 ==========

    /**
     * 是否返回 logprobs
     */
    private Boolean logprobs;

    /**
     * Top logprobs 数量
     */
    private Integer topLogprobs;

    /**
     * 是否返回 prompt 的 logprobs
     */
    private Boolean promptLogprobs;

    /**
     * 返回 token IDs
     */
    private Boolean returnTokenIds;

    /**
     * 以 token IDs 形式返回 tokens
     */
    private Boolean returnTokensAsTokenIds;

    // ========== 工具调用 ==========

    /**
     * 工具列表
     */
    private List<Object> tools;

    /**
     * 工具选择策略
     */
    private Object toolChoice;

    /**
     * 是否并行调用工具
     */
    private Boolean parallelToolCalls;

    // ========== 模板/渲染与多模态 ==========

    /**
     * 自定义 chat 模板
     */
    private String chatTemplate;

    /**
     * Chat 模板参数
     */
    private Map<String, Object> chatTemplateKwargs;

    /**
     * 是否添加生成提示
     */
    private Boolean addGenerationPrompt;

    /**
     * 继续最后一条消息
     */
    private Boolean continueFinalMessage;

    /**
     * 多模态处理器参数
     */
    private Map<String, Object> mmProcessorKwargs;

    // ========== 资源与调度 ==========

    /**
     * 优先级
     */
    private Integer priority;

    /**
     * 截断 prompt tokens
     */
    private Integer truncatePromptTokens;

    /**
     * 随机种子
     */
    private Integer seed;

    /**
     * 用户标识
     */
    private String user;

    // ========== 结构化输出 ==========

    /**
     * 响应格式
     */
    private ResponseFormat responseFormat;

    /**
     * 结构化输出
     */
    private Object structuredOutputs;

    /**
     * Logit bias
     */
    private Map<String, Double> logitBias;

    /**
     * 流式选项内部类
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StreamOptions {
        private Boolean includeUsage;
    }

    /**
     * 响应格式内部类
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResponseFormat {
        private String type; // text, json_object, json_schema
        private Object jsonSchema;
    }
}
