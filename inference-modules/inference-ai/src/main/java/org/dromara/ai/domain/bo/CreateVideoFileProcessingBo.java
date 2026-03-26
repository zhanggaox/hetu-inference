package org.dromara.ai.domain.bo;

import lombok.Data;


/**
 * 创建视频分析任务
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:01:51
 */
@Data
public class CreateVideoFileProcessingBo {

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 视频文件URL
     */
    private String fileUrl;

    /**
     * 接入自定义参数
     */
    private String imageExt;

    /**
     * 批处理任务ID
     */
    private Long batchTaskItemId;
}
