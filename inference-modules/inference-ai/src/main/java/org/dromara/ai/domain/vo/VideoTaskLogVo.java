package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.VideoTaskLog;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 视频任务分析日志视图对象
 *
 * @author zhanggaoxue
 * @since 2025-08-28
 */
@Data
@AutoMapper(target = VideoTaskLog.class)
public class VideoTaskLogVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 日志ID(主键)
     */
    private Long logId;

    /**
     * 视频任务ID
     */
    private Long vTaskId;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 原始图片URL
     */
    private String originalImageUrl;

    /**
     * 追溯图
     */
    private String traceabilityImageUrl;

    /**
     * 处理后图片URL
     */
    private String processedImageUrl;

    /**
     * 帧ID
     */
    private Long frameId;

    /**
     * 分析结果数据
     */
    private String analysisResult;

    /**
     * 原始结果
     */
    private String originalResult;

    /**
     * 回调结果数据
     */
    private String callbackResult;

    /**
     * 记录时间
     */
    private Date logTime;
}
