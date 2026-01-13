package org.dromara.ai.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/**
 * VideoTaskPushEvent
 *
 * @author zhanggaoxue
 * @since 2025-10-23  14:23:10
 */
@Getter
public class VideoTaskPushEvent extends ApplicationEvent {
    private final Boolean isPush;
    private final Long taskId;
    private final String cameraId;

    public VideoTaskPushEvent(Boolean isPush, Long taskId, String cameraId) {
        super(taskId);
        this.isPush = isPush;
        this.taskId = taskId;
        this.cameraId = cameraId;
    }
}
