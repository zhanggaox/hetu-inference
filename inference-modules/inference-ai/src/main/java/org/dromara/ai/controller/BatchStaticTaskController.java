package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.bo.BatchStaticAnalysisBo;
import org.dromara.ai.domain.bo.BatchStaticTaskBo;
import org.dromara.ai.domain.vo.BatchStaticTaskItemVo;
import org.dromara.ai.domain.vo.BatchStaticTaskVo;
import org.dromara.ai.service.IBatchStaticAnalysisService;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 批量静态分析任务管理
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/batch-static-tasks")
public class BatchStaticTaskController {

    private final IBatchStaticAnalysisService batchStaticAnalysisService;

    /**
     * 查询批量任务列表
     *
     * @param bo        查询条件
     * @param pageQuery 分页参数
     * @return 任务列表
     */
    @GetMapping("/list")
    public TableDataInfo<BatchStaticTaskVo> list(@Validated BatchStaticTaskBo bo, PageQuery pageQuery) {
        return batchStaticAnalysisService.queryPageList(bo, pageQuery);
    }

    /**
     * 查询批量任务详情
     *
     * @param batchTaskId 任务ID
     * @return 任务详情
     */
    @GetMapping("/{batchTaskId}")
    public R<BatchStaticTaskVo> getInfo(@PathVariable Long batchTaskId) {
        BatchStaticTaskVo vo = batchStaticAnalysisService.queryById(batchTaskId);
        if (vo == null) {
            return R.fail("任务不存在");
        }
        return R.ok(vo);
    }

    /**
     * 查询任务子项列表
     *
     * @param batchTaskId 任务ID
     * @return 子项列表
     */
    @GetMapping("/{batchTaskId}/items")
    public R<List<BatchStaticTaskItemVo>> getItems(@PathVariable Long batchTaskId) {
        try {
            List<BatchStaticTaskItemVo> items = batchStaticAnalysisService.queryItemList(batchTaskId);
            return R.ok(items);
        } catch (RuntimeException e) {
            log.error("查询任务子项失败", e);
            return R.fail(e.getMessage());
        }
    }

    /**
     * 删除批量任务
     *
     * @param batchTaskId 任务ID
     * @return 删除结果
     */
    @DeleteMapping("/{batchTaskId}")
    public R<Void> remove(@PathVariable Long batchTaskId) {
        try {
            Boolean result = batchStaticAnalysisService.deleteById(batchTaskId);
            if (result) {
                return R.ok();
            } else {
                return R.fail("删除失败");
            }
        } catch (RuntimeException e) {
            log.error("删除任务失败", e);
            return R.fail(e.getMessage());
        }
    }

    /**
     * 批量静态分析 (支持图片和视频混合)
     */
    @PostMapping("/batch/static-analysis")
    public R<Void> batchStaticAnalysis(@RequestPart("file") MultipartFile zipFile, BatchStaticAnalysisBo bo) {
        batchStaticAnalysisService.createBatchTask(zipFile,bo);
        return R.ok();
    }

}
