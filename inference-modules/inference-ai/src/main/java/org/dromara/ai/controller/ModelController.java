package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.bo.LabelBo;
import org.dromara.ai.domain.bo.ModelBo;
import org.dromara.ai.domain.vo.LabelVo;
import org.dromara.ai.domain.vo.ModelVo;
import org.dromara.ai.service.IModelService;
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
 * 模型管理
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/models")
public class ModelController extends BaseController {

    private final IModelService modelService;

    /**
     * 查询模型列表
     */
    @GetMapping("/list")
    public TableDataInfo<ModelVo> list(ModelBo bo, PageQuery pageQuery) {
        return modelService.queryPageList(bo,pageQuery);
    }

    /**
     * 获取模型详细信息
     */
    @GetMapping("/{modelId}")
    public R<ModelVo> getInfo(@PathVariable Long modelId) {
        return R.ok(modelService.selectModelById(modelId));
    }

    /**
     * 新增模型
     */
    @PostMapping
    public R<ModelVo> add(@Validated(AddGroup.class) @RequestBody ModelBo bo) {
        return R.ok(modelService.insertModel(bo));
    }

    /**
     * 修改模型
     */
    @PutMapping
    public R<ModelVo> edit(@Validated(EditGroup.class) @RequestBody ModelBo bo) {
        return R.ok(modelService.updateModel(bo));
    }

    /**
     * 删除模型
     */
    @DeleteMapping("/{modelIds}")
    public R<Void> remove(@PathVariable Long[] modelIds) {
        return toAjax(modelService.deleteModelByIds(modelIds) ? 1 : 0);
    }
    /**
     * 模型下拉框
     */
    @GetMapping("/selectModel")
    public R<List<ModelVo>> selectModel(@RequestParam(value = "name",required = false) String name) {
        ModelBo bo = new ModelBo();
        bo.setName(name);
        return R.ok(modelService.selectModelList(bo));
    }
}
