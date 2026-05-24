package org.dromara.ai.config;

import infer.InferServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import org.dromara.ai.InferenceGrpc;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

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

    // -----------------  algoGrpc  -----------------
    @Bean("algoGrpcChannel")
    public ManagedChannel algoGrpcChannel() {
        return ManagedChannelBuilder.forAddress(algoGrpcProperties.getAlgorithm().getHost(), algoGrpcProperties.getAlgorithm().getPort())
            .usePlaintext()
            .build();
    }

    @Bean
    public InferenceGrpc.InferenceBlockingStub inferenceServiceBlockingStub(@Qualifier("algoGrpcChannel") ManagedChannel grpcChannel) {
        return org.dromara.ai.InferenceGrpc.newBlockingStub(grpcChannel);
    }

    // -----------------  end  -----------------

    // -----------------  pt test grpc  -----------------

    @Bean("ptTestGrpcChannel")
    public ManagedChannel ptTestGrpcChannel() {
        return ManagedChannelBuilder.forAddress(algoGrpcProperties.getPtTest().getHost(), algoGrpcProperties.getPtTest().getPort())
            .usePlaintext()
            .build();
    }

    @Bean
    public InferServiceGrpc.InferServiceBlockingStub ptTestServiceBlockingStub(@Qualifier("ptTestGrpcChannel") ManagedChannel grpcChannel) {
        return infer.InferServiceGrpc.newBlockingStub(grpcChannel);
    }

    // -----------------  end  -----------------
}
