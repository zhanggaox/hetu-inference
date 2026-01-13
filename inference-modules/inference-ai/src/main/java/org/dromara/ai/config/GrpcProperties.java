package org.dromara.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * GrpcProperties
 *
 * @author zhanggaoxue
 * @since 2025-08-26  14:26:46
 */
@Data
@ConfigurationProperties(prefix = "grpc")
public class GrpcProperties {
    /**
     * Grpc服务地址
     */
    private Server server;

    /**
     * Grpc客户端地址
     */
    private Server algorithm;

    @Data
    public static class Server {
        private String host;
        private int port;
    }
}
