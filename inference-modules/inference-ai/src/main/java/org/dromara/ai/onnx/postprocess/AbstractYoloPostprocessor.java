package org.dromara.ai.onnx.postprocess;

import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.onnx.OnnxInferenceResult;
import org.dromara.ai.onnx.OnnxPreprocessor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * YOLO 系列通用后处理基类：
 * - 解析输出 -> 候选框（model/letterbox 坐标系）
 * - topK/maxNms 截断
 * - NMS（class-aware）
 * - maxDet 截断
 * - scale_boxes（NMS 后再还原到原图）
 */
@Slf4j
public abstract class AbstractYoloPostprocessor implements ModelPostprocessor {

    /**
     * 子类需要给出 spec（是否有 obj、cls 起点、nc）
     */
    protected abstract YoloSpec spec(PostprocessContext ctx, int featureDim);

    @Override
    public OnnxInferenceResult process(PostprocessContext ctx) {
        if (ctx == null || ctx.getPre() == null) {
            throw new IllegalArgumentException("PostprocessContext/pre is null");
        }

        // Ultralytics: agnostic_nms=true 表示“类无关 NMS”（所有类别一起抑制），false 表示按类别分组 NMS（默认）
        boolean agnosticNms = getMetaBool(ctx, "agnostic_nms", "agnosticNms"); // 兼容：有人把 agnostic_nms 存成 nms
        // 若模型本身已内置 NMS（end2end 导出），可通过 meta 标记跳过 NMS（仅对“已是最终框输出”的模型有效）
        boolean builtInNms = getMetaBool(ctx, "nms", "builtInNms", "hasNms", "skipNms");

        float[][] det = OutputAdapter.toDetNxF(ctx.getOrtOutput(), builtInNms);
        if (det == null || det.length == 0) {
            return empty(ctx.getPre());
        }

        OnnxPreprocessor.PreprocessResult pre = ctx.getPre();
        int modelW = pre.getModelWidth();
        int modelH = pre.getModelHeight();

        int F = det[0].length;
        YoloSpec spec = spec(ctx, F);
        final int requiredDim = Math.max(4, spec.getClassStart() + spec.getNumClasses());

        if (spec.getNumClasses() <= 0) {
            log.warn("Invalid YOLO spec numClasses: F={}, spec={}", F, spec);
        }

        if (builtInNms){
            return processEndToEndOutput2(det, pre, ctx);
        }

        // 坐标是否归一化（0~1）
        boolean coordsNormalized = isCoordsNormalized(det);

        // 1) 解析候选（model 坐标系）
        List<OnnxInferenceResult.DetectionBox> candidates = new ArrayList<>(Math.min(det.length, 4096));

        for (float[] o : det) {
            if (o == null || o.length < requiredDim) continue;

            float xc = o[0];
            float yc = o[1];
            float w = o[2];
            float h = o[3];

            if (coordsNormalized) {
                xc *= modelW;
                yc *= modelH;
                w *= modelW;
                h *= modelH;
            }

            float obj = spec.isHasObjectness() ? o[4] : 1.0f;
            if (ctx.isApplySigmoid() && spec.isHasObjectness()) {
                obj = sigmoid(obj);
            }

            int bestId = -1;
            float bestScore = -Float.MAX_VALUE;

            // 单类/少类快速路径
            int[] targets = ctx.getTargetClasses();
            if (targets != null && targets.length > 0) {
                if (targets.length == 1) {
                    int tid = targets[0];
                    if (tid < 0 || tid >= spec.getNumClasses()) continue;
                    float s = o[spec.getClassStart() + tid];
                    if (ctx.isApplySigmoid()) s = sigmoid(s);
                    bestId = tid;
                    bestScore = s;
                } else {
                    for (int tid : targets) {
                        if (tid < 0 || tid >= spec.getNumClasses()) continue;
                        float s = o[spec.getClassStart() + tid];
                        if (ctx.isApplySigmoid()) s = sigmoid(s);
                        if (s > bestScore) {
                            bestScore = s;
                            bestId = tid;
                        }
                    }
                    if (bestId < 0) continue;
                }
            } else {
                for (int c = 0; c < spec.getNumClasses(); c++) {
                    float s = o[spec.getClassStart() + c];
                    if (ctx.isApplySigmoid()) s = sigmoid(s);
                    if (s > bestScore) {
                        bestScore = s;
                        bestId = c;
                    }
                }
            }

            float conf = spec.isHasObjectness() ? (obj * bestScore) : bestScore;
            if (conf < ctx.getConfThres()) continue;

            float x1 = xc - w / 2.0f;
            float y1 = yc - h / 2.0f;
            float x2 = xc + w / 2.0f;
            float y2 = yc + h / 2.0f;

            // clip to model space
            x1 = clamp(x1, 0, modelW - 1);
            y1 = clamp(y1, 0, modelH - 1);
            x2 = clamp(x2, 0, modelW - 1);
            y2 = clamp(y2, 0, modelH - 1);
            if (x2 <= x1 || y2 <= y1) continue;

            candidates.add(new OnnxInferenceResult.DetectionBox(x1, y1, x2, y2, conf, bestId));
        }

        if (candidates.isEmpty()) {
            return empty(pre);
        }

        // 2) 排序
        candidates.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());

