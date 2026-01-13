package org.dromara.ai.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.dromara.ai.domain.Model;
import org.dromara.ai.enumeration.ModelStatus;
import org.dromara.ai.enumeration.ModelType;
import org.dromara.ai.util.StrToListUtils;
import org.dromara.common.core.validate.AddGroup;
import org.dromara.common.core.validate.EditGroup;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 模型业务对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = Model.class, reverseConvertGenerate = false)
public class ModelBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 模型ID
     */
    @NotNull(message = "模型 ID 不能为空", groups = {EditGroup.class})
    private Long modelId;

    /**
     * 模型编号
     */
    @NotBlank(message = "模型编号 code 不能为空", groups = {AddGroup.class, EditGroup.class})
    private String code;

    /**
     * 模型名称
     */
    @NotBlank(message = "模型名称 name 不能为空", groups = {AddGroup.class, EditGroup.class})
    private String name;

    /**
     * 模型类型
     */
    @NotNull(message = "模型类型 type 不能为空", groups = {EditGroup.class})
    private ModelType type;

    /**
     * 模型描述
     */
    private String description;

    /**
     * 状态（0停用 1启用）
     */
    private ModelStatus status;

    /**
     * 模型标签列表
     */
    @NotNull(message = "标签列表 labels 不能为空", groups = {AddGroup.class})
    private List<PushModelLabel> labels;

//
//    /**
//     * 启用的模型版本列表
//     */
//    private String enableMvIds;
//
//    @NotNull(message = "启用的模型版本 enableMvIdList 不能为空", groups = {EditGroup.class})
//    private List<Long> enableMvIdList;
//
//    public void setEnableMvIdList(List<Long> enableMvIdList) {
//        this.enableMvIdList = enableMvIdList;
//
//        this.enableMvIds = StrToListUtils.parseLongListToStr(enableMvIdList);
//    }

    @Data
    public static class PushModelLabel {
        /**
         * 类别id
         */
        @NotNull
        private Integer classId;

        /**
         * 类别名称
         */
        @NotBlank
        private String className;

        /**
         * 标签置信度阈值
         */
        private Float conf;

        /**
         * 标签描述
         */
        private String description;
    }
}
