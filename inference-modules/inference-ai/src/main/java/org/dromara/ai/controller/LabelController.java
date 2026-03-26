package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.bo.LabelBo;
import org.dromara.ai.domain.vo.LabelImportVo;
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
import java.util.ArrayList;
import jakarta.servlet.http.HttpServletResponse;
import org.dromara.common.excel.core.ExcelResult;
import org.dromara.common.excel.utils.ExcelUtil;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;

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
    public R<List<LabelVo>> selectLabel(@RequestParam(value = "className",required = false) String className) {
        return R.ok(labelService.selectLabel(className));
    }

    /**
     * 导入数据
     *
     * @param file          导入文件
     * @param updateSupport 是否更新已存在数据
     */
    @Log(title = "标签管理", businessType = BusinessType.IMPORT)
    @PostMapping(value = "/importData", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<Void> importData(@RequestPart("file") MultipartFile file, boolean updateSupport) throws Exception {
        ExcelResult<LabelImportVo> result = ExcelUtil.importExcel(file.getInputStream(), LabelImportVo.class, true);
        return R.ok(labelService.importLabel(result.getList(), updateSupport));
    }

    /**
     * 获取导入模板
     */
    @PostMapping("/importTemplate")
    public void importTemplate(HttpServletResponse response) {
        ExcelUtil.exportExcel(new ArrayList<>(), "标签数据", LabelImportVo.class, response);
    }
}
