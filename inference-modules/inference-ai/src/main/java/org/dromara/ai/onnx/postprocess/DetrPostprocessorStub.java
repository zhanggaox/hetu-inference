package org.dromara.ai.onnx.postprocess;

import org.dromara.ai.onnx.OnnxInferenceResult;

/**
 * 预留：DETR/Transformer Detector 后处理（暂未实现）
 */
public class DetrPostprocessorStub implements ModelPostprocessor {

    @Override
    public String name() {
        return "detr(stub)";
    }

    @Override
    public boolean supports(PostprocessContext ctx) {
        Object mt = ctx != null && ctx.getMeta() != null ? ctx.getMeta().get("modelType") : null;
        return mt != null && String.valueOf(mt).toLowerCase().contains("detr");
    }

    @Override
    public OnnxInferenceResult process(PostprocessContext ctx) {
        throw new UnsupportedOperationException("DETR postprocess not implemented yet.");
    }
}
