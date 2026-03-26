package org.dromara.qwen.example;

import okhttp3.sse.EventSource;
import org.dromara.qwen.QWenClient;
import org.dromara.qwen.model.request.*;
import org.dromara.qwen.model.response.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

/**
 * vLLM SDK 使用示例
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
public class QWenClientExample {

    private static final Logger log = LoggerFactory.getLogger(QWenClientExample.class);

    public static void main(String[] args) throws Exception {
        // 创建客户端
        try (QWenClient client = QWenClient.builder()
                .baseUrl("http://192.168.1.253:8000")
                .apiKey("")
                .enableLogging(true)
                .build()) {

            // 1. Tokenize 示例
            tokenizeExample(client);

            // 2. Detokenize 示例
            detokenizeExample(client);

            // 3. Chat Completion 同步示例
            chatCompletionExample(client);

            // 4. Chat Completion 流式示例
            chatCompletionStreamExample(client);

            // 5. Rerank 示例
            rerankExample(client);

        } catch (Exception e) {
            log.error("Error in example", e);
        }
    }

    /**
     * Tokenize 示例
     */
    private static void tokenizeExample(QWenClient client) {
        log.info("=== Tokenize Example ===");

        TokenizeCompletionRequest request = TokenizeCompletionRequest.builder()
                .model("Qwen2-VL-7B-Instruct")
                .prompt("你好，介绍一下你自己")
                .addSpecialTokens(true)
                .returnTokenStrs(true)
                .build();

        TokenizeResponse response = client.tokenize().tokenizeCompletion(request);

        log.info("Token count: {}", response.getCount());
        log.info("Max model len: {}", response.getMaxModelLen());
        log.info("Tokens: {}", response.getTokens());
        log.info("Token strings: {}", response.getTokenStrs());
    }

    /**
     * Detokenize 示例
     */
    private static void detokenizeExample(QWenClient client) {
        log.info("=== Detokenize Example ===");

        DetokenizeRequest request = DetokenizeRequest.builder()
                .model("Qwen2-VL-7B-Instruct")
                .tokens(Arrays.asList(151644, 3187, 151645))
                .build();

        DetokenizeResponse response = client.tokenize().detokenize(request);

        log.info("Decoded text: {}", response.getPrompt());
    }

    /**
     * Chat Completion 同步示例
     */
    private static void chatCompletionExample(QWenClient client) {
        log.info("=== Chat Completion Example ===");

        ChatCompletionRequest request = ChatCompletionRequest.builder()
                .model("Qwen2-VL-7B-Instruct")
                .messages(Arrays.asList(
                        Message.system("你是一个有帮助的AI助手"),
                        Message.user("介绍一下北京的著名景点")
                ))
                .temperature(0.7)
                .maxTokens(1000)
                .build();

        ChatCompletionResponse response = client.completion().chatCompletion(request);

        log.info("Response: {}", response.getContent());
        log.info("Usage: {}", response.getUsage());
    }

    /**
     * Chat Completion 流式示例
     */
    private static void chatCompletionStreamExample(QWenClient client) throws InterruptedException {
        log.info("=== Chat Completion Stream Example ===");

        ChatCompletionRequest request = ChatCompletionRequest.builder()
                .model("Qwen2-VL-7B-Instruct")
                .messages(Arrays.asList(
                        Message.user("写一首关于春天的诗")
                ))
                .temperature(0.8)
                .maxTokens(500)
                .build();

        CountDownLatch latch = new CountDownLatch(1);
        StringBuilder fullContent = new StringBuilder();

        EventSource eventSource = client.completion().chatCompletionStreamContent(
                request,
                content -> {
                    fullContent.append(content);
                    System.out.print(content);
                    System.out.flush();
                }
        );

        // 等待流式输出完成（实际应用中应该监听 onComplete 回调）
        Thread.sleep(10000);
        eventSource.cancel();

        log.info("\n\nFull content: {}", fullContent);
    }

    /**
     * Rerank 示例
     */
    private static void rerankExample(QWenClient client) {
        log.info("=== Rerank Example ===");

        RerankRequest request = RerankRequest.builder()
                .model("BAAI/bge-reranker-base")
                .query("What is the capital of France?")
                .documents(Arrays.asList(
                        "The capital of Brazil is Brasilia.",
                        "The capital of France is Paris.",
                        "Horses and cows are both animals"
                ))
                .topN(2)
                .build();

        RerankResponse response = client.rerank().rerank(request);

        log.info("Rerank results:");
        response.getResults().forEach(result -> {
            log.info("  Index: {}, Score: {}, Text: {}",
                    result.getIndex(),
                    result.getRelevanceScore(),
                    result.getDocument().getText());
        });
    }

    /**
     * 异步调用示例
     */
    private static void asyncExample(QWenClient client) {
        log.info("=== Async Example ===");

        ChatCompletionRequest request = ChatCompletionRequest.builder()
                .model("Qwen2-VL-7B-Instruct")
                .messages(List.of(Message.user("Hello!")))
                .build();

        CompletableFuture<ChatCompletionResponse> future =
                client.completion().chatCompletionAsync(request);

        future.thenAccept(response -> {
            log.info("Async response: {}", response.getContent());
        }).exceptionally(e -> {
            log.error("Async error", e);
            return null;
        });
    }
}
