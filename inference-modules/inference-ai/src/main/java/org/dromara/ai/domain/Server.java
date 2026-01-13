package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import org.dromara.ai.enumeration.ServerStatus;
import org.dromara.ai.enumeration.ServerType;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 服务实体
 *
 * @author zhanggaoxue
 * @since 2025-09-10  09:54:57
 */
@Data
@TableName("ai_server")
public class Server implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "server_id", type = IdType.ASSIGN_ID)
    private Long serverId;

    /**
     * 服务代码
     */
    private String code;

    /**
     * 服务名称
     */
    private String name;

    /**
     * 绘制颜色
     */
    private String rgb;

    /**
     * 服务类型
     */
    private ServerType type;

    /**
     * 子服务列表（复合类型时，该值必填）
     */
    private String childList;

    /**
     * 服务描述
     */
    private String description;

    /**
     * 状态（false停用 true启用）
     */
    private ServerStatus status;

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