        // 3) topK
        int topK = ctx.getTopK();
        if (topK > 0 && candidates.size() > topK) {
            candidates = new ArrayList<>(candidates.subList(0, topK));
        }

        // 4) maxNms（Ultralytics: max_nms）
        int maxNms = ctx.getMaxNms();
        if (maxNms > 0 && candidates.size() > maxNms) {
            candidates = new ArrayList<>(candidates.subList(0, maxNms));
        }

        // 5) NMS（仍在 model 坐标系）
        List<OnnxInferenceResult.DetectionBox> keptModel;
        if (builtInNms) {
            keptModel = candidates; // 已是最终框，跳过 NMS
        } else {
            keptModel = NmsUtil.nms(candidates, ctx.getConfThres(), ctx.getIouThres(), agnosticNms);
        }

        // 6) maxDet（Ultralytics: max_det）
        keptModel.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
        int maxDet = ctx.getMaxDet();
        if (maxDet > 0 && keptModel.size() > maxDet) {
            keptModel = new ArrayList<>(keptModel.subList(0, maxDet));
        }

        // 7) scale_boxes：NMS 后再回原图坐标系（与 Ultralytics 对齐）
        List<OnnxInferenceResult.DetectionBox> keptOrig = new ArrayList<>(keptModel.size());
        float gain = pre.getGain();
        float padX = pre.getPadX();
        float padY = pre.getPadY();

        for (OnnxInferenceResult.DetectionBox b : keptModel) {
            float x1 = (b.getX1() - padX) / gain;
            float y1 = (b.getY1() - padY) / gain;
            float x2 = (b.getX2() - padX) / gain;
            float y2 = (b.getY2() - padY) / gain;

            x1 = clamp(x1, 0, pre.getOriginalWidth() - 1);
            y1 = clamp(y1, 0, pre.getOriginalHeight() - 1);
            x2 = clamp(x2, 0, pre.getOriginalWidth() - 1);
            y2 = clamp(y2, 0, pre.getOriginalHeight() - 1);

            if (x2 <= x1 || y2 <= y1) continue;
            keptOrig.add(new OnnxInferenceResult.DetectionBox(x1, y1, x2, y2, b.getConfidence(), b.getClassId()));
        }

        OnnxInferenceResult out = new OnnxInferenceResult();
        out.setBoxes(keptOrig);
        out.setImageWidth(pre.getOriginalWidth());
        out.setImageHeight(pre.getOriginalHeight());
        out.setOriginalWidth(pre.getOriginalWidth());
        out.setOriginalHeight(pre.getOriginalHeight());

        // scaleRatio: 原始 / (等比缩放后)  ~= 1/gain
        if (gain > 1e-9f) {
            out.setScaleRatio(1.0 / gain);
        } else {
            out.setScaleRatio(1.0);
        }

