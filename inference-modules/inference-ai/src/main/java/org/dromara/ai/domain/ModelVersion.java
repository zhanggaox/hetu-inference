package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import org.dromara.ai.enumeration.ModelVersionStatus;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 模型版本实体
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@TableName("ai_model_version")
public class ModelVersion implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "mv_id", type = IdType.ASSIGN_ID)
    private Long mvId;

    /**
     * 模型ID
     */
    private Long modelId;

    /**
     * 模型版本号
     */
    private String version;

    /**
     * 模型文件路径
     */
    private String path;

    /**
     * 状态（0未部署 1已部署）
     */
    private ModelVersionStatus enable;

    /**
     * 模型配置
     */
//    @TableField(value = "`condition`")
//    private String condition;

    /**
     * 模型置信度
     */
    private Float conf;

    /**
     * 模型完整配置参数
     */
    private String modelConfig;

    /**
     * 流式处理专用配置
     */
    private String streamConfig;

//    /**
//     * 设备
//     */
//    private String device;

    /**
     * 模型版本描述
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
