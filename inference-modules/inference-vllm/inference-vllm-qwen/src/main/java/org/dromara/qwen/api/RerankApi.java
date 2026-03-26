package org.dromara.qwen.api;

import org.dromara.qwen.http.QWenHttpClient;
import org.dromara.qwen.model.request.RerankRequest;
import org.dromara.qwen.model.request.ScoreRequest;
import org.dromara.qwen.model.response.RerankResponse;
import org.dromara.qwen.model.response.ScoreResponse;
import org.dromara.qwen.util.JsonUtil;

/**
 * Score/Rerank API
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
public class RerankApi {

    private final QWenHttpClient httpClient;

    public RerankApi(QWenHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /**
     * Score - 文本相关性打分
     *
     * @param request Score 请求
     * @return Score 响应
     */
    public ScoreResponse score(ScoreRequest request) {
        String requestJson = JsonUtil.toJson(request);
        String responseJson = httpClient.post("/score", requestJson);
        return JsonUtil.fromJson(responseJson, ScoreResponse.class);
    }

    /**
     * Rerank - 文档重排序
     *
     * @param request Rerank 请求
     * @return Rerank 响应
     */
    public RerankResponse rerank(RerankRequest request) {
        String requestJson = JsonUtil.toJson(request);
        String responseJson = httpClient.post("/v1/rerank", requestJson);
        return JsonUtil.fromJson(responseJson, RerankResponse.class);
    }
}
