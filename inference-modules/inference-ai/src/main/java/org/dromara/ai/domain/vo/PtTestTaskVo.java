package org.dromara.ai.domain.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.PtTestTask;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * PT测试任务视图对象
 *
 * @author zhanggaoxue
 * @since 2026-04-13
 */
@Data
@AutoMapper(target = PtTestTask.class)
public class PtTestTaskVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long taskId;

    private String taskName;

    private String mediaSourcePath;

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

    private String statusDesc;

    private Integer progress;

    private Integer totalFiles;

    private Integer processedFiles;

    private Integer successFiles;

    private Integer failedFiles;

    private String summaryJson;

    private String errorMessage;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date startTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date endTime;

    private Float elapsedSeconds;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;

    private String remark;

    // 文件级结果列表
    private List<PtTestFileResultVo> fileResults;
}
