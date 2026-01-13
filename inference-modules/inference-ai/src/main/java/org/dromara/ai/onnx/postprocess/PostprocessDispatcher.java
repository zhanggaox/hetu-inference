package org.dromara.ai.onnx.postprocess;

import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.onnx.OnnxInferenceResult;

import java.util.ArrayList;
import java.util.List;

/**
 * 后处理分发器：注册多个 ModelPostprocessor，按顺序匹配 supports()。
 */
@Slf4j
public class PostprocessDispatcher {

    private final List<ModelPostprocessor> processors = new ArrayList<>();

    public PostprocessDispatcher() {
        // YOLO 系列
        processors.add(new YoloSegPostprocessor());
        processors.add(new YoloV5Postprocessor());
        processors.add(new YoloV8V11Postprocessor());

        // 预留位置（暂不实现）
        processors.add(new DetrPostprocessorStub());
        processors.add(new VitPostprocessorStub());
    }

    public PostprocessDispatcher register(ModelPostprocessor p) {
        processors.add(0, p); // 默认插队到前面
        return this;
    }

    public OnnxInferenceResult dispatch(PostprocessContext ctx) {
        for (ModelPostprocessor p : processors) {
            try {
                if (p.supports(ctx)) {
                    log.debug("Postprocess selected: {}", p.name());
                    return p.process(ctx);
                }
            } catch (Throwable t) {
                // supports 中出现异常不应该阻塞其他候选
                log.warn("Postprocess supports() error in {}: {}", p.name(), t.toString());
            }
        }
        throw new IllegalArgumentException("No postprocessor matched. meta=" + (ctx.getMeta() == null ? "null" : ctx.getMeta().toString()));
    }
}
