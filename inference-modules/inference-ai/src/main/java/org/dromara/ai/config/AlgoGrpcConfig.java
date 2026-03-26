package org.dromara.ai.config;

import org.dromara.ai.InferenceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.dromara.ai.InferenceGrpc.newBlockingStub;

/**
 * GrpcConfig
 *
 * @author zhanggaoxue
 * @since 2026-01-26  15:38:04
 */
@Configuration
@EnableConfigurationProperties(value = {AlgoGrpcProperties.class})
public class AlgoGrpcConfig {

    private final AlgoGrpcProperties algoGrpcProperties;

    public AlgoGrpcConfig(AlgoGrpcProperties algoGrpcProperties) {
        this.algoGrpcProperties = algoGrpcProperties;
    }

    @Bean("algoGrpcChannel")
    public ManagedChannel algoGrpcChannel() {
        return ManagedChannelBuilder.forAddress(algoGrpcProperties.getAlgorithm().getHost(), algoGrpcProperties.getAlgorithm().getPort())
            .usePlaintext()
            .build();
    }

    @Bean
    public InferenceGrpc.InferenceBlockingStub inferenceServiceBlockingStub(@Qualifier("algoGrpcChannel") ManagedChannel grpcChannel) {
        return newBlockingStub(grpcChannel);
    }
}
