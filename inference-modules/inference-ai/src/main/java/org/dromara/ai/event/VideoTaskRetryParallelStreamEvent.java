package org.dromara.ai.event;

import lombok.Getter;
import org.dromara.ai.domain.VideoProcessingTask;
import org.springframework.context.ApplicationEvent;

import java.util.List;

/**
 * 视频任务重试并行处理事件
 *
 * @author zhanggaoxue
 * @since 2025-09-18  10:54:43
 */
@Getter
public class VideoTaskRetryParallelStreamEvent extends ApplicationEvent {

    public VideoTaskRetryParallelStreamEvent(VideoProcessingTask task) {
        super(task);
    }

    @Override
    public VideoProcessingTask getSource() {
        return (VideoProcessingTask) super.getSource();
    }
}
