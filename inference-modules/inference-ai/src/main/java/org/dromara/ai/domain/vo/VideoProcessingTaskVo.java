package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.Camera;
import org.dromara.ai.domain.VideoProcessingTask;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * VideoStreamTask
 *
 * @author zhanggaoxue
 * @since 2025-08-28  15:59:19
 */
@Data
@AutoMapper(target = VideoProcessingTask.class)
public class VideoProcessingTaskVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 任务ID
     */
    private Long vTaskId;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 错误信息
     */
    private String errorMessage;

    /**
     * 批处理任务ID
     */
    private Long batchTaskItemId;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新时间
     */
    private Date updateTime;

    // 关联实体
    private Camera camera;
}
