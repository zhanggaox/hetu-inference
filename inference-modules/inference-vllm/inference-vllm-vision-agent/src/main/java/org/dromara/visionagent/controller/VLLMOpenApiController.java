package org.dromara.visionagent.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.domain.R;
import org.dromara.visionagent.domain.bo.BatchUrlDetectBo;
import org.dromara.visionagent.domain.bo.BatchUrlDetectWithTagsBo;
import org.dromara.visionagent.domain.bo.TagGenerateBo;
import org.dromara.visionagent.domain.vo.TagGenerateVo;
import org.dromara.visionagent.service.VllmDetectTaskService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 大模型开放接口
 *
 * @author zhanggaoxue
 * @since 2026-04-15  09:54:22
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/open-api")
public class VLLMOpenApiController {

    private final VllmDetectTaskService vllmDetectTaskService;

    /**
     * 根据提示词生成标签列表（供外部平台调用）
     * 调用gRPC接口，将中文提示词翻译为英文标签列表
     */
    @PostMapping("/vision-agent/tags/generate")
    public R<TagGenerateVo> generateTags(@RequestBody TagGenerateBo bo) {
        return R.ok(vllmDetectTaskService.generateTags(bo));
    }

    /**
     * 批量URL图片检测（供外部平台调用）
     */
    @PostMapping("/vision-agent/detect/batch-url")
    public R<Long> batchUrlDetect(@RequestBody BatchUrlDetectBo bo) {
        return R.ok(vllmDetectTaskService.batchUrlDetect(bo));
    }

    /**
     * 带标签选择的批量URL图片检测（供外部平台调用）
     * 用户选择标签后，进行检测并只保留用户选择的标签
     */
    @PostMapping("/vision-agent/detect/batch-url-with-tags")
    public R<Long> batchUrlDetectWithTags(@RequestBody BatchUrlDetectWithTagsBo bo) {
        return R.ok(vllmDetectTaskService.batchUrlDetectWithTags(bo));
    }

}
