package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.bo.SceneAbilityBo;
import org.dromara.ai.domain.bo.SceneBo;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.service.ISceneService;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.validate.AddGroup;
import org.dromara.common.core.validate.EditGroup;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.web.core.BaseController;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 场景管理
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/scenes")
public class SceneController extends BaseController {

    private final ISceneService sceneService;

    /**
     * 查询场景列表
     */
    @GetMapping("/list")
    public TableDataInfo<SceneVo> list(SceneBo bo, PageQuery pageQuery) {
        return sceneService.queryPageList(bo,pageQuery);
    }

    /**
     * 获取场景详细信息
     */
    @GetMapping("/{sceneId}")
    public R<SceneVo> getInfo(@PathVariable Long sceneId) {
        return R.ok(sceneService.queryById(sceneId));
    }

    /**
     * 新增场景
     */
    @PostMapping
    public R<SceneVo> add(@Validated(AddGroup.class) @RequestBody SceneBo bo) {
        return R.ok(sceneService.insert(bo));
    }

    /**
     * 修改场景
     */
    @PutMapping
    public R<SceneVo> edit(@Validated(EditGroup.class) @RequestBody SceneBo bo) {
        return R.ok(sceneService.update(bo));
    }

    /**
     * 删除场景
     */
    @DeleteMapping("/{sceneIds}")
    public R<Void> remove(@PathVariable Long[] sceneIds) {
        return toAjax(sceneService.deleteWithValidByIds(List.of(sceneIds), true) ? 1 : 0);
    }

    /**
     * 启用场景
     */
    @PostMapping("/enable/{sceneId}")
    public R<Void> enable(@PathVariable Long sceneId) {
        sceneService.update(new SceneBo() {{
            setSceneId(sceneId);
            setStatus(org.dromara.ai.enumeration.SceneStatus.ENABLE); // 启用状态
        }});

        return R.ok();
    }

    /**
     * 禁用场景
     */
    @PostMapping("/disable/{sceneId}")
    public R<Void> disable(@PathVariable Long sceneId) {
        sceneService.update(new SceneBo() {{
            setSceneId(sceneId);
            setStatus(org.dromara.ai.enumeration.SceneStatus.DISABLE); // 禁用状态
        }});

        return R.ok();
    }

    /**
     * 批量绑定能力
     */
    @PostMapping("/bindAbility/{sceneId}")
    public R<Void> bindAbility(@PathVariable Long sceneId, @RequestBody List<Long> abilityIds) {
        return toAjax(sceneService.batchSaveSceneAbility(sceneId, abilityIds.stream().map(abilityId -> new SceneAbilityBo() {{
            setSceneId(sceneId);
            setAbilityId(abilityId);
        }}).collect(Collectors.toList())) ? 1 : 0);
    }

    /**
     * 解绑所有能力
     */
    @PostMapping("/unbindAbility/{sceneId}")
    public R<Void> unbindAbility(@PathVariable Long sceneId) {
        return toAjax(sceneService.deleteSceneAbilityBySceneId(sceneId) ? 1 : 0);
    }
}
