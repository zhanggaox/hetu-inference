package org.dromara.ai.onnx.postprocess;

import org.dromara.ai.onnx.OnnxInferenceResult;

/**
 * 预留：ViT 分类后处理（暂未实现）
 */
public class VitPostprocessorStub implements ModelPostprocessor {

    @Override
    public String name() {
        return "vit(stub)";
    }

    @Override
    public boolean supports(PostprocessContext ctx) {
        Object mt = ctx != null && ctx.getMeta() != null ? ctx.getMeta().get("modelType") : null;
        return mt != null && String.valueOf(mt).toLowerCase().contains("vit");
    }

    @Override
    public OnnxInferenceResult process(PostprocessContext ctx) {
        throw new UnsupportedOperationException("ViT postprocess not implemented yet.");
    }
}
