package org.dromara.ai.config;

import org.dromara.ai.plugin.PluginManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * PluginConfig 插件配置类
 *
 * @author zhanggaoxue
 * @since 2025-11-24  15:48:48
 */
@Configuration
public class PluginConfig {

    /**
     * 插件管理器Bean
     *
     * @return PluginManager实例
     */
    @Bean
    public PluginManager pluginManager() {
        return new PluginManager();
    }
}
