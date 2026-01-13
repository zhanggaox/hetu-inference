package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 服务-标签关联实体
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@TableName("ai_server_label")
public class ServerLabel implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "sl_id", type = IdType.ASSIGN_ID)
    private Long slId;

    /**
     * 服务ID
     */
    private Long serverId;

    /**
     * 标签ID
     */
    private Long labelId;

    /**
     * 备注
     */
    private String remark;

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
