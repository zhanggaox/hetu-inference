package org.dromara.ai.domain.bo;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * PT测试任务业务对象
 *
 * @author zhanggaoxue
 * @since 2026-04-13
 */
@Data
public class PtTestTaskBo {

    private String taskName;

    @NotBlank(message = "媒体源路径不能为空")
    private String mediaSourcePath;

    @NotBlank(message = "模型路径不能为空")
    private String modelPath;

    private String modelName;

    private Integer imgsz;

    private Float conf;

    private Float iou;

    private Integer maxDet;

    private Integer saveResult;

    private Integer saveTxt;

    private Integer streamMode;

    private Integer verbose;

    private Integer videoResizeWidth;

    private String gpuIds;

    private String outputDir;

    private Integer status;

    private String remark;
}
