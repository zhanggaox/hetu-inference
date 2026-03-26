package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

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
@TableName("ai_video_processing_task")
public class VideoProcessingTask implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "v_task_id", type = IdType.ASSIGN_ID)
    private Long vTaskId;

    @TableField("camera_id")
    private String cameraId;

//    @TableField("model_id")
//    private Long modelId;

    @TableField("error_message")
    private String errorMessage;

    /**
     * 视频文件URL
     */
    @TableField("file_url")
    private String fileUrl;

    /**
     * 批处理任务ID
     */
    @TableField("batch_task_item_id")
    private Long batchTaskItemId;

    @TableField(fill = FieldFill.INSERT)
    private Date createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Date updateTime;

    @TableLogic
    @TableField(value = "del_flag")
    private String delFlag;

    // 关联实体
    @TableField(exist = false)
    private Camera camera;

    @TableField(exist = false)
    private Model model;
}
