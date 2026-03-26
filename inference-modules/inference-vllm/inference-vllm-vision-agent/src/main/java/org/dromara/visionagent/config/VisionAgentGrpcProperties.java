package org.dromara.visionagent.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * VisionAgentGrpcProperties
 *
 * @author zhanggaoxue
 * @since 2026-01-26  15:36:50
 */
@Data
@ConfigurationProperties(prefix = "grpc")
public class VisionAgentGrpcProperties {
    /**
     * Grpc服务地址
     */
    private Server visionAgent;

    @Data
    public static class Server {
        private String host;
        private int port;
    }
}
