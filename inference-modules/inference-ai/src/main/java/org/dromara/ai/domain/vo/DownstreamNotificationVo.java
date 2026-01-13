package org.dromara.ai.domain.vo;

import lombok.Data;

import java.util.Map;

/**
 * 回调通知
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:58:23
 */
@Data
public class DownstreamNotificationVo {
    private Long taskId;
    private String cameraId;
    private String status;
    private String originalImageUrl;
    private String processedImageUrl;
    private Map<String, Object> resultData;
}
