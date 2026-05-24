package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import org.dromara.ai.domain.vo.AlgorithmResultVo;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.json.utils.JsonUtils;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 视频任务分析日志
 *
 * @author zhanggaoxue
 * @since 2025-08-28
 */
@Data
@TableName("ai_video_task_log")
public class VideoTaskLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 日志ID(主键)
     */
    @TableId(value = "log_id", type = IdType.AUTO)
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
     * 溯源图URL
     */
    private String traceabilityImageUrl;

    /**
     * 处理后图片URL
     */
    private String processedImageUrl;

    /**
     * 处理后图片名
     */
    private String processedImageName;

    /**
     * 视频帧ID
     */
    private String frameId;

    /**
     * 分析结果数据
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
     * 原始结果
     */
    private String originalResult;

    /**
     * 批处理任务ID
     */
    private Long batchTaskItemId;

    /**
     * 记录时间
     */
    @TableField(fill = FieldFill.INSERT)
    private Date logTime;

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
