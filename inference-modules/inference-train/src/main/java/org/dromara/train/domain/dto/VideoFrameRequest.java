package org.dromara.train.domain.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 视频抽帧请求参数
 *
 * @author hetu
 */
@Data
@Schema(description = "视频抽帧请求参数")
public class VideoFrameRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 视频文件夹路径
     */
    @NotBlank(message = "视频文件夹路径不能为空")
    @Schema(description = "视频文件夹路径", requiredMode = Schema.RequiredMode.REQUIRED)
    private String videoFolder;

    /**
     * 视频配置列表(每个视频的配置不同)
     */
    @NotEmpty(message = "视频配置列表不能为空")
    @Valid
    @Schema(description = "视频配置列表", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<VideoFrameConfig> videoConfigs;
}
