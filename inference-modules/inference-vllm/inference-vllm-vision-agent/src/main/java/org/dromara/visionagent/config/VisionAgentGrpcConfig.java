package org.dromara.visionagent.config;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import com.ai_service.v1.VisionAgentServiceGrpc;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static com.ai_service.v1.VisionAgentServiceGrpc.newBlockingStub;

/**
 * VisionAgentGrpcConfig
 *
 * @author zhanggaoxue
 * @since 2026-01-26  15:38:04
 */
@Configuration
@EnableConfigurationProperties(value = {VisionAgentGrpcProperties.class})
public class VisionAgentGrpcConfig {

    private final VisionAgentGrpcProperties visionAgentGrpcProperties;

    public VisionAgentGrpcConfig(VisionAgentGrpcProperties visionAgentGrpcProperties) {
        this.visionAgentGrpcProperties = visionAgentGrpcProperties;
    }

    @Bean("visionAgentGrpcChannel")
    public ManagedChannel visionAgentGrpcChannel() {
        return ManagedChannelBuilder.forAddress(visionAgentGrpcProperties.getVisionAgent().getHost(), visionAgentGrpcProperties.getVisionAgent().getPort())
            .usePlaintext()
            .build();
    }

    @Bean
    public VisionAgentServiceGrpc.VisionAgentServiceBlockingStub visionAgentServiceBlockingStub(@Qualifier("visionAgentGrpcChannel") ManagedChannel grpcChannel) {
        return newBlockingStub(grpcChannel);
    }
}
