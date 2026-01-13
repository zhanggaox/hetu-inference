package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.bo.LabelBo;
import org.dromara.ai.domain.vo.LabelVo;
import org.dromara.ai.service.ILabelService;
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
 * 标签管理
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/labels")
public class LabelController extends BaseController {

    private final ILabelService labelService;

    /**
     * 查询标签列表
     */
    @GetMapping("/list")
    public TableDataInfo<LabelVo> list(LabelBo bo, PageQuery pageQuery) {
        return labelService.queryPageList(bo,pageQuery);
    }

    /**
     * 获取标签详细信息
     */
    @GetMapping("/{labelId}")
    public R<LabelVo> getInfo(@PathVariable Long labelId) {
        return R.ok(labelService.selectLabelById(labelId));
    }

    /**
     * 根据模型ID查询标签列表
     */
    @GetMapping("/model/{modelId}")
    public R<List<LabelVo>> listByModelId(@PathVariable Long modelId) {
        List<LabelVo> list = labelService.selectLabelListByModelId(modelId);
        return R.ok(list);
    }

    /**
     * 新增标签
     */
    @PostMapping
    public R<LabelVo> add(@Validated(AddGroup.class) @RequestBody LabelBo bo) {
        return R.ok(labelService.insertLabel(bo));
    }

    /**
     * 修改标签
     */
    @PutMapping
    public R<LabelVo> edit(@Validated(EditGroup.class) @RequestBody LabelBo bo) {
        return R.ok(labelService.updateLabel(bo));
    }

    /**
     * 删除标签
     */
    @DeleteMapping("/{labelIds}")
    public R<Void> remove(@PathVariable Long[] labelIds) {
        labelService.deleteLabelByIds(labelIds);
        return R.ok();
    }

    @GetMapping("/selectLabel")
    public R<List<LabelVo>> selectLabel() {
        return R.ok(labelService.selectLabel());
    }
}
