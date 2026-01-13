package org.dromara.ai.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/**
 * CameraStreamEvent
 *
 * @author zhanggaoxue
 * @since 2025-09-16  14:20:27
 */
@Getter
public class CameraStreamEvent extends ApplicationEvent {

    public CameraStreamEvent(String cameraId) {
        super(cameraId);
    }
}
