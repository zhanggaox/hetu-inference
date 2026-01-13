package org.dromara.ai.domain.bo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * ChannelConfigBo
 *
 * @author zhanggaoxue
 * @since 2025-10-23  11:13:02
 */
@Data
public class ChannelConfigBo {
    @NotNull(message = "通道ID channelId 不能为空")
    private Long channelId;

    @NotBlank(message = "摄像头ID cameraId 不能为空")
    private String cameraId;
}
