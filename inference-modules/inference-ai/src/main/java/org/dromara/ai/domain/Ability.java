package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import org.dromara.ai.enumeration.AbilityStatus;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 能力实体
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@TableName("ai_ability")
public class Ability implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "ability_id", type = IdType.ASSIGN_ID)
    private Long abilityId;

    /**
     * 能力编码
     */
    private String code;

    /**
     * 能力名称
     */
    private String name;

    /**
     * 绘制颜色
     */
    private String rgb;

    /**
     * 能力描述
     */
    private String description;

    /**
     * 状态（0停用 1启用）
     */
    private AbilityStatus status;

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
