package org.dromara.train.domain.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 视频抽帧响应结果
 *
 * @author hetu
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "视频抽帧响应结果")
public class VideoFrameResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 视频文件路径
     */
    @Schema(description = "视频文件路径")
    private String videoPath;

    /**
     * 抽取的图片数量
     */
    @Schema(description = "抽取的图片数量")
    private Integer frameCount;

    /**
     * 图片保存路径
     */
    @Schema(description = "图片保存路径")
    private String savePath;

    /**
     * 处理状态(success/failed)
     */
    @Schema(description = "处理状态")
    private String status;

    /**
     * 错误信息(如果失败)
     */
    @Schema(description = "错误信息")
    private String errorMessage;

    /**
     * 处理耗时(毫秒)
     */
    @Schema(description = "处理耗时(毫秒)")
    private Long processingTime;
}
