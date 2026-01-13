package org.dromara.ai.plugin.runner;

import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.plugin.AiPlugin;
import org.dromara.ai.plugin.PluginManager;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Collection;

/**
 * LoadPluginRunner 项目启动初始化插件
 *
 * @author zhanggaoxue
 * @since 2025-11-25  14:18:10
 */
@Slf4j
@Component
public class LoadPluginRunner implements ApplicationRunner {

    private final PluginManager pluginManager;

    public LoadPluginRunner(PluginManager pluginManager) {
        this.pluginManager = pluginManager;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        // 加载插件
        pluginManager.loadPlugins();

        // 显示已加载的插件
        Collection<AiPlugin> plugins = pluginManager.getAllPlugins();
        if (plugins.isEmpty()) {
            log.info("未找到任何插件");
        } else {
            log.info("已加载 {} 个插件:", plugins.size());
            for (AiPlugin plugin : plugins) {
                log.info("  - {} (版本: {})", plugin.getName(), plugin.getVersion());
            }
        }

        log.info("插件初始化成功");
    }
}
