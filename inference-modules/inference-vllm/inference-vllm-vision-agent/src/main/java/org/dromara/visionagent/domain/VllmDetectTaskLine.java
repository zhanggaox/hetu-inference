package org.dromara.visionagent.domain;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import org.dromara.visionagent.enumeration.VllmDetectTaskStatus;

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
@TableName("ai_vllm_detect_task_line")
public class VllmDetectTaskLine implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "task_line_id", type = IdType.ASSIGN_ID)
    private Long taskLineId;

    private Long taskId;

    /**
     * 明细行状态：0-待处理 1-处理中 3-完成 4-失败
     */
    private VllmDetectTaskStatus lineStatus;

    /**
     * 原始图片URL
     */
    private String originalImageUrl;

    /**
     * 对比图片URL
     */
    private String comparisonImageUrl;

    /**
     * 本地图片OssId
     */
    private Long localImageOssId;

    /**
     * 本地图片URL
     */
    private Long comparisonLocalImageOssId;

    /**
     * 溯源图片OssId
     */
    private Long traceabilityImageOssId;

    /**
     * 处理后的图片OssId
     */
    private Long processedImageOssId;

    /**
     * 错误信息
     */
    private String errorMessage;

    /**
     * 分析结果
     */
    private String analysisResult;

    /**
     * 检测到的目标数量
     */
    private Integer detectionCount;

    /**
     * 处理耗时（毫秒）
     */
    private Long processingTime;

    /**
     * 回调结果数据
     */
    private String callbackResult;

    /**
     * 响应结果数据
     */
    private String responseResult;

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
