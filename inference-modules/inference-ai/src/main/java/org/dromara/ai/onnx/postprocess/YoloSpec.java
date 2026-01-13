package org.dromara.ai.onnx.postprocess;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * YOLO 输出结构描述（用于统一 v5/v8/v11 的解析逻辑）
 */
@Data
@AllArgsConstructor
public class YoloSpec {
    /**
     * 是否包含 objectness
     */
    private boolean hasObjectness;

    /**
     * class scores 起始列（hasObjectness ? 5 : 4）
     */
    private int classStart;

    /**
     * 类别数（nc）
     */
    private int numClasses;
}
