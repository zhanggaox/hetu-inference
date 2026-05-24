package org.dromara.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * GrpcProperties
 *
 * @author zhanggaoxue
 * @since 2026-01-26  15:36:50
 */
@Data
@ConfigurationProperties(prefix = "grpc")
public class AlgoGrpcProperties {
    /**
     * Grpc服务地址
     */
    private Server server;

    /**
     * Grpc客户端地址
     */
    private Server algorithm;

    /**
     * PtTest Grpc服务地址
     */
    private Server ptTest;

    @Data
    public static class Server {
        private String host;
        private int port;
    }
}
