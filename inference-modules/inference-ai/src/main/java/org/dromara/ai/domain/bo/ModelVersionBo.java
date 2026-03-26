package org.dromara.ai.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.dromara.ai.domain.ModelVersion;
import org.dromara.ai.enumeration.ModelVersionStatus;
import org.dromara.common.core.validate.AddGroup;
import org.dromara.common.core.validate.EditGroup;

import java.io.Serial;
import java.io.Serializable;
import java.util.Map;

/**
 * 模型版本业务对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = ModelVersion.class, reverseConvertGenerate = false)
public class ModelVersionBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    @NotNull(message = "版本ID mvId 不能为空", groups = {EditGroup.class})
    private Long mvId;

    /**
     * 模型ID
     */
    @NotNull(message = "模型ID modelId 不能为空", groups = {AddGroup.class, EditGroup.class})
    private Long modelId;

    /**
     * 版本号
     */
    @NotBlank(message = "版本号 version 不能为空", groups = {AddGroup.class, EditGroup.class})
    private String version;

//    /**
//     * 文件路径
//     */
//    @NotBlank(message = "文件路径 path 不能为空", groups = {AddGroup.class, EditGroup.class})
//    private String path;

    /**
     * 状态（0未部署 1已部署）
     */
    private ModelVersionStatus enable;

    /**
     * 置信度
     */
    @NotNull(message = "置信度 conf 不能为空", groups = {AddGroup.class, EditGroup.class})
    private Float conf;

    /**
     * 模型版本描述
     */
    private String description;

//    /**
//     * 配置
//     */
//    @NotNull(message = "配置 condition 不能为空", groups = {AddGroup.class, EditGroup.class})
//    private ModelVersionCondition condition;

    /**
     * 部署模型参数
     */
//    @NotNull(message = "部署参数 modelConfigParams 不能为空", groups = {AddGroup.class, EditGroup.class})
    private Map<String, Object> modelConfigParams;

    /**
     * 部署模型流式参数
     */
//    @NotNull(message = "部署模型流式参数 streamConfigParams 不能为空", groups = {AddGroup.class, EditGroup.class})
    private Map<String, Object> streamConfigParams;

    /**
     * 使用设备
     */
    @NotBlank(message = "使用设备 device 不能为空", groups = {AddGroup.class, EditGroup.class})
    private String device;
}
