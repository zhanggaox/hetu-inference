package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.VideoTaskLog;
import org.dromara.ai.domain.bo.ImageProcessingBo;
import org.dromara.ai.domain.bo.VideoTaskLogBo;
import org.dromara.ai.domain.vo.VideoTaskLogVo;
import org.dromara.ai.service.IVideoProcessingTaskService;
import org.dromara.ai.service.IVideoTaskLogService;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@RestController
@RequestMapping("/videoTask")
public class VideoTaskController {

    private final IVideoTaskLogService videoTaskLogService;

    /**
     *  @author: wang jun
     *  @Date: 2026/1/9
     *  @Description: 视频任务分析日志列表
     */

    @GetMapping("list")
    public TableDataInfo<VideoTaskLogVo> list(VideoTaskLogBo bo, PageQuery pageQuery) {
        return videoTaskLogService.queryPageList(bo,pageQuery);
    }
    /**
     *  @author: wang jun
     *  @Date: 2026/1/9
     *  @Description: 视频任务分析日志详情
     */
    @GetMapping("/{logId}")
    public R<VideoTaskLog> getLogInfo(@PathVariable Long logId){
        return R.ok(videoTaskLogService.getLogInfo(logId));
    }
}
