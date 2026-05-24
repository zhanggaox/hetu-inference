package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 数据回流任务
 *
 * @author zhanggaoxue
 * @since 2026-04-27
 */
@Data
@TableName("ai_data_reflow_task")
public class DataReflowTask implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 包含的模型IDs,逗号分隔
     */
    private String modelIds;

    /**
     * 包含的模型Names,逗号分隔
     */
    private String modelNames;

    /**
     * 包含的模型版本Names,逗号分隔
     */
    private String modelVersionNames;

    /**
     * 作业状态: 0-待处理 1-处理中 2-已完成 3-失败
     */
    private Integer taskStatus;

    /**
     * 是否已处理: 0-未处理 1-已处理
     */
    private String isProcessed;

    /**
     * 文件保存路径
     */
    private String fileSavePath;

    /**
     * 数据统计开始时间(前一天6点)
     */
    private Date startTime;

    /**
     * 数据统计结束时间(当天6点)
     */
    private Date endTime;

    /**
     * 总日志数量
     */
    private Integer totalLogs;

    /**
     * 已处理日志数量
     */
    private Integer processedLogs;

    /**
     * 成功处理的日志数量
     */
    private Integer successLogs;

    /**
     * 失败的日志数量
     */
    private Integer failedLogs;

    /**
     * 错误信息
     */
    private String errorMessage;

    /**
     * 重试次数
     */
    private Integer retryCount;

    /**
     * 下次重试时间
     */
    private Date nextRetryTime;

    /**
     * 任务开始执行时间
     */
    private Date executeStartTime;

    /**
     * 任务结束时间
     */
    private Date executeEndTime;

    /**
     * 耗时（毫秒）
     */
    private Long durationMs;

    /**
     * 创建时间
     */
    @TableField(fill = FieldFill.INSERT)
    private Date createTime;

    /**
     * 更新时间
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Date updateTime;
}
