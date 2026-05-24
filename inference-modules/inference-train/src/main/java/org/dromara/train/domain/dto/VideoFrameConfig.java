package org.dromara.train.domain.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 单个视频抽帧配置
 *
 * @author hetu
 */
@Data
@Schema(description = "单个视频抽帧配置")
public class VideoFrameConfig implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 视频文件路径
     */
    @Schema(description = "视频文件路径", requiredMode = Schema.RequiredMode.REQUIRED)
    private String videoPath;

    /**
     * 截取时间段列表(支持多个时间段)
     */
    @NotEmpty(message = "至少需要一个截取时间段")
    @Valid
    @Schema(description = "截取时间段列表", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<TimeSegment> timeSegments;

    /**
     * 每秒抽取帧数
     */
    @Schema(description = "每秒抽取帧数", requiredMode = Schema.RequiredMode.REQUIRED)
    private Integer framesPerSecond;

    /**
     * 图片保存路径
     */
    @Schema(description = "图片保存路径", requiredMode = Schema.RequiredMode.REQUIRED)
    private String savePath;

    /**
     * 时间段配置
     */
    @Data
    @Schema(description = "时间段配置")
    public static class TimeSegment implements Serializable {
        
        private static final long serialVersionUID = 1L;

        /**
         * 截取开始时间(秒)
         */
        @Schema(description = "截取开始时间(秒)", requiredMode = Schema.RequiredMode.REQUIRED)
        private Double startTime;

        /**
         * 截取结束时间(秒)
         */
        @Schema(description = "截取结束时间(秒)", requiredMode = Schema.RequiredMode.REQUIRED)
        private Double endTime;

        /**
         * 时间段标识(可选,用于区分不同时间段)
         */
        @Schema(description = "时间段标识")
        private String segmentId;
    }
}
