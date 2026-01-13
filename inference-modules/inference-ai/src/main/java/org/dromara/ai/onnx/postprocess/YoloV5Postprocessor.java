package org.dromara.ai.onnx.postprocess;

/**
 * YOLOv5 后处理（典型导出）：
 * - 特征维常见为 5 + nc = 4(xywh) + 1(obj) + nc(classes)
 * - conf = obj * max(cls)
 * <p>
 * 建议：
 * - 在 ctx.meta 里写入 modelType=yolov5、yoloNc=类别数（更稳）。
 */
public class YoloV5Postprocessor extends AbstractYoloPostprocessor {

    @Override
    public String name() {
        return "yolov5";
    }

    @Override
    public boolean supports(PostprocessContext ctx) {
        // segment 任务由 YoloSegPostprocessor 处理
        if (ctx != null && ctx.getMeta() != null) {
            Object task = ctx.getMeta().get("task");
            if (task != null) {
                String t = String.valueOf(task).toLowerCase();
                if ("segment".equals(t) || "seg".equals(t)) return false;
            }
        }

        if (ctx == null) return false;

        Object mt = ctx.getMeta() != null ? ctx.getMeta().get("modelType") : null;
        if (mt != null && "yolov5".equalsIgnoreCase(String.valueOf(mt))) {
            return true;
        }

        int nc = parseNc(ctx);

        float[][] det = OutputAdapter.toDetNxF(ctx.getOrtOutput());
        if (det == null || det.length == 0) return false;
        int F = det[0].length;

        if (nc > 0) {
            return F == 5 + nc; // v5: 4 + obj + nc
        }

        // 兜底：典型 COCO 80 类导出（85 = 5 + 80）
        // 若nc 不是 80，请务必在 meta 中传入 yoloNc 或 modelType，避免误判。
        return F == 85;
    }

    @Override
    protected YoloSpec spec(PostprocessContext ctx, int featureDim) {
        int nc = parseNc(ctx);
        if (nc <= 0) {
            nc = Math.max(0, featureDim - 5);
        }
        return new YoloSpec(true, 5, nc);
    }

    private int parseNc(PostprocessContext ctx) {
        if (ctx == null || ctx.getMeta() == null) return -1;

        Object v = ctx.getMeta().get("modelNc");
        if (v == null) {
            v = ctx.getMeta().get("yoloNc");
        }
        if (v == null) return -1;

        try {
            return Integer.parseInt(String.valueOf(v));
        } catch (Throwable ignore) {
            return -1;
        }
    }
}
