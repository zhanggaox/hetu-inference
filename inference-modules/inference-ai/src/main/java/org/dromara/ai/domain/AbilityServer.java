package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 能力-服务关联实体
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@TableName("ai_ability_server")
public class AbilityServer implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "as_id", type = IdType.ASSIGN_ID)
    private Long asId;

    /**
     * 能力ID
     */
    private Long abilityId;

    /**
     * 服务ID
     */
    private Long serverId;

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
