package org.dromara.visionagent.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.visionagent.domain.bo.BatchUrlDetectBo;
import org.dromara.visionagent.domain.bo.DetectBo;
import org.dromara.visionagent.domain.bo.TaskQueryBo;
import org.dromara.visionagent.domain.vo.VllmDetectTaskDetailVo;
import org.dromara.visionagent.domain.vo.VllmDetectTaskVo;
import org.dromara.visionagent.service.ExampleService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * ExampleController
 *
 * @author zhanggaoxue
 * @since 2026-02-26  10:06:09
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/examples")
public class ExampleController {

    private final ExampleService exampleService;

    @PostMapping(value = "/vision-agent/detect", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<Long> detect(@RequestPart("file") MultipartFile file, DetectBo bo) {
        return R.ok(exampleService.detect(file, bo));
    }

    @GetMapping(value = "/vision-agent/progress/{taskId}", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter subscribeProgress(@PathVariable Long taskId) {
        return exampleService.subscribeProgress(taskId);
    }

    @GetMapping("/vision-agent/result/{taskId}")
    public R<List<String>> getTaskResults(@PathVariable Long taskId) {
        return R.ok(exampleService.getTaskResults(taskId));
    }

    // ======================== 需求1：批量URL图片检测（供外部平台调用） ========================

    /**
     * 批量URL图片检测：接收图片URL列表，异步执行检测，返回任务ID
     */
    @PostMapping("/vision-agent/detect/batch-url")
    public R<Long> batchUrlDetect(@RequestBody BatchUrlDetectBo bo) {
        return R.ok(exampleService.batchUrlDetect(bo));
    }

    // ======================== 需求2：任务列表 + 任务详情（供内部用户查看历史） ========================

    /**
     * 任务分页列表
     */
    @GetMapping("/vision-agent/tasks")
    public TableDataInfo<VllmDetectTaskVo> listTasks(TaskQueryBo query, PageQuery pageQuery) {
        return exampleService.listTasks(query, pageQuery);
    }

    /**
     * 任务详情（含明细行）
     */
    @GetMapping("/vision-agent/tasks/{taskId}")
    public R<VllmDetectTaskDetailVo> getTaskDetail(@PathVariable Long taskId) {
        return R.ok(exampleService.getTaskDetail(taskId));
    }
}
