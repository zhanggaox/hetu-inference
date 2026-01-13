package org.dromara.ai.onnx.postprocess;

import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.onnx.OnnxInferenceResult;

/**
 * YOLOv8 / YOLOv11 后处理（Ultralytics Detect 系列常见导出）：
 * - 特征维通常为 4 + nc = 4(xywh) + nc(classes)
 * - 无 objectness，conf = max(cls)
 * <p>
 * 增强点：
 * 1) supports 不再写死 84：优先使用 meta.yoloNc 做 (4+nc) 精准匹配；无 nc 时增加“是否像 v5 的 obj 列”启发式，避免误判。
 * 2) 可选：自动判断是否需要 sigmoid（当 ctx.applySigmoid=false 但类别分数出现 <0 或 >1 时，自动启用）
 * <p>
 * 强烈建议：
 * - 在 ctx.meta 中提供 modelType=yolov8/yolov11 与 yoloNc=类别数，避免误判/漏判。
 */
@Slf4j
public class YoloV8V11Postprocessor extends AbstractYoloPostprocessor {

    @Override
    public String name() {
        return "yolov8/yolov11";
    }

    @Override
    public boolean supports(PostprocessContext ctx) {
        // segment 任务由 YoloSegPostprocessor 处理，避免误判
        if (ctx != null && ctx.getMeta() != null) {
            Object task = ctx.getMeta().get("task");
            if (task != null) {
                String t = String.valueOf(task).toLowerCase();
                if ("segment".equals(t) || "seg".equals(t)) return false;
            }
        }

        if (ctx == null) return false;

        // 1) 最稳：显式指定模型类型
        Object mt = ctx.getMeta() != null ? ctx.getMeta().get("modelType") : null;
        if (mt != null) {
            String s = String.valueOf(mt).toLowerCase();
            if ("yolov8".equals(s) || "yolov11".equals(s)) return true;
        }

        int nc = parseNc(ctx);

        float[][] det = OutputAdapter.toDetNxF(ctx.getOrtOutput());
        if (det == null || det.length == 0) return false;
        int F = det[0].length;

        // 2) 次稳：显式提供 nc，则严格匹配 4+nc
        if (nc > 0) {
            return F == 4 + nc;
        }

        // 3) 兜底：典型 COCO 80 类（84 = 4 + 80）
        if (F == 84) return true;

        // 4) 启发式：F>=5 时尝试判定“是否像 v5 的 obj 列”
        //    - v5 典型为 5+nc（多一列 obj），若我们误把它当成 v8/v11，会导致类别列错位
        //    - 在没有 meta 的情况下，我们宁可保守一点：如果看起来像“有 obj”，则返回 false 交给 v5 处理器
        if (F >= 6 && F <= 512) {
            if (looksLikeHasObjectness(det, F)) {
                return false;
            }
        }

        // 对于自定义类别数的 v8/v11（例如 nc=1 => F=5），在无 meta 时允许命中
        // 但建议你仍显式传 yoloNc 或 modelType
        return F >= 5 && F <= 512;
    }

    @Override
    public OnnxInferenceResult process(PostprocessContext ctx) {
        if (ctx == null) throw new IllegalArgumentException("ctx is null");

        // 自动 sigmoid：当 applySigmoid=false 但类别分数明显不是概率（<0 或 >1）时自动打开
        boolean orig = ctx.isApplySigmoid();
        boolean autoEnabled = false;
        if (!orig) {
            try {
                float[][] det = OutputAdapter.toDetNxF(ctx.getOrtOutput());
                if (det != null && det.length > 0) {
                    int F = det[0].length;
                    // v8/v11: classStart=4
                    if (F > 4 && hasLogits(det, 4, F)) {
                        ctx.setApplySigmoid(true);
                        autoEnabled = true;
                    }
                }
            } catch (Throwable ignore) {
                // ignore auto detect failure
            }
        }

        try {
            if (autoEnabled) {
                log.debug("YOLOv8/v11 自动启用 sigmoid：检测到类别分数存在 <0 或 >1（疑似 logits 输出）");
            }
            return super.process(ctx);
        } finally {
            // 还原，避免 ctx 复用导致副作用
            if (autoEnabled) {
                ctx.setApplySigmoid(orig);
            }
        }
    }

    @Override
    protected YoloSpec spec(PostprocessContext ctx, int featureDim) {
        int nc = parseNc(ctx);
        if (nc <= 0) {
            // 无 meta 时从特征维推断：nc = F - 4（v8/v11）
            nc = featureDim - 4;
        }
        return new YoloSpec(false, 4, nc);
    }

    private int parseNc(PostprocessContext ctx) {
        if (ctx == null || ctx.getMeta() == null) return -1;

        // 新字段：modelNc（推荐）
        Object v = ctx.getMeta().get("modelNc");
        if (v == null) {
            // 兼容旧字段：yoloNc
            v = ctx.getMeta().get("yoloNc");
        }
        if (v == null) return -1;

        try {
            return Integer.parseInt(String.valueOf(v));
        } catch (Throwable ignore) {
            return -1;
        }

    }

    /**
     * 判断输出是否“像 logits”：在 classStart..F-1 采样若干行，只要出现 <0 或 >1 即认为是 logits。
     */
    private static boolean hasLogits(float[][] det, int classStart, int F) {
        int n = Math.min(det.length, 64);
        if (n <= 0) return false;

        int stepRow = Math.max(1, n / 16);
        int stepCol = Math.max(1, (F - classStart) / 8);

        for (int i = 0; i < n; i += stepRow) {
            float[] o = det[i];
            if (o == null || o.length < F) continue;

            for (int c = classStart; c < F; c += stepCol) {
                float v = o[c];
                if (v < 0.0f || v > 1.0f) return true;
            }
        }
        return false;
    }

    /**
     * 启发式判断是否存在 objectness 列（更像 YOLOv5）：比较第 5 列与后续类别列的相对大小。
     * 若 index4 经常显著大于 max(classStart=5..F-1)，则倾向认为 index4 是 obj。
     */
    private static boolean looksLikeHasObjectness(float[][] det, int F) {
        int n = Math.min(det.length, 64);
        if (n <= 0 || F < 6) return false;

        int hits = 0;
        int count = 0;
        float diffSum = 0.0f;

        for (int i = 0; i < n; i++) {
            float[] o = det[i];
            if (o == null || o.length < F) continue;

            float col4 = o[4];
            float bestCls = -Float.MAX_VALUE;
            for (int c = 5; c < F; c++) {
                if (o[c] > bestCls) bestCls = o[c];
            }
            if (bestCls > -Float.MAX_VALUE / 2) {
                float diff = col4 - bestCls;
                diffSum += diff;
                count++;
                if (diff > 0.2f) hits++; // col4 明显大于类别分数
            }
        }

        if (count == 0) return false;
        float ratio = (float) hits / count;
        float meanDiff = diffSum / count;

        // ratio 高 + 平均差值大 => 更像 obj 列
        return ratio >= 0.70f && meanDiff >= 0.10f;
    }
}
