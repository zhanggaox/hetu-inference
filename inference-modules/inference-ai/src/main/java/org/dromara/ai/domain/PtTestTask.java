package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * PT权重文件测试任务实体
 *
 * @author zhanggaoxue
 * @since 2026-04-13
 */
@Data
@TableName("ai_pt_test_task")
public class PtTestTask implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "task_id", type = IdType.ASSIGN_ID)
    private Long taskId;

    private String taskName;

    private String mediaSourcePath;

    private String modelPath;

    private String modelName;

    private Integer imgsz;

    private Float conf;

    private Float iou;

    private Integer maxDet;

    private Integer saveResult;

    private Integer saveTxt;

    private Integer streamMode;

    private Integer verbose;

    private Integer videoResizeWidth;

    private String gpuIds;

    private String outputDir;

    private Integer status;

    private Integer progress;

    private Integer totalFiles;

    private Integer processedFiles;

    private Integer successFiles;

    private Integer failedFiles;

    private String summaryJson;

    private String errorMessage;

    private Date startTime;

    private Date endTime;

    private Float elapsedSeconds;

    @TableField(fill = FieldFill.INSERT)
    private Long createBy;

    @TableField(fill = FieldFill.INSERT)
    private Date createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updateBy;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Date updateTime;

    @TableLogic
    @TableField(value = "del_flag")
    private String delFlag;

    private String remark;
}
