package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.Label;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 标签视图对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = Label.class)
public class LabelVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 标签ID
     */
    private Long labelId;

    /**
     * 模型版本id
     */
    private Long modelId;

    /**
     * 类别id
     */
    private Integer classId;

    /**
     * 类别名称
     */
    private String className;

    /**
     * 置信度阈值
     */
    private Float conf;

    /**
     * 标签描述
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

    /**
     * 模型名称
     */
    private String modelName;
}
