package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import org.dromara.ai.enumeration.BatchTaskStatus;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 批量静态分析任务
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Data
@TableName("ai_batch_static_task")
public class BatchStaticTask implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "batch_task_id", type = IdType.ASSIGN_ID)
    private Long batchTaskId;

    @TableField("task_name")
    private String taskName;

    @TableField("camera_id")
    private String cameraId;

    @TableField("zip_file_url")
    private String zipFileUrl;

    @TableField("file_count")
    private Integer fileCount;

    @TableField("processed_count")
    private Integer processedCount;

    @TableField("success_count")
    private Integer successCount;

    @TableField("failed_count")
    private Integer failedCount;

    @TableField("batch_status")
    private BatchTaskStatus batchStatus;

    @TableField("error_message")
    private String errorMessage;

    @TableField(fill = FieldFill.INSERT)
    private Date createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Date updateTime;

    @TableLogic
    @TableField("del_flag")
    private String delFlag;
}
