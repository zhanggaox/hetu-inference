package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.Camera;
import org.dromara.ai.domain.CameraCondition;
import org.dromara.ai.enumeration.AccessType;
import org.dromara.ai.enumeration.CameraStatus;
import org.dromara.ai.enumeration.VideoConfigMode;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 摄像头
 *
 * @author zhanggaoxue
 * @since 2025-08-18  15:48:20
 */
@Data
@AutoMapper(target = Camera.class)
public class CameraVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    /**
     * 摄像头ID
     */
    private String cameraId;

    private String cameraName;

    /**
     * 接入类型 视频流：VIDEO_STREAM 图片：IMAGE
     */
    private AccessType accessType;

    /**
     * 图片保留天数 默认30
     */
    private Integer imageRetentionDays;

    /**
     * 默认回调URL
     */
    private String callbackUrl;

    /**
     * 摄像头状态
     */
    private CameraStatus cameraStatus;

    /**
     * 视频流地址
     */
    private String streamUrl;

    /**
     * 配置模式:0-轮巡,1-实时
     */
    private VideoConfigMode configMode;

    /**
     * 轮巡间隔 （分钟）
     */
    private Integer patrolInterval;

    /**
     * 分析时间段，格式：[{"startTime":"00:00","endTime":"23:59"}]
     */
    private String analyzeTimeList;

    /**
     * 自定义字段
     */
    private String custom;

    /**
     * 是否生成掩码信息
     */
    private Boolean isMask;

    /**
     * 是否生成多边形
     */
    private Boolean isPoly;

    /**
     * 配置场景
     */
    private List<Long> sceneIdList;

    /**
     * 模型条件
     */
    private CameraCondition condition;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新时间
     */
    private Date updateTime;

    private List<Camera.AnalyzeTime> analyzeTimeListObj;

    /**
     * 重试次数
     */
    private Integer retryCount;

    /**
     * 最大重试次数
     */
    private Integer maxRetryCount;

    @Data
    public static class AnalyzeTime {
        private String startTime;
        private String endTime;
    }
}
