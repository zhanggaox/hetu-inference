package org.dromara.ai.domain.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import org.dromara.ai.enumeration.BatchTaskStatus;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 批量静态分析任务视图对象
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Data
public class BatchStaticTaskVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 批量任务 ID
     */
    private Long batchTaskId;

    /**
     * 任务名称
     */
    private String taskName;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * ZIP压缩包URL
     */
    private String zipFileUrl;

    /**
     * 文件总数
     */
    private Integer fileCount;

    /**
     * 已处理数量
     */
    private Integer processedCount;

    /**
     * 成功数量
     */
    private Integer successCount;

    /**
     * 失败数量
     */
    private Integer failedCount;

    /**
     * 任务状态
     */
    private BatchTaskStatus batchStatus;

    /**
     * 错误信息
     */
    private String errorMessage;

    /**
     * 完成进度百分比
     */
    private Double progressPercent;

    /**
     * 创建时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;

    /**
     * 更新时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date updateTime;
}
