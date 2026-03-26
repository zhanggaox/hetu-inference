package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.bo.AbilityBo;
import org.dromara.ai.domain.vo.AbilityVo;
import org.dromara.ai.enumeration.AbilityStatus;
import org.dromara.ai.service.IAbilityService;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.validate.AddGroup;
import org.dromara.common.core.validate.EditGroup;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.web.core.BaseController;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 能力管理
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/abilities")
public class AbilityController extends BaseController {

    private final IAbilityService abilityService;

    /**
     * 查询能力列表
     */
    @GetMapping("/list")
    public TableDataInfo<AbilityVo> list(AbilityBo bo, PageQuery pageQuery) {
        return abilityService.queryPageList(bo, pageQuery);
    }

    /**
     * 获取能力详细信息
     */
    @GetMapping("/{abilityId}")
    public R<AbilityVo> getInfo(@PathVariable Long abilityId) {
        return R.ok(abilityService.queryById(abilityId));
    }

    /**
     * 新增能力
     */
    @PostMapping
    public R<AbilityVo> add(@Validated(AddGroup.class) @RequestBody AbilityBo bo) {
        return R.ok(abilityService.insert(bo));
    }

    /**
     * 修改能力
     */
    @PutMapping
    public R<AbilityVo> edit(@Validated(EditGroup.class) @RequestBody AbilityBo bo) {
        return R.ok(abilityService.update(bo));
    }

    /**
     * 删除能力
     */
    @DeleteMapping("/{abilityIds}")
    public R<Void> remove(@PathVariable Long[] abilityIds) {
        abilityService.deleteWithValidByIds(List.of(abilityIds), true);

        return R.ok();
    }

    /**
     * 启用能力
     */
    @PostMapping("/enable/{abilityId}")
    public R<Void> enable(@PathVariable Long abilityId) {
        abilityService.update(new AbilityBo() {{
            setAbilityId(abilityId);
            setStatus(AbilityStatus.ENABLE); // 启用状态
        }});

        return R.ok();
    }

    /**
     * 禁用能力
     */
    @PostMapping("/disable/{abilityId}")
    public R<Void> disable(@PathVariable Long abilityId) {
        abilityService.update(new AbilityBo() {{
            setAbilityId(abilityId);
            setStatus(AbilityStatus.DISABLE); // 禁用状态
        }});

        return R.ok();
    }
    /**
     * 能力下拉框
     */
    @GetMapping("/selectAbility")
    public R<List<AbilityVo>> selectAbility(@RequestParam(value = "name",required = false) String name) {
        AbilityBo abilityBo = new AbilityBo();
        abilityBo.setName(name);
        return R.ok(abilityService.queryList(abilityBo));
    }
}
