package org.dromara.ai.domain.bo;

import lombok.Data;


/**
 * 创建图片分析任务
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:01:51
 */
@Data
public class CreateImageProcessingBo {

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 图片URL
     */
    private String imageUrl;

    /**
     * 对比图片URL
     */
    private String comparisonImageUrl;

    /**
     * 图片接入自定义参数
     */
    private String imageExt;

    /**
     * 批处理任务ID
     */
    private Long batchTaskItemId;
}
