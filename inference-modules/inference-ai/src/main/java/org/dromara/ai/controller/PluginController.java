package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.bo.AbilityBo;
import org.dromara.ai.domain.vo.PluginVo;
import org.dromara.ai.plugin.PluginManager;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * PluginController
 *
 * @author zhanggaoxue
 * @since 2026-01-31  15:42:04
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/plugins")
public class PluginController {

    private final PluginManager pluginManager;

    @GetMapping("/list")
    public R<List<PluginVo>> list() {
        return R.ok(pluginManager.getAllPlugins().stream().map(m -> {
            PluginVo vo = new PluginVo();
            vo.setCode(m.getCode());
            vo.setName(m.getName());
            vo.setVersion(m.getVersion());
            return vo;
        }).toList());
    }

    @GetMapping("/reloadPlugins")
    public R<List<PluginVo>> reloadPlugins() {
        pluginManager.reloadPlugins();

        return R.ok(pluginManager.getAllPlugins().stream().map(m -> {
            PluginVo vo = new PluginVo();
            vo.setCode(m.getCode());
            vo.setName(m.getName());
            vo.setVersion(m.getVersion());
            return vo;
        }).toList());
    }

    @GetMapping("/unloadPlugin/{pluginName}")
    public R<List<PluginVo>> unloadPlugin(@PathVariable String pluginName) {
        pluginManager.unloadPlugin(pluginName);

        return R.ok(pluginManager.getAllPlugins().stream().map(m -> {
            PluginVo vo = new PluginVo();
            vo.setCode(m.getCode());
            vo.setName(m.getName());
            vo.setVersion(m.getVersion());
            return vo;
        }).toList());
    }
}