        return out;
    }

    protected OnnxInferenceResult empty(OnnxPreprocessor.PreprocessResult pre) {
        OnnxInferenceResult out = new OnnxInferenceResult();
        out.setBoxes(new ArrayList<>());
        out.setImageWidth(pre.getOriginalWidth());
        out.setImageHeight(pre.getOriginalHeight());
        out.setOriginalWidth(pre.getOriginalWidth());
        out.setOriginalHeight(pre.getOriginalHeight());
        out.setScaleRatio(1.0);
        return out;
    }

    protected boolean isCoordsNormalized(float[][] det) {
        int sample = Math.min(det.length, 30);
        int hit = 0;
        for (int i = 0; i < sample; i++) {
            float[] o = det[i];
            if (o == null || o.length < 4) continue;
            float m = maxAbs(o[0], o[1], o[2], o[3]);
            if (m <= 1.5f) hit++;
        }
        return hit >= sample * 0.7;
    }

    private float maxAbs(float a, float b, float c, float d) {
        float m = Math.max(Math.abs(a), Math.abs(b));
        m = Math.max(m, Math.abs(c));
        m = Math.max(m, Math.abs(d));
        return m;
    }

    protected float sigmoid(float x) {
        if (x >= 16f) return 1.0f;
        if (x <= -16f) return 0.0f;
        return (float) (1.0 / (1.0 + Math.exp(-x)));
    }

    protected float clamp(float v, float lo, float hi) {
        if (v < lo) return lo;
        if (v > hi) return hi;
        return v;
    }

    private static boolean getMetaBool(PostprocessContext ctx, String... keys) {
        if (ctx == null || ctx.getMeta() == null || keys == null) return false;
        for (String k : keys) {
            if (k == null) continue;
            Object v = ctx.getMeta().get(k);
            if (v == null) continue;
            String s = String.valueOf(v).trim().toLowerCase();
            if (s.isEmpty()) continue;
            if ("true".equals(s) || "1".equals(s) || "yes".equals(s) || "y".equals(s)) return true;
            if ("false".equals(s) || "0".equals(s) || "no".equals(s) || "n".equals(s)) return false;
            // 兜底：Boolean.valueOf
            try {
                return Boolean.parseBoolean(s);
            } catch (Throwable ignore) {
            }
        }
        return false;
    }

    /**
     * 处理端到端模型输出 [batch, num_detections, 6] 格式 [x,y,w,h,conf,classId]
     */
    private OnnxInferenceResult processEndToEndOutput(float[][] det, OnnxPreprocessor.PreprocessResult pre, PostprocessContext ctx) {
        int modelW = pre.getModelWidth();
        int modelH = pre.getModelHeight();
        float gain = pre.getGain();
        float padX = pre.getPadX();
        float padY = pre.getPadY();

        List<OnnxInferenceResult.DetectionBox> detections = new ArrayList<>();

        for (float[] detection : det) {
            if (detection.length < 6) continue;

            float x_center = detection[0];
            float y_center = detection[1];
            float width = detection[2];
            float height = detection[3];
            float conf = detection[4];
            float classId = detection[5];

            // 检查置信度阈值
            if (conf < ctx.getConfThres()) continue;

            // 跳过填充的无效检测（如果w和h都接近0）
            if (width <= 0 || height <= 0) continue;

            // 转换中心点坐标为角点坐标
            float x1 = x_center - width / 2.0f;
            float y1 = y_center - height / 2.0f;
            float x2 = x_center + width / 2.0f;
            float y2 = y_center + height / 2.0f;

            // 转换到原始图像坐标系
            x1 = (x1 - padX) / gain;
            y1 = (y1 - padY) / gain;
            x2 = (x2 - padX) / gain;
            y2 = (y2 - padY) / gain;

            // 限制在图像范围内
            x1 = clamp(x1, 0, pre.getOriginalWidth() - 1);
            y1 = clamp(y1, 0, pre.getOriginalHeight() - 1);
            x2 = clamp(x2, 0, pre.getOriginalWidth() - 1);
            y2 = clamp(y2, 0, pre.getOriginalHeight() - 1);

            if (x2 <= x1 || y2 <= y1) continue;

            OnnxInferenceResult.DetectionBox box = new OnnxInferenceResult.DetectionBox(
                x1, y1, x2, y2, conf, (int) classId
            );
            detections.add(box);
        }

        // 按置信度排序
        detections.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());

        // 应用最大检测数量限制
        int maxDet = ctx.getMaxDet();
        if (maxDet > 0 && detections.size() > maxDet) {
            detections = new ArrayList<>(detections.subList(0, maxDet));
        }

        OnnxInferenceResult out = new OnnxInferenceResult();
        out.setBoxes(detections);
        out.setImageWidth(pre.getOriginalWidth());
        out.setImageHeight(pre.getOriginalHeight());
        out.setOriginalWidth(pre.getOriginalWidth());
        out.setOriginalHeight(pre.getOriginalHeight());

        if (gain > 1e-9f) {
            out.setScaleRatio(1.0 / gain);
        } else {
            out.setScaleRatio(1.0);
        }

        return out;
    }


    /**
     * 处理端到端模型输出 [batch, num_detections, 6] 格式 [x1,y1,x2,y2,conf,classId]
     */
    private OnnxInferenceResult processEndToEndOutput2(float[][] det, OnnxPreprocessor.PreprocessResult pre, PostprocessContext ctx) {
        int modelW = pre.getModelWidth();
        int modelH = pre.getModelHeight();
        float gain = pre.getGain();
        float padX = pre.getPadX();
        float padY = pre.getPadY();

        List<OnnxInferenceResult.DetectionBox> detections = new ArrayList<>();

        for (float[] detection : det) {
            if (detection.length < 6) continue;

            float x1 = detection[0];  // 左上角x
            float y1 = detection[1];  // 左上角y
            float x2 = detection[2];  // 右下角x
            float y2 = detection[3];  // 右下角y
            float conf = detection[4];
            float classId = detection[5];

            // 检查置信度阈值
            if (conf < ctx.getConfThres()) continue;

            // 跳过填充的无效检测（如果坐标都是0或者x2 <= x1 或 y2 <= y1）
            if (x2 <= x1 || y2 <= y1 || x1 < 0 || y1 < 0) continue;

            // 转换到原始图像坐标系
            float origX1 = (x1 - padX) / gain;
            float origY1 = (y1 - padY) / gain;
            float origX2 = (x2 - padX) / gain;
            float origY2 = (y2 - padY) / gain;

            // 限制在图像范围内
            origX1 = clamp(origX1, 0, pre.getOriginalWidth() - 1);
            origY1 = clamp(origY1, 0, pre.getOriginalHeight() - 1);
            origX2 = clamp(origX2, 0, pre.getOriginalWidth() - 1);
            origY2 = clamp(origY2, 0, pre.getOriginalHeight() - 1);

            if (origX2 <= origX1 || origY2 <= origY1) continue;

            OnnxInferenceResult.DetectionBox box = new OnnxInferenceResult.DetectionBox(
                origX1, origY1, origX2, origY2, conf, (int) classId
            );
            detections.add(box);
        }

        // 按置信度排序
        detections.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());

        // 应用最大检测数量限制
        int maxDet = ctx.getMaxDet();
        if (maxDet > 0 && detections.size() > maxDet) {
            detections = new ArrayList<>(detections.subList(0, maxDet));
        }

        OnnxInferenceResult out = new OnnxInferenceResult();
        out.setBoxes(detections);
        out.setImageWidth(pre.getOriginalWidth());
        out.setImageHeight(pre.getOriginalHeight());
        out.setOriginalWidth(pre.getOriginalWidth());
        out.setOriginalHeight(pre.getOriginalHeight());

        if (gain > 1e-9f) {
            out.setScaleRatio(1.0 / gain);
        } else {
            out.setScaleRatio(1.0);
        }

        return out;
    }
}
