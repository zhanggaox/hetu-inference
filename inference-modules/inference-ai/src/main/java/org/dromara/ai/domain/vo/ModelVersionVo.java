package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
//import org.dromara.ai.domain.ModelVersionCondition;
import org.dromara.ai.domain.ModelVersion;
import org.dromara.ai.enumeration.ModelVersionStatus;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 模型版本视图对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = ModelVersion.class)
public class ModelVersionVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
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

//    /**
//     * 模型配置
//     */
//    private ModelVersionCondition condition;

    /**
     * 设备
     */
    private String device;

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
    /**
     * 模型版本描述
     */
    private String description;

    /**
     * 创建者
     */
    private Long createBy;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新者
     */
    private Long updateBy;

    /**
     * 更新时间
     */
    private Date updateTime;
}
