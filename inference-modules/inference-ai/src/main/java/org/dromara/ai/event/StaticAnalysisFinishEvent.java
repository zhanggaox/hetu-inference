package org.dromara.ai.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/**
 * StaticAnalysisFinishEvent
 *
 * @author zhanggaoxue
 * @since 2026-03-24  14:58:12
 */
@Getter
public class StaticAnalysisFinishEvent extends ApplicationEvent {

    private final String cameraId;
    private final Long taskId;

    public StaticAnalysisFinishEvent(String cameraId, Long taskId) {
        super(cameraId);
        this.cameraId = cameraId;
        this.taskId = taskId;
    }
}
