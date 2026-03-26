package org.dromara.qwen;

import org.dromara.qwen.api.CompletionApi;
import org.dromara.qwen.api.RerankApi;
import org.dromara.qwen.api.TokenizeApi;
import org.dromara.qwen.config.QWenClientConfig;
import org.dromara.qwen.http.QWenHttpClient;

/**
 * vLLM SDK 主入口
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
public class QWenClient implements AutoCloseable {

    private final QWenClientConfig config;
    private final QWenHttpClient httpClient;

    private final TokenizeApi tokenizeApi;
    private final CompletionApi completionApi;
    private final RerankApi rerankApi;

    private QWenClient(QWenClientConfig config) {
        this.config = config;
        this.config.validate();

        this.httpClient = new QWenHttpClient(config);
        this.tokenizeApi = new TokenizeApi(httpClient);
        this.completionApi = new CompletionApi(httpClient);
        this.rerankApi = new RerankApi(httpClient);
    }

    /**
     * 创建构建器
     *
     * @return 构建器实例
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 快速创建客户端（仅需 baseUrl）
     *
     * @param baseUrl vLLM 服务端地址
     * @return VllmClient 实例
     */
    public static QWenClient create(String baseUrl) {
        return builder().baseUrl(baseUrl).build();
    }

    /**
     * 快速创建客户端（baseUrl + apiKey）
     *
     * @param baseUrl vLLM 服务端地址
     * @param apiKey  API 密钥
     * @return VllmClient 实例
     */
    public static QWenClient create(String baseUrl, String apiKey) {
        return builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey)
                .build();
    }

    /**
     * 获取 Tokenize API
     */
    public TokenizeApi tokenize() {
        return tokenizeApi;
    }

    /**
     * 获取 Completion API
     */
    public CompletionApi completion() {
        return completionApi;
    }

    /**
     * 获取 Rerank API
     */
    public RerankApi rerank() {
        return rerankApi;
    }

    /**
     * 获取配置
     */
    public QWenClientConfig getConfig() {
        return config;
    }

    /**
     * 获取 HTTP 客户端
     */
    public QWenHttpClient getHttpClient() {
        return httpClient;
    }

    @Override
    public void close() {
        if (httpClient != null) {
            httpClient.close();
        }
    }

    /**
     * 构建器
     */
    public static class Builder {
        private final  QWenClientConfig.QWenClientConfigBuilder configBuilder = QWenClientConfig.builder();

        public Builder baseUrl(String baseUrl) {
            configBuilder.baseUrl(baseUrl);
            return this;
        }

        public Builder apiKey(String apiKey) {
            configBuilder.apiKey(apiKey);
            return this;
        }

        public Builder connectTimeout(java.time.Duration timeout) {
            configBuilder.connectTimeout(timeout);
            return this;
        }

        public Builder readTimeout(java.time.Duration timeout) {
            configBuilder.readTimeout(timeout);
            return this;
        }

        public Builder writeTimeout(java.time.Duration timeout) {
            configBuilder.writeTimeout(timeout);
            return this;
        }

        public Builder maxRetries(int maxRetries) {
            configBuilder.maxRetries(maxRetries);
            return this;
        }

        public Builder enableLogging(boolean enable) {
            configBuilder.enableLogging(enable);
            return this;
        }

        public QWenClient build() {
            return new QWenClient(configBuilder.build());
        }
    }
}
