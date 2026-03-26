package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.bo.ModelVersionBo;
import org.dromara.ai.domain.vo.ModelVersionVo;
import org.dromara.ai.service.IModelVersionService;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.validate.AddGroup;
import org.dromara.common.core.validate.EditGroup;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.web.core.BaseController;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 模型版本管理
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/model/versions")
public class ModelVersionController extends BaseController {

    private final IModelVersionService modelVersionService;

    /**
     * 查询模型版本列表
     */
    @GetMapping("/list")
    public TableDataInfo<ModelVersionVo> list(ModelVersionBo bo, PageQuery pageQuery) {
        return modelVersionService.queryPageList(bo, pageQuery);
    }

    /**
     * 获取模型版本详细信息
     */
    @GetMapping("/{mvId}")
    public R<ModelVersionVo> getInfo(@PathVariable Long mvId) {
        return R.ok(modelVersionService.selectModelVersionById(mvId));
    }

    /**
     * 新增模型版本
     */
    @PostMapping(value = "/add", consumes = "multipart/form-data")
    public R<ModelVersionVo> add(
        @RequestParam("bo") String boJson,
        @RequestParam(value = "file") MultipartFile file) {
        ModelVersionBo bo = JsonUtils.parseObject(boJson, ModelVersionBo.class);
        return R.ok(modelVersionService.insertModelVersion(bo, file));
    }

    /**
     * 修改模型版本
     */
    @PutMapping(value = "/edit", consumes = "multipart/form-data")
    public R<ModelVersionVo> edit(
        @RequestParam("bo") String boJson,
        @RequestParam(value = "file", required = false) MultipartFile file) {
        ModelVersionBo bo = JsonUtils.parseObject(boJson, ModelVersionBo.class);
        return R.ok(modelVersionService.updateModelVersion(bo, file));
    }

    /**
     * 删除模型版本
     */
    @DeleteMapping("/{mvIds}")
    public R<Void> remove(@PathVariable Long[] mvIds) {
        modelVersionService.deleteModelVersionByIds(mvIds);
        return R.ok();
    }

    /**
     * 部署模型版本
     */
    @PostMapping("/deploy/{mvId}")
    public R<Void> deploy(@PathVariable Long mvId) {
        modelVersionService.deployModelVersion(mvId);
        return R.ok();
    }

    /**
     * 取消部署模型版本
     */
    @PostMapping("/undeploy/{mvId}")
    public R<Void> undeploy(@PathVariable Long mvId) {
        modelVersionService.undeployModelVersion(mvId);
        return R.ok();
    }
}
