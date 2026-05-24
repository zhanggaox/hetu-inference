package org.dromara.visionagent.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.visionagent.domain.bo.BatchUrlDetectBo;
import org.dromara.visionagent.domain.bo.BatchUrlDetectWithTagsBo;
import org.dromara.visionagent.domain.bo.DetectBo;
import org.dromara.visionagent.domain.bo.DetectWithTagsBo;
import org.dromara.visionagent.domain.bo.TagGenerateBo;
import org.dromara.visionagent.domain.bo.TaskQueryBo;
import org.dromara.visionagent.domain.vo.TagGenerateVo;
import org.dromara.visionagent.domain.vo.VllmDetectTaskDetailVo;
import org.dromara.visionagent.domain.vo.VllmDetectTaskVo;
import org.dromara.visionagent.service.VllmDetectTaskService;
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
 * 大模型检测任务
 *
 * @author zhanggaoxue
 * @since 2026-02-26  10:06:09
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/vllm-detect-task")
public class VllmDetectTaskController {

    private final VllmDetectTaskService vllmDetectTaskService;

    /**
     * 压缩包处理
     * @param file
     * @param bo
     * @return
     */
    @PostMapping(value = "/vision-agent/detect", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<Long> detect(@RequestPart("file") MultipartFile file, DetectBo bo) {
        return R.ok(vllmDetectTaskService.detect(file, bo));
    }

    // ======================== 新增：标签生成与带标签筛选的检测 ========================

    /**
     * 根据提示词生成标签列表
     * 调用gRPC接口，将中文提示词翻译为英文标签列表，返回给前端供用户选择
     */
    @PostMapping("/vision-agent/tags/generate")
    public R<TagGenerateVo> generateTags(@RequestBody TagGenerateBo bo) {
        return R.ok(vllmDetectTaskService.generateTags(bo));
    }

    /**
     * 带标签选择的压缩包检测
     * 用户上传压缩包并选择标签后，进行检测并只保留用户选择的标签
     */
    @PostMapping(value = "/vision-agent/detect-with-tags", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<Long> detectWithTags(@RequestPart("file") MultipartFile file, DetectWithTagsBo bo) {
        return R.ok(vllmDetectTaskService.detectWithTags(file, bo));
    }

    /**
     * 带标签选择的批量URL图片检测
     * 用户选择标签后，进行检测并只保留用户选择的标签
     */
    @PostMapping("/vision-agent/detect/batch-url-with-tags")
    public R<Long> batchUrlDetectWithTags(@RequestBody BatchUrlDetectWithTagsBo bo) {
        return R.ok(vllmDetectTaskService.batchUrlDetectWithTags(bo));
    }

    /**
     * 获取任务进度
     * @param taskId
     * @return
     */
    @GetMapping(value = "/vision-agent/progress/{taskId}", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter subscribeProgress(@PathVariable Long taskId) {
        return vllmDetectTaskService.subscribeProgress(taskId);
    }

    /**
     * 获取任务结果
     * @param taskId
     * @return
     */
    @GetMapping("/vision-agent/result/{taskId}")
    public R<List<String>> getTaskResults(@PathVariable Long taskId) {
        return R.ok(vllmDetectTaskService.getTaskResults(taskId));
    }

    // ======================== 需求1：批量URL图片检测（供外部平台调用） ========================

    /**
     * 批量URL图片检测：接收图片URL列表，异步执行检测，返回任务ID
     */
    @PostMapping("/vision-agent/detect/batch-url")
    public R<Long> batchUrlDetect(@RequestBody BatchUrlDetectBo bo) {
        return R.ok(vllmDetectTaskService.batchUrlDetect(bo));
    }

    // ======================== 需求2：任务列表 + 任务详情（供内部用户查看历史） ========================

    /**
     * 任务分页列表
     */
    @GetMapping("/vision-agent/tasks")
    public TableDataInfo<VllmDetectTaskVo> listTasks(TaskQueryBo query, PageQuery pageQuery) {
        return vllmDetectTaskService.listTasks(query, pageQuery);
    }

    /**
     * 任务详情（含明细行）
     */
    @GetMapping("/vision-agent/tasks/{taskId}")
    public R<VllmDetectTaskDetailVo> getTaskDetail(@PathVariable Long taskId) {
        return R.ok(vllmDetectTaskService.getTaskDetail(taskId));
    }
}
