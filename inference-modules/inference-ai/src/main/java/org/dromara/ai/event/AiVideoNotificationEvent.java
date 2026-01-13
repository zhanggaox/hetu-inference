package org.dromara.ai.event;

import lombok.Getter;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.springframework.context.ApplicationEvent;

import java.awt.image.BufferedImage;
import java.io.File;

/**
 * AiNotificationEvent
 *
 * @author zhanggaoxue
 * @since 2025-10-20  14:22:27
 */
@Getter
public class AiVideoNotificationEvent extends ApplicationEvent {

    private final String cameraId;
    private final Long taskId;
    private final AnalysisResultVo result;
    private final byte[] imageBytes;
    private final byte[] traceabilityImage;
    private final Integer frameNumber;

    public AiVideoNotificationEvent(String cameraId, Long taskId, AnalysisResultVo result,
                                   byte[] imageBytes, byte[] traceabilityImage, Integer frameNumber) {
        super(result);
        this.cameraId = cameraId;
        this.taskId = taskId;
        this.result = result;
        this.imageBytes = imageBytes;
        this.traceabilityImage = traceabilityImage;
        this.frameNumber = frameNumber;
    }
}
