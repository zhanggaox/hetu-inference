package org.dromara.visionagent.domain;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import org.dromara.visionagent.enumeration.VllmDetectCallerType;
import org.dromara.visionagent.enumeration.VllmDetectTaskSource;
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
@TableName("ai_vllm_detect_task")
public class VllmDetectTask  implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "task_id", type = IdType.ASSIGN_ID)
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
     * 回调地址
     */
    private String callbackUrl;

    /**
     * 调用方类型：0-平台内部 / 1-外部平台
     */
    private VllmDetectCallerType callerType;

    /**
     * 调用方ID（用户ID或应用ID）
     */
    private String callerId;

    /**
     * 任务来源：0-手动上传 / 1-URL调用
     */
    private VllmDetectTaskSource taskSource;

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
     * 用户选择的标签列表（JSON格式）
     */
    private String selectedTags;

    /**
     * 回调结果（JSON格式）
     */
    private String callbackResult;

    /**
     * 响应结果（JSON格式）
     */
    private String responseResult;

    /**
     * 任务完成时间
     */
    private Date completeTime;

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
