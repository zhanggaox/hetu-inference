package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 场景-能力关联实体
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@Data
@TableName("ai_scene_ability")
public class SceneAbility implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "sa_id", type = IdType.ASSIGN_ID)
    private Long saId;

    /**
     * 场景ID
     */
    private Long sceneId;

    /**
     * 能力ID
     */
    private Long abilityId;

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
}
