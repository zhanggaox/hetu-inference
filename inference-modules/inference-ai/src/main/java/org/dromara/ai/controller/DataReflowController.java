package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.vo.DataReflowTaskVo;
import org.dromara.ai.service.IDataReflowTaskService;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.web.bind.annotation.*;

/**
 * 数据回流任务Controller
 *
 * @author zhanggaoxue
 * @since 2026-04-27
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/dataReflow")
public class DataReflowController {

    private final IDataReflowTaskService dataReflowTaskService;

    /**
     * 分页查询数据回流任务列表
     */
    @GetMapping("/list")
    public TableDataInfo<DataReflowTaskVo> list(DataReflowTaskVo bo, PageQuery pageQuery) {
        return dataReflowTaskService.queryPageList(bo, pageQuery);
    }

    /**
     * 获取数据回流任务详情
     */
    @GetMapping("/{id}")
    public R<DataReflowTaskVo> getInfo(@PathVariable Long id) {
        return R.ok(dataReflowTaskService.getById(id));
    }

    /**
     * 更新处理状态
     *
     * @param id          任务ID
     * @param isProcessed 是否已处理：0-未处理 1-已处理
     * @return 结果
     */
    @PutMapping("/updateProcessed/{id}")
    public R<Void> updateProcessed(@PathVariable Long id, @RequestParam String isProcessed) {
        dataReflowTaskService.updateProcessed(id, isProcessed);
        return R.ok();
    }

    /**
     * 手动创建并执行数据回流任务
     *
     * @param startTime 开始时间（格式：yyyy-MM-dd HH:mm:ss）
     * @param endTime   结束时间（格式：yyyy-MM-dd HH:mm:ss）
     * @return 任务ID
     */
    @PostMapping("/createAndExecute")
    public R<Long> createAndExecute(
        @RequestParam String startTime,
        @RequestParam String endTime
    ) {
        Long taskId = dataReflowTaskService.createAndExecuteTask(startTime, endTime);
        return R.ok(taskId);
    }
}
