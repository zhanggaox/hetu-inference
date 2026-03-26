package org.dromara.ai.domain.vo;

import cn.idev.excel.annotation.ExcelProperty;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 标签导入VO
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@Data
@NoArgsConstructor
public class LabelImportVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 模型版本id
     */
    @ExcelProperty(value = "模型ID")
    private Long modelId;

    /**
     * 类别id
     */
    @ExcelProperty(value = "类别ID")
    private Integer classId;

    /**
     * 类别名称
     */
    @ExcelProperty(value = "类别名称")
    private String className;

    /**
     * 置信度阈值
     */
    @ExcelProperty(value = "置信度阈值")
    private Float conf;

    /**
     * 标签描述
     */
    @ExcelProperty(value = "标签描述")
    private String description;
}
