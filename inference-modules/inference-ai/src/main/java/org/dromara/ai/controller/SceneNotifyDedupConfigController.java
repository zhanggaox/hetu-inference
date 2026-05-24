package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.SceneNotifyDedupConfig;
import org.dromara.ai.service.ISceneNotifyDedupConfigService;
import org.dromara.common.core.domain.R;
import org.dromara.common.web.core.BaseController;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 场景告警去重配置Controller
 *
 * @author zhanggaoxue
 * @since 2026-04-24
 */
@Validated
@RequiredArgsConstructor
@RestController
@RequestMapping("/ai/scene/dedup-config")
public class SceneNotifyDedupConfigController extends BaseController {

    private final ISceneNotifyDedupConfigService dedupConfigService;

    /**
     * 查询场景的去重配置
     */
    @GetMapping("/{sceneId}")
    public R<SceneNotifyDedupConfig> getConfig(@PathVariable Long sceneId) {
        SceneNotifyDedupConfig config = dedupConfigService.getBySceneId(sceneId);
        return R.ok(config);
    }

    /**
     * 保存或更新配置
     */
    @PostMapping
    public R<Void> saveConfig(@Validated @RequestBody SceneNotifyDedupConfig config) {
        boolean success = dedupConfigService.saveOrUpdateConfig(config);
        return success ? R.ok() : R.fail("保存失败");
    }

    /**
     * 删除配置
     */
    @DeleteMapping("/{sceneId}")
    public R<Void> deleteConfig(@PathVariable Long sceneId) {
        boolean success = dedupConfigService.deleteBySceneId(sceneId);
        return success ? R.ok() : R.fail("删除失败");
    }

    /**
     * 查询所有启用的配置
     */
    @GetMapping("/enabled")
    public R<List<SceneNotifyDedupConfig>> listEnabledConfigs() {
        List<SceneNotifyDedupConfig> configs = dedupConfigService.listEnabledConfigs();
        return R.ok(configs);
    }

    /**
     * 手动刷新缓存
     */
    @PostMapping("/refresh-cache")
    public R<Void> refreshCache() {
        dedupConfigService.refreshCache();
        return R.ok("缓存刷新成功");
    }
}
