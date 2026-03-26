package org.dromara.qwen.config;

import lombok.Builder;
import lombok.Data;

import java.time.Duration;

/**
 * vLLM 客户端配置
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
public class QWenClientConfig {

    /**
     * vLLM 服务端地址，例如：http://localhost:8000
     */
    private String baseUrl;

    /**
     * API 密钥，用于认证（可选）
     */
    private String apiKey;

    /**
     * 连接超时时间
     */
    @Builder.Default
    private Duration connectTimeout = Duration.ofSeconds(30);

    /**
     * 读取超时时间
     */
    @Builder.Default
    private Duration readTimeout = Duration.ofMinutes(5);

    /**
     * 写入超时时间
     */
    @Builder.Default
    private Duration writeTimeout = Duration.ofSeconds(30);

    /**
     * 最大重试次数
     */
    @Builder.Default
    private int maxRetries = 3;

    /**
     * 是否启用日志
     */
    @Builder.Default
    private boolean enableLogging = false;

    /**
     * 验证配置
     */
    public void validate() {
        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("baseUrl cannot be null or empty");
        }
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            throw new IllegalArgumentException("baseUrl must start with http:// or https://");
        }
        if (maxRetries < 0) {
            throw new IllegalArgumentException("maxRetries cannot be negative");
        }
    }
}
