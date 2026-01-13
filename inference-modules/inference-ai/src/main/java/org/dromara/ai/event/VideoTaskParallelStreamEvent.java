package org.dromara.ai.event;

import lombok.Getter;
import org.dromara.ai.domain.VideoProcessingTask;
import org.dromara.ai.domain.vo.CameraVo;
import org.springframework.context.ApplicationEvent;

import java.util.List;

/**
 * 视频任务并行处理事件
 *
 * @author zhanggaoxue
 * @since 2025-09-18  10:54:43
 */
@Getter
public class VideoTaskParallelStreamEvent extends ApplicationEvent {

    private final CameraVo camera;

    public VideoTaskParallelStreamEvent(VideoProcessingTask task, CameraVo camera) {
        super(task);
        this.camera = camera;
    }

    @Override
    public VideoProcessingTask getSource() {
        return (VideoProcessingTask) super.getSource();
    }
}
