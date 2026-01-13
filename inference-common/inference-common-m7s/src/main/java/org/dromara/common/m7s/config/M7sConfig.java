package org.dromara.common.m7s.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * M7sConfig
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:09:06
 */
@Configuration
@EnableConfigurationProperties(M7sProperties.class)
public class M7sConfig {

    private final M7sProperties m7sProperties;

    public M7sConfig(M7sProperties m7sProperties) {
        this.m7sProperties = m7sProperties;
    }

    public String getApiBaseUrl() {
        return "http://" + m7sProperties.getIp() + ":" + m7sProperties.getHttpPort();
    }
}
