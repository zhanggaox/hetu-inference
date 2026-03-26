package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import org.dromara.ai.enumeration.BatchItemType;
import org.dromara.ai.enumeration.BatchTaskStatus;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 批量任务子项
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Data
@TableName("ai_batch_static_task_item")
public class BatchStaticTaskItem implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "item_id", type = IdType.ASSIGN_ID)
    private Long itemId;

    @TableField("batch_task_id")
    private Long batchTaskId;

    @TableField("camera_id")
    private String cameraId;

    @TableField("file_name")
    private String fileName;

    @TableField("file_type")
    private BatchItemType fileType;

    @TableField("file_url")
    private String fileUrl;

    @TableField("item_status")
    private BatchTaskStatus itemStatus;

    @TableField("error_message")
    private String errorMessage;

    @TableField("retry_count")
    private Integer retryCount;

    @TableField("next_retry_time")
    private Date nextRetryTime;

    @TableField(fill = FieldFill.INSERT)
    private Date createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Date updateTime;
}
