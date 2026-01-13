package org.dromara.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * EngineProperties
 *
 * @author zhanggaoxue
 * @since 2025-10-23  15:06:45
 */
@Data
@ConfigurationProperties(prefix = "engine")
public class EngineProperties {
    /**
     * 引擎 Id
     */
    private String id;

    /**
     * 引擎名称
     */
    private String name;
}
