package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.enumeration.ImageTaskStatus;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * ImageProcessingTaskVo
 *
 * @author zhanggaoxue
 * @since 2025-08-19  10:45:48
 */
@Data
@AutoMapper(target = ImageProcessingTask.class)
public class ImageProcessingTaskVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 任务ID
     */
    private Long taskId;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 模型ID
     */
    private Long modelId;

    /**
     * 原始图片URL
     */
    private String originalImageUrl;

    /**
     * 本地图片URL
     */
    private String localImageUrl;

    /**
     * 处理后的图片URL
     */
    private String processedImageUrl;

    /**
     * 任务状态,等待:0 分析中:1 完成:2 失败:3 重试:4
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
}
