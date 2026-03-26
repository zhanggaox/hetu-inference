package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.dromara.ai.domain.Model;
import org.dromara.ai.enumeration.ModelStatus;
import org.dromara.ai.enumeration.ModelType;
import org.dromara.ai.util.StrToListUtils;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 模型视图对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = Model.class)
public class ModelVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 模型ID
     */
    private Long modelId;

    /**
     * 模型编号
     */
    private String code;

    /**
     * 模型名称
     */
    private String name;

    /**
     * 模型类型
     */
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
     * 启用的模型版本列表
     */
    private String enableMvIds;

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

    /**
     * 模型标签列表
     */
    private List<PushModelLabel> labels;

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


    public List<Long> getEnableMvIdList() {
        return StrToListUtils.parseStrToLongList(enableMvIds);
    }
}
