package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 标签实体
 *
 * @author zhanggaoxue
 * @since 2025-09-10  09:54:57
 */
@Data
@TableName("ai_label")
public class Label implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "label_id", type = IdType.ASSIGN_ID)
    private Long labelId;

    /**
     * 模型id
     */
    private Long modelId;

    /**
     * 类别id
     */
    private Integer classId;

    /**
     * 类别名称
     */
    private String className;

    /**
     * 标签置信度阈值
     */
    private Float conf;

    /**
     * 标签描述
     */
    private String description;

    /**
     * 创建者
     */
    @TableField(fill = FieldFill.INSERT)
    private Long createBy;

    /**
     * 创建时间
     */
    @TableField(fill = FieldFill.INSERT)
    private Date createTime;

    /**
     * 更新者
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updateBy;

    /**
     * 更新时间
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Date updateTime;
}
