package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 摄像头场景配置实体
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@Data
@TableName("ai_camera_scene")
public class CameraScene implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "cs_id", type = IdType.ASSIGN_ID)
    private Long csId;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 场景ID
     */
    private Long sceneId;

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
