package org.dromara.qwen.api;

import org.dromara.qwen.http.QWenHttpClient;
import org.dromara.qwen.model.request.DetokenizeRequest;
import org.dromara.qwen.model.request.TokenizeChatRequest;
import org.dromara.qwen.model.request.TokenizeCompletionRequest;
import org.dromara.qwen.model.response.DetokenizeResponse;
import org.dromara.qwen.model.response.TokenizeResponse;
import org.dromara.qwen.util.JsonUtil;

/**
 * Tokenize/Detokenize API
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
public class TokenizeApi {

    private final QWenHttpClient httpClient;

    public TokenizeApi(QWenHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /**
     * Tokenize - 编码 prompt
     *
     * @param request Tokenize Completion 请求
     * @return Tokenize 响应
     */
    public TokenizeResponse tokenizeCompletion(TokenizeCompletionRequest request) {
        String requestJson = JsonUtil.toJson(request);
        String responseJson = httpClient.post("/tokenize", requestJson);
        return JsonUtil.fromJson(responseJson, TokenizeResponse.class);
    }

    /**
     * Tokenize - 编码 chat messages
     *
     * @param request Tokenize Chat 请求
     * @return Tokenize 响应
     */
    public TokenizeResponse tokenizeChat(TokenizeChatRequest request) {
        String requestJson = JsonUtil.toJson(request);
        String responseJson = httpClient.post("/tokenize", requestJson);
        return JsonUtil.fromJson(responseJson, TokenizeResponse.class);
    }

    /**
     * Detokenize - 解码 token IDs
     *
     * @param request Detokenize 请求
     * @return Detokenize 响应
     */
    public DetokenizeResponse detokenize(DetokenizeRequest request) {
        String requestJson = JsonUtil.toJson(request);
        String responseJson = httpClient.post("/detokenize", requestJson);
        return JsonUtil.fromJson(responseJson, DetokenizeResponse.class);
    }
}
