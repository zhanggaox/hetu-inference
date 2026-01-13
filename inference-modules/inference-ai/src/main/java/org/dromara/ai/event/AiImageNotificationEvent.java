package org.dromara.ai.event;

import lombok.Getter;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.springframework.context.ApplicationEvent;

/**
 * AiNotificationEvent
 *
 * @author zhanggaoxue
 * @since 2025-10-20  14:22:27
 */
@Getter
public class AiImageNotificationEvent extends ApplicationEvent {

    private final String cameraId;
    private final Long taskId;
    private final AnalysisResultVo result;
    private final byte[] imageBytes;
    private final String localImageUrl;
    private final String comparisonLocalImageUrl;
    private final String traceabilityImageUrl;

    public AiImageNotificationEvent(String cameraId, Long taskId, AnalysisResultVo result, byte[] imageBytes, String localImageUrl, String comparisonLocalImageUrl, String traceabilityImageUrl) {
        super(result);
        this.cameraId = cameraId;
        this.taskId = taskId;
        this.result = result;
        this.imageBytes = imageBytes;
        this.localImageUrl = localImageUrl;
        this.comparisonLocalImageUrl = comparisonLocalImageUrl;
        this.traceabilityImageUrl = traceabilityImageUrl;
    }
}
