package org.dromara.ai.onnx.postprocess;

import lombok.Data;
import org.dromara.ai.onnx.OnnxPreprocessor;

import java.util.HashMap;
import java.util.Map;

/**
 * 后处理上下文：把推理输出 + 预处理 meta + 阈值/限流参数统一打包。
 */
@Data
public class PostprocessContext {
    /**
     * OrtValue.getValue() 的返回对象（通常是 float[][][] 或 float[][]）
     */
    private Object ortOutput;

    /**
     * 可选：多输出模型的全部输出（outputName -> OrtValue.getValue()）
     */
    private Map<String, Object> ortOutputs = new HashMap<>();

    /**
     * 预处理结果（gain/pad/orig/model dims 等）
     */
    private OnnxPreprocessor.PreprocessResult pre;

    /**
     * 置信度阈值
     */
    private float confThres = 0.25f;

    /**
     * NMS IoU 阈值
     */
    private float iouThres = 0.45f;

    /**
     * NMS 前最大候选数（Ultralytics: max_nms，常用 30000；<=0 表示不限制）
     */
    private int maxNms = 30000;

    /**
     * NMS 后最大输出数（Ultralytics: max_det，常用 300；<=0 表示不限制）
     */
    private int maxDet = 300;

    /**
     * 可选：在 maxNms 前再做一次 TopK（<=0 表示不限制）
     */
    private int topK = 3000;

    /**
     * 仅保留指定类别（null/空表示全类），例如 {0} 只检测 person
     */
    private int[] targetClasses;

    /**
     * 是否对类别分数做 sigmoid（若 onnx 输出为 logits，则需要 true）
     */
    private boolean applySigmoid = false;

    /**
     * 额外元数据（建议在加载模型时写入 modelType/modelNc/task 等，避免启发式误判）
     */
    private Map<String, Object> meta = new HashMap<>();
}
