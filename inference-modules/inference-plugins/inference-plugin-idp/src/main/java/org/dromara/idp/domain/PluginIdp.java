package org.dromara.idp.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * PluginIdp
 *
 * @author zhanggaoxue
 * @since 2025-11-25  15:22:59
 */
@Data
@TableName("ai_plugin_idp")
public class PluginIdp implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "idp_id", type = IdType.ASSIGN_ID)
    private Long idpId;

    private String cameraId;

    private String fenceInfo;

    @TableField(fill = FieldFill.INSERT)
    private Date createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Date updateTime;
}
