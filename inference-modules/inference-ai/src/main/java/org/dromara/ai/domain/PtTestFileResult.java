package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * PT测试任务文件详细结果实体
 *
 * @author zhanggaoxue
 * @since 2026-04-13
 */
@Data
@TableName("ai_pt_test_file_result")
public class PtTestFileResult implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "result_id", type = IdType.ASSIGN_ID)
    private Long resultId;

    private Long taskId;

    private String filePath;

    private String fileName;

    private String status;

    private Integer gpuId;

    private Integer totalDetections;

    private Float elapsedSeconds;

    private String errorMessage;

    private String detectionJson;

    private Date processTime;

    @TableField(fill = FieldFill.INSERT)
    private Date createTime;
}
