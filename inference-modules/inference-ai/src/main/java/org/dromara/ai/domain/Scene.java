package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import org.dromara.ai.enumeration.AnalyzeType;
import org.dromara.ai.enumeration.SceneStatus;
import org.dromara.ai.enumeration.SceneType;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 场景实体
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@Data
@TableName("ai_scene")
public class Scene implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "scene_id", type = IdType.ASSIGN_ID)
    private Long sceneId;

    /**
     * 场景编码
     */
    private String code;

    /**
     * 场景名称
     */
    private String name;

    /**
     * 场景描述
     */
    private String description;

    /**
     * 绑定设备数
     */
    private Integer bindCameraCount;

    /**
     * 状态（0停用 1启用）
     */
    private SceneStatus status;

    /**
     * 场景类型（0服务创建 1插件创建）
     */
    private SceneType sceneType;

    /**
     * 插件代码
     */
    private String pluginCode;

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
