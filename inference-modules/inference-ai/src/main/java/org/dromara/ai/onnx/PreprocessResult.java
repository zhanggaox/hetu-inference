package org.dromara.ai.onnx;

import lombok.Data;

@Data
public class PreprocessResult {
    /**
     * 处理后的浮点数组
     */
    private float[] data;

    /**
     * 缩放比例（原始宽度 / 缩放后宽度）
     */
    private double scaleRatio;

    /**
     * 原始图像宽度
     */
    private int originalWidth;

    /**
     * 原始图像高度
     */
    private int originalHeight;

    /**
     * 实际缩放后的图像宽度（用于创建张量）
     */
    private int resizedWidth;

    /**
     * 实际缩放后的图像高度（用于创建张量）
     */
    private int resizedHeight;

    public PreprocessResult(float[] data, double scaleRatio, int originalWidth, int originalHeight,
                           int resizedWidth, int resizedHeight) {
        this.data = data;
        this.scaleRatio = scaleRatio;
        this.originalWidth = originalWidth;
        this.originalHeight = originalHeight;
        this.resizedWidth = resizedWidth;
        this.resizedHeight = resizedHeight;
    }
}
