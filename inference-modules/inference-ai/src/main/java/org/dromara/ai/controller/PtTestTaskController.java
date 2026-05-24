package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.bo.PtTestTaskBo;
import org.dromara.ai.domain.vo.PtFileDirVo;
import org.dromara.ai.domain.vo.PtOutputFileVo;
import org.dromara.ai.domain.vo.PtTestTaskVo;
import org.dromara.ai.service.IPtTestTaskService;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * PT权重测试
 *
 * @author zhanggaoxue
 * @since 2026-04-13
 */
@RestController
@RequestMapping("/pt-test")
@RequiredArgsConstructor
public class PtTestTaskController {

    private final IPtTestTaskService ptTestTaskService;

    /**
     * 创建测试任务
     */
    @PostMapping("/create")
    public R<Void> createTask(@Validated @RequestBody PtTestTaskBo bo) {
        Long taskId = ptTestTaskService.createTestTask(bo);
        return R.ok();
    }

    /**
     * 查询任务列表
     */
    @GetMapping("/list")
    public TableDataInfo<PtTestTaskVo> list(PtTestTaskBo bo, PageQuery pageQuery) {
        return ptTestTaskService.queryPageList(bo, pageQuery);
    }

    /**
     * 查询任务详情
     */
    @GetMapping("/{taskId}")
    public R<PtTestTaskVo> getInfo(@PathVariable Long taskId) {
        return R.ok(ptTestTaskService.queryById(taskId));
    }

    /**
     * 获取目录结构
     *
     * @param fileType 文件类型: folder-仅返回文件夹, pt-返回文件夹及.pt文件
     * @param modelDir 模型目录(可选,不传则使用默认目录)
     * @return 目录结构列表
     */
    @GetMapping("/directory-structure")
    public R<List<PtFileDirVo>> getDirectoryStructure(
            @RequestParam(required = false) String fileType,
            @RequestParam(required = false) String modelDir) {
        return R.ok(ptTestTaskService.getDirectoryStructure(fileType, modelDir));
    }

    /**
     * 获取输出目录下的文件列表
     *
     * @param outputDir 输出目录路径
     * @return 文件列表
     */
    @GetMapping("/output-files")
    public R<List<PtOutputFileVo>> getOutputFiles(@RequestParam String outputDir) {
        return R.ok(ptTestTaskService.getOutputFiles(outputDir));
    }

    /**
     * 取消任务
     */
    @PostMapping("/cancel/{taskId}")
    public R<Void> cancelTask(@PathVariable Long taskId) {
        return ptTestTaskService.cancelTask(taskId) ? R.ok() : R.fail("取消失败");
    }

    /**
     * 删除任务
     */
    @DeleteMapping("/{taskId}")
    public R<Void> deleteTask(@PathVariable Long taskId) {
        return ptTestTaskService.deleteTask(taskId) ? R.ok() : R.fail("删除失败");
    }
}
