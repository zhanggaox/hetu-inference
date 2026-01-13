package org.dromara.ai.listener;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.VideoProcessingTask;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.event.VideoTaskParallelStreamEvent;
import org.dromara.ai.event.VideoTaskRetryParallelStreamEvent;
import org.dromara.ai.service.IVideoProcessingTaskService;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 视频任务并行处理事件监听器
 *
 * @author zhanggaoxue
 * @since 2025-09-18  10:56:36
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VideoTaskParallelStreamEventListener {
    private final IVideoProcessingTaskService videoTaskService;

    @EventListener(classes = VideoTaskParallelStreamEvent.class)
    public void handleVideoTaskParallelStreamEvent(VideoTaskParallelStreamEvent event) {
        log.info("视频任务并行处理事件监听器开始处理");
        VideoProcessingTask task = event.getSource();
        CameraVo camera = event.getCamera();
        try {
            log.info("启动视频任务: taskId={}, retryCount={}", task.getVTaskId(), camera.getRetryCount());
            videoTaskService.processTask(task.getVTaskId());
        } catch (Exception e) {
            log.error("处理视频任务时发生异常: taskId={}", task.getVTaskId(), e);
        }
    }
}
