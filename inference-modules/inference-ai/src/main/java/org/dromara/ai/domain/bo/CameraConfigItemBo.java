package org.dromara.ai.domain.bo;

import lombok.Data;

import jakarta.validation.constraints.NotBlank;
import org.dromara.ai.domain.CameraCondition;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 摄像头配置项
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Data
public class CameraConfigItemBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 摄像头 ID
     */
    @NotBlank(message = "摄像头 ID 不能为空")
    private String cameraId;

    /**
     * 场景 ID 列表
     */
    private List<Long> sceneIdList;

    /**
     * 模型条件配置
     */
    private CameraCondition condition;
}
