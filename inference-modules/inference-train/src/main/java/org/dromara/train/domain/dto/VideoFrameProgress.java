package org.dromara.train.domain.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 视频抽帧进度信息
 *
 * @author hetu
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "视频抽帧进度信息")
public class VideoFrameProgress implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 任务ID
     */
    @Schema(description = "任务ID")
    private String taskId;

    /**
     * 视频文件路径
     */
    @Schema(description = "视频文件路径")
    private String videoPath;

    /**
     * 当前处理的视频索引(从1开始)
     */
    @Schema(description = "当前处理的视频索引")
    private Integer currentIndex;

    /**
     * 总视频数量
     */
    @Schema(description = "总视频数量")
    private Integer totalCount;

    /**
     * 当前视频已抽取帧数
     */
    @Schema(description = "当前视频已抽取帧数")
    private Integer currentFrameCount;

    /**
     * 当前视频预计总帧数
     */
    @Schema(description = "当前视频预计总帧数")
    private Integer expectedFrameCount;

    /**
     * 整体进度百分比(0-100)
     */
    @Schema(description = "整体进度百分比")
    private Double progressPercent;

    /**
     * 状态: processing/success/failed
     */
    @Schema(description = "状态")
    private String status;

    /**
     * 消息描述
     */
    @Schema(description = "消息描述")
    private String message;

    /**
     * 错误信息(失败时)
     */
    @Schema(description = "错误信息")
    private String errorMessage;

    /**
     * 图片保存路径
     */
    @Schema(description = "图片保存路径")
    private String savePath;

    /**
     * 已耗时(毫秒)
     */
    @Schema(description = "已耗时(毫秒)")
    private Long elapsedTime;
}
