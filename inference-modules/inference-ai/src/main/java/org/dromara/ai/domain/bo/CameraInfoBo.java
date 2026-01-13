package org.dromara.ai.domain.bo;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.io.Serializable;

/**
 * 获取摄像头信息
 *
 * @author zhanggaoxue
 * @since 2025-08-18  15:48:20
 */
@Data
public class CameraInfoBo implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 摄像头ID
     */
    @NotBlank(message = "摄像头ID不能为空")
    private String cameraId;
}
