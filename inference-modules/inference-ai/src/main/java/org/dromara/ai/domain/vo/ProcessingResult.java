package org.dromara.ai.domain.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.awt.image.BufferedImage;

/**
 * 回调后处理结果类
 */
@Data
public class ProcessingResult {

    /**
     * 处理后结果数据
     */
    private AnalysisResultVo analysisResult;

    /**
     * 原始图
     */
    private BufferedImage image;

    /**
     * 溯源图片
     */
    private BufferedImage traceabilityImage;

    /**
     * 结果图
     */
    private BufferedImage processedImage;

    /**
     * 是否回调
     */
    private Boolean callBack;

    /**
     * 是否有结果
     */
    private Boolean hasResult;
}
