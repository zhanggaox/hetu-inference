package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import org.dromara.ai.enumeration.SampleType;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * WrongImage
 *
 * @author zhanggaoxue
 * @since 2025-12-11  10:18:04
 */
@Data
@TableName("ai_wrong_image")
public class WrongImage implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    @TableId(value = "wi_id", type = IdType.AUTO)
    private Long wrongImageId;

    /**
     * 误识别图片OSS ID
     */
    private Long imageOssId;

    /**
     * 误识别图片名称
     */
    private String imageName;

    /**
     * 所属场景ID列表
     */
    @TableField(value = "scene_id_list", typeHandler = JacksonTypeHandler.class)
    private List<Long> sceneIdList;

    /**
     * 所属模型版本列表
     */
    @TableField(value = "model_version_id_list", typeHandler = JacksonTypeHandler.class)
    private List<Long> modelVersionIdList;

    /**
     * 样本类型
     */
    private SampleType sampleType;

    @TableField(fill = FieldFill.INSERT)
    private Date createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Date updateTime;
}
