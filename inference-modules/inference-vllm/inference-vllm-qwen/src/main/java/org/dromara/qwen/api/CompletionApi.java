package org.dromara.qwen.api;

import okhttp3.sse.EventSource;
import org.dromara.qwen.http.QWenHttpClient;
import org.dromara.qwen.model.request.ChatCompletionRequest;
import org.dromara.qwen.model.response.ChatCompletionChunk;
import org.dromara.qwen.model.response.ChatCompletionResponse;
import org.dromara.qwen.util.JsonUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Chat/Completion API
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
public class CompletionApi {

    private static final Logger log = LoggerFactory.getLogger(CompletionApi.class);
    private final QWenHttpClient httpClient;

    public CompletionApi(QWenHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /**
     * Chat Completion - 同步调用
     *
     * @param request Chat Completion 请求
     * @return Chat Completion 响应
     */
    public ChatCompletionResponse chatCompletion(ChatCompletionRequest request) {
        // 确保不是流式模式
        request.setStream(false);

        String requestJson = JsonUtil.toJson(request);
        String responseJson = httpClient.post("/v1/chat/completions", requestJson);
        return JsonUtil.fromJson(responseJson, ChatCompletionResponse.class);
    }

    /**
     * Chat Completion - 异步调用
     *
     * @param request Chat Completion 请求
     * @return CompletableFuture 包装的响应
     */
    public CompletableFuture<ChatCompletionResponse> chatCompletionAsync(ChatCompletionRequest request) {
        // 确保不是流式模式
        request.setStream(false);

        String requestJson = JsonUtil.toJson(request);
        return httpClient.postAsync("/v1/chat/completions", requestJson)
                .thenApply(responseJson -> JsonUtil.fromJson(responseJson, ChatCompletionResponse.class));
    }

    /**
     * Chat Completion - 流式调用
     *
     * @param request   Chat Completion 请求
     * @param onChunk   每个数据块的回调
     * @return EventSource 对象，可用于取消请求
     */
    public EventSource chatCompletionStream(ChatCompletionRequest request,
                                            Consumer<ChatCompletionChunk> onChunk) {
        return chatCompletionStream(request, onChunk,
                error -> log.error("Stream error", error),
                () -> log.debug("Stream completed"));
    }

    /**
     * Chat Completion - 流式调用（完整回调）
     *
     * @param request    Chat Completion 请求
     * @param onChunk    每个数据块的回调
     * @param onError    错误回调
     * @param onComplete 完成回调
     * @return EventSource 对象，可用于取消请求
     */
    public EventSource chatCompletionStream(ChatCompletionRequest request,
                                            Consumer<ChatCompletionChunk> onChunk,
                                            Consumer<Throwable> onError,
                                            Runnable onComplete) {
        // 确保是流式模式
        request.setStream(true);

        String requestJson = JsonUtil.toJson(request);

        return httpClient.postStream("/v1/chat/completions", requestJson,
                data -> {
                    try {
                        ChatCompletionChunk chunk = JsonUtil.fromJson(data, ChatCompletionChunk.class);
                        onChunk.accept(chunk);
                    } catch (Exception e) {
                        log.error("Failed to parse chunk: {}", data, e);
                        onError.accept(e);
                    }
                },
                onError,
                onComplete);
    }

    /**
     * Chat Completion - 流式调用，仅返回内容字符串
     *
     * @param request   Chat Completion 请求
     * @param onContent 内容回调
     * @return EventSource 对象
     */
    public EventSource chatCompletionStreamContent(ChatCompletionRequest request,
                                                   Consumer<String> onContent) {
        return chatCompletionStream(request, chunk -> {
            String content = chunk.getContent();
            if (content != null && !content.isEmpty()) {
                onContent.accept(content);
            }
        });
    }
}
