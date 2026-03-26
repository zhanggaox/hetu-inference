package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import org.dromara.ai.domain.vo.AlgorithmResultVo;
import org.dromara.ai.enumeration.ImageTaskStatus;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.json.utils.JsonUtils;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * ImageProcessingTask
 *
 * @author zhanggaoxue
 * @since 2025-08-19  10:45:48
 */
@Data
@TableName("ai_image_processing_task")
public class ImageProcessingTask implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "task_id", type = IdType.ASSIGN_ID)
    private Long taskId;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 原始图片URL
     */
    private String originalImageUrl;

    /**
     * 本地图片URL
     */
    private String localImageUrl;

    /**
     * 溯源图片URL
     */
    private String traceabilityImageUrl;

    /**
     * 处理后的图片URL
     */
    private String processedImageUrl;

    /**
     * 处理后的图片名
     */
    private String processedImageName;

    /**
     * 对比图片URL
     */
    private String comparisonImageUrl;

    /**
     * 本地图片URL
     */
    private String comparisonLocalImageUrl;

    /**
     * 任务状态
     */
    private ImageTaskStatus taskStatus;

    /**
     * 错误信息
     */
    private String errorMessage;

    /**
     * 分析结果
     */
    private String analysisResult;

    /**
     * 回调结果数据
     */
    private String callbackResult;

    /**
     * 响应结果数据
     */
    private String responseResult;

    /**
     * 重试次数
     */
    private Integer retryCount;

    /**
     * 下次重试时间
     */
    private Date nextRetryTime;

    /**
     * 图片接入自定义参数
     */
    private String imageExt;

    /**
     * 批处理任务ID
     */
    private Long batchTaskItemId;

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

    public AlgorithmResultVo.Result getAnalysisResultMap() {
        if (StringUtils.isBlank(analysisResult)) {
            return null;
        }
        return JsonUtils.parseObject(analysisResult, AlgorithmResultVo.Result.class);
    }

    public void setAnalysisResultMap(AlgorithmResultVo.Result result) {
        this.analysisResult = JsonUtils.toJsonString(result);
    }
}
