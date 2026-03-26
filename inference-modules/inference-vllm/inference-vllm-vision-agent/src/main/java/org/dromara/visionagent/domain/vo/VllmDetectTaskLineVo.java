package org.dromara.visionagent.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.visionagent.domain.VllmDetectTaskLine;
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
@AutoMapper(target = VllmDetectTaskLine.class)
public class VllmDetectTaskLineVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long lineId;

    /**
     * 任务ID
     */
    private Long taskId;

    /**
     * 明细行状态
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
     * 本地图片URL
     */
    private String localImageUrl;

    /**
     * 本地图片URL
     */
    private String comparisonLocalImageUrl;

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
     * 错误信息
     */
    private String errorMessage;

    /**
     * 分析结果
     */
    private String analysisResult;

    /**
     * 检测目标数量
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
    private Date createTime;

    /**
     * 更新时间
     */
    private Date updateTime;
}
