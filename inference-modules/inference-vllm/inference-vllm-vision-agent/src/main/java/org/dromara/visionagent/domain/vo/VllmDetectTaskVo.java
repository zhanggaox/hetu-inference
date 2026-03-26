package org.dromara.visionagent.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.visionagent.domain.VllmDetectTask;
import org.dromara.visionagent.enumeration.VllmDetectTaskStatus;
import org.dromara.visionagent.enumeration.VllmDetectType;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * VllmDetectTask
 *
 * @author zhanggaoxue
 * @since 2026-02-26  14:45:38
 */
@Data
@AutoMapper(target = VllmDetectTask.class)
public class VllmDetectTaskVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long taskId;

    /**
     * 下游唯一ID
     */
    private String businessId;

    /**
     * 提示词
     */
    private String prompt;

    /**
     * 任务状态
     */
    private VllmDetectTaskStatus taskStatus;

    /**
     * 检测类型
     */
    private VllmDetectType detectType;

    /**
     * 调用方类型
     */
    private String callerType;

    /**
     * 调用方ID
     */
    private String callerId;

    /**
     * 任务来源
     */
    private String taskSource;

    /**
     * 重试次数
     */
    private Integer retryCount;

    /**
     * 下次重试时间
     */
    private Date nextRetryTime;

    /**
     * 扩展字段1
     */
    private String ext1;

    /**
     * 扩展字段2
     */
    private String ext2;

    /**
     * 总图片数量
     */
    private Integer totalCount;

    /**
     * 已完成数量
     */
    private Integer completedCount;

    /**
     * 失败数量
     */
    private Integer errorCount;

    /**
     * 任务完成时间
     */
    private Date completeTime;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新时间
     */
    private Date updateTime;
}
