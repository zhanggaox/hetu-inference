package org.dromara.ai.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.dromara.ai.domain.Camera;
import org.dromara.ai.domain.CameraCondition;
import org.dromara.ai.enumeration.AccessType;
import org.dromara.ai.enumeration.VideoConfigMode;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 设备接入
 *
 * @author zhanggaoxue
 * @since 2025-08-18  15:48:20
 */
@Data
@AutoMapper(target = Camera.class, reverseConvertGenerate = false)
public class CameraBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 摄像头ID
     */
    @NotBlank(message = "摄像头ID不能为空")
    private String cameraId;

    /**
     * 摄像头名称（不填则使用摄像头ID）
     */
    private String cameraName;

    /**
     * 接入类型 0-视频流，1-图片，2-其他(暂不可用)
     */
    @NotNull(message = "接入类型不能为空")
    private AccessType accessType;

    /**
     * 图片保存天数
     */
    private Integer imageRetentionDays = 30;

    /**
     * 接出回调地址
     */
    private String callbackUrl;

    /**
     * 自定义参数，不做处理，回调时原样返回
     */
    private String custom;

    /**
     * 是否开启掩码，0 不开启，1 开启；默认为0
     */
    private Boolean isMask;

    /**
     * 是否开启多边形，0 不开启，1 开启；默认为0
     */
    private Boolean isPoly;

    /**
     * 是否启用
     */
    private Boolean enable = false;

    /**
     * 视频流地址 - 目前仅支持flv、rtmp
     */
    private String streamUrl;

    /**
     * 配置模式:0-轮巡,1-实时 - 视频流类型摄像头必需
     */
    private VideoConfigMode configMode;

    /**
     * 轮巡间隔（分钟） - 视频流类型摄像头&轮巡模式下必需
     */
    private Integer patrolInterval;

    /**
     * 分析时间段，格式：[{"startTime":"00:00","endTime":"23:59"}] - 视频流类型摄像头必需
     */
    private String analyzeTimeList;

    /**
     * 模型配置
     */
    private CameraCondition condition;

    /**
     * 配置场景
     */
    private List<Long> sceneIdList;
}
