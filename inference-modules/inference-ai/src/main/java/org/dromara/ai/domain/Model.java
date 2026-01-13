package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import org.dromara.ai.enumeration.ModelStatus;
import org.dromara.ai.enumeration.ModelType;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 模型实体
 *
 * @author zhanggaoxue
 * @since 2025-09-10  09:36:26
 */
@Data
@TableName("ai_model")
public class Model implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "model_id", type = IdType.ASSIGN_ID)
    private Long modelId;

    /**
     * 模型编号
     */
    private String code;

    /**
     * 模型名称
     */
    private String name;

    /**
     * 模型类型
     */
    private ModelType type;

    /**
     * 模型描述
     */
    private String description;

    /**
     * 状态（0停用 1启用）
     */
    private ModelStatus status;

    /**
     * 启用的模型版本列表
     */
    private String enableMvIds;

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
