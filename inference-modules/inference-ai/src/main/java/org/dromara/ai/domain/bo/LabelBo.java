package org.dromara.ai.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.Label;

import java.io.Serial;
import java.io.Serializable;

/**
 * 标签业务对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = Label.class, reverseConvertGenerate = false)
public class LabelBo implements Serializable {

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
}
