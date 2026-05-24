package org.dromara.ai.event;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.dromara.ai.domain.vo.AnalysisResultVo;

/**
 * AiVideoNotificationMessage
 *
 * @author zhanggaoxue
 * @since 2026-01-20  12:01:16
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiVideoNotificationMessage {

    private String cameraId;
    private Long taskId;
    private AnalysisResultVo result;
    private byte[] imageBytes;
    private byte[] traceabilityImage;
    private Integer frameNumber;
    private Long batchTaskItemId;
}
