package org.dromara.ai.onnx.postprocess;

import org.dromara.ai.onnx.OnnxInferenceResult;

/**
 * 后处理器接口：根据模型输出与上下文，将 ORT 输出转换为统一的 OnnxInferenceResult。
 *
 * 说明：
 * - supports() 用于匹配当前模型/输出
 * - process() 执行真正的后处理
 */
public interface ModelPostprocessor {

    /** 后处理器名称（日志/诊断用） */
    String name();

    /** 是否支持当前上下文 */
    boolean supports(PostprocessContext ctx);

    /** 执行后处理 */
    OnnxInferenceResult process(PostprocessContext ctx);
}
