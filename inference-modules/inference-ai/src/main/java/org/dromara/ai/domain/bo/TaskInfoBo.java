package org.dromara.ai.domain.bo;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 任务详情
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:01:51
 */
@Data
public class TaskInfoBo {

    /**
     * 摄像头ID
     */
    @NotBlank(message = "摄像头ID不能为空")
    private String cameraId;

    /**
     * 任务ID
     */
    @NotBlank(message = "摄像头ID不能为空")
    private String taskId;
}
