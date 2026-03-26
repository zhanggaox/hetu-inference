package org.dromara.ai.onnx.postprocess;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacpp.indexer.FloatIndexer;
import org.bytedeco.javacpp.indexer.IntIndexer;
import org.bytedeco.javacpp.indexer.UByteIndexer;
import org.bytedeco.opencv.global.opencv_core;
import org.bytedeco.opencv.global.opencv_imgproc;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.MatVector;
import org.bytedeco.opencv.opencv_core.Rect;
import org.bytedeco.opencv.opencv_core.Size;
import org.dromara.ai.onnx.OnnxInferenceResult;

import java.util.*;

/**
 * Ultralytics YOLO Segment 后处理（支持 YOLOv8-seg / YOLO11-seg 等常见导出）
 * <p>
 * 典型输出：
 * - det: [1][F][N] 或 [N][F]，其中 F = 4(xywh) + nc(classes) (+ 1 obj 可选) + nm(mask coeffs)
 * - proto: [1][nm][mh][mw]
 * <p>
 * 输出填充：
 * - boxes：实例框（还原到原图坐标）
 * - masks：每个实例一张二值掩码（原图分辨率），并计算 ratio 占比
 * - polygons：从掩码提取最大外轮廓（失败则退化为 box 四边形）
 * <p>
 * 说明：
 * - NMS 默认在 model(letterbox) 坐标系做，NMS 后再 scale_boxes 回原图
 * - 若 metadata 标记 builtInNms=true（end2end），将跳过 NMS（仅对输出已是最终框时适用）
 */
@Slf4j
public class YoloSegPostprocessor implements ModelPostprocessor {

    @Override
    public String name() {
        return "yolo-seg";
    }

    @Override
    public boolean supports(PostprocessContext ctx) {
        if (ctx == null || ctx.getMeta() == null) return false;
        Object task = ctx.getMeta().get("task");
        if (task == null) return false;
        String t = String.valueOf(task).toLowerCase();
        if (!"segment".equals(t) && !"seg".equals(t)) return false;

        // 只要能拿到 proto（float[][][][]）就认为可处理
        Object[] pair = OutputAdapter.pickYoloSegDetAndProto(ctx);
        return pair[0] != null && pair[1] instanceof float[][][][];
    }

    @Override
    public OnnxInferenceResult process(PostprocessContext ctx) {
        Object[] pair = OutputAdapter.pickYoloSegDetAndProto(ctx);
        Object detObj = pair[0];
        Object protoObj = pair[1];

        if (detObj == null) throw new IllegalArgumentException("YOLO-seg det output is null");
        if (!(protoObj instanceof float[][][][])) {
            throw new IllegalArgumentException("YOLO-seg proto output missing or type mismatch (expect float[][][][])");
        }

        // det 的 layout 在不同导出下可能是 [1][F][N] 或 [1][N][F]，而 seg(end2end) 内置 NMS 还会把 det 变成 xyxy+conf+cls+coeff
        // 因此先解析 proto 拿到 nm，再按 expectedF 做强约束适配 det。
        float[][][][] p4 = (float[][][][]) protoObj;   // [1][nm][mh][mw]
        float[][][] proto = p4[0];
        int nm = proto.length;
        int mh = proto[0].length;
        int mw = proto[0][0].length;

        boolean builtInNms = getMetaBool(ctx, "nms", "builtInNms", "hasNms", "skipNms");

        // end2end(seg 内置 NMS) 常见输出：每行 [x1,y1,x2,y2,conf,classId, coeff(nm)]
        // expectedFEnd2End = 6 + nm
        int expectedFEnd2End = 6 + nm;

        float[][] det = toDetNxFSeg(detObj, builtInNms ? expectedFEnd2End : -1);
        if (det == null || det.length == 0) {
            return emptyResult(ctx);
        }

        int F = det[0].length;

        // 进入 end2end 分支（仅当 builtInNms=true 且 F 恰好匹配 6+nm）
        if (builtInNms && F == expectedFEnd2End) {
            return processEnd2End(ctx, det, proto, nm, mh, mw);
        }
        // [1][nm][mh][mw]
        proto = p4[0];
        nm = proto.length;
        mh = proto[0].length;
        mw = proto[0][0].length;

        // 推断 nc 与是否含 obj
        int ncMeta = parseIntMeta(ctx, "modelNc", "yoloNc", -1);
        int ncNoObj = F - 4 - nm;
        int ncWithObj = F - 5 - nm;

        boolean hasObj;
        int nc;
        int classStart;

        if (ncMeta > 0) {
            // 以 meta 为准：先尝试无 obj，再尝试有 obj
            if (F == 4 + ncMeta + nm) {
                hasObj = false;
                nc = ncMeta;
                classStart = 4;
            } else if (F == 5 + ncMeta + nm) {
                hasObj = true;
                nc = ncMeta;
                classStart = 5;
            } else {
                // meta 不匹配时退回推断
                hasObj = ncWithObj > 0 && ncWithObj != ncNoObj;
                nc = (hasObj ? ncWithObj : ncNoObj);
                classStart = hasObj ? 5 : 4;
            }
        } else {
            hasObj = ncWithObj > 0 && ncWithObj != ncNoObj;
            nc = (hasObj ? ncWithObj : ncNoObj);
            classStart = hasObj ? 5 : 4;
        }

        if (nc <= 0) {
            log.warn("无法推断 nc：F={}, nm={}, meta.modelNc={}", F, nm, ncMeta);
            return emptyResult(ctx);
        }

        final int requiredDim = classStart + nc + nm;

        // 自动 sigmoid：当 applySigmoid=false 但类别分数出现 <0 或 >1 时开启（含 obj 列也一并 sigmoid）
        boolean applySigmoid = ctx.isApplySigmoid();
        if (!applySigmoid) {
            if (hasLogits(det, classStart, classStart + nc)) {
                applySigmoid = true;
                log.debug("YOLO-seg 自动启用 sigmoid：检测到类别分数存在 <0 或 >1（疑似 logits）");
            }
        }

        // 1) 解析候选（在 model 坐标系）
        List<OnnxInferenceResult.DetectionBox> candidates = new ArrayList<>(Math.min(det.length, 4096));
        IdentityHashMap<OnnxInferenceResult.DetectionBox, float[]> coeffMap = new IdentityHashMap<>();

        int modelW = ctx.getPre().getModelWidth();
        int modelH = ctx.getPre().getModelHeight();

        for (float[] o : det) {
            if (o == null || o.length < requiredDim) continue;

            float xc = o[0], yc = o[1], w = o[2], h = o[3];

            float obj = 1.0f;
            if (hasObj) {
                obj = o[4];
                if (applySigmoid) obj = sigmoid(obj);
            }

            int bestId = -1;
            float bestCls = -Float.MAX_VALUE;

            if (ctx.getTargetClasses() != null && ctx.getTargetClasses().length > 0) {
                if (ctx.getTargetClasses().length == 1) {
                    int tid = ctx.getTargetClasses()[0];
                    if (tid < 0 || tid >= nc) continue;
                    float s = o[classStart + tid];
                    if (applySigmoid) s = sigmoid(s);
                    bestId = tid;
                    bestCls = s;
                } else {
                    for (int tid : ctx.getTargetClasses()) {
                        if (tid < 0 || tid >= nc) continue;
                        float s = o[classStart + tid];
                        if (applySigmoid) s = sigmoid(s);
                        if (s > bestCls) {
                            bestCls = s;
                            bestId = tid;
                        }
                    }
                    if (bestId < 0) continue;
                }
            } else {
                for (int c = 0; c < nc; c++) {
                    float s = o[classStart + c];
                    if (applySigmoid) s = sigmoid(s);
                    if (s > bestCls) {
                        bestCls = s;
                        bestId = c;
                    }
                }
            }

            float conf = hasObj ? (obj * bestCls) : bestCls;
            if (conf < ctx.getConfThres()) continue;

            float x1 = xc - w / 2.0f;
            float y1 = yc - h / 2.0f;
            float x2 = xc + w / 2.0f;
            float y2 = yc + h / 2.0f;

            x1 = clamp(x1, 0, modelW - 1);
            y1 = clamp(y1, 0, modelH - 1);
            x2 = clamp(x2, 0, modelW - 1);
            y2 = clamp(y2, 0, modelH - 1);

            if (x2 <= x1 || y2 <= y1) continue;

            OnnxInferenceResult.DetectionBox box = new OnnxInferenceResult.DetectionBox(x1, y1, x2, y2, conf, bestId);
            candidates.add(box);

            float[] coeff = new float[nm];
            int coeffStart = classStart + nc;
            System.arraycopy(o, coeffStart, coeff, 0, nm);
            coeffMap.put(box, coeff);
        }

        if (candidates.isEmpty()) return emptyResult(ctx);

        // 2) TopK / maxNms（按置信度截断）
        candidates.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());

        int topK = ctx.getTopK();
        if (topK > 0 && candidates.size() > topK) {
            candidates = new ArrayList<>(candidates.subList(0, topK));
        }

        int maxNms = ctx.getMaxNms();
        if (maxNms > 0 && candidates.size() > maxNms) {
            candidates = new ArrayList<>(candidates.subList(0, maxNms));
        }

        // 3) NMS
        boolean agnosticNms = getMetaBool(ctx, "agnostic_nms", "agnosticNms");
        List<OnnxInferenceResult.DetectionBox> keptModel;
        if (builtInNms) {
            keptModel = candidates;
        } else {
            keptModel = NmsUtil.nms(candidates, ctx.getConfThres(), ctx.getIouThres(), agnosticNms);
        }

        keptModel.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
        int maxDet = ctx.getMaxDet();
        if (maxDet > 0 && keptModel.size() > maxDet) {
            keptModel = new ArrayList<>(keptModel.subList(0, maxDet));
        }

        // 4) scale_boxes：模型坐标 -> 原图坐标
        List<OnnxInferenceResult.DetectionBox> keptOrig = new ArrayList<>(keptModel.size());
        for (OnnxInferenceResult.DetectionBox b : keptModel) {
            float x1 = (b.getX1() - ctx.getPre().getPadX()) / ctx.getPre().getGain();
            float y1 = (b.getY1() - ctx.getPre().getPadY()) / ctx.getPre().getGain();
            float x2 = (b.getX2() - ctx.getPre().getPadX()) / ctx.getPre().getGain();
            float y2 = (b.getY2() - ctx.getPre().getPadY()) / ctx.getPre().getGain();

            x1 = clamp(x1, 0, ctx.getPre().getOriginalWidth() - 1);
            y1 = clamp(y1, 0, ctx.getPre().getOriginalHeight() - 1);
            x2 = clamp(x2, 0, ctx.getPre().getOriginalWidth() - 1);
            y2 = clamp(y2, 0, ctx.getPre().getOriginalHeight() - 1);

            if (x2 <= x1 || y2 <= y1) continue;
            keptOrig.add(new OnnxInferenceResult.DetectionBox(x1, y1, x2, y2, b.getConfidence(), b.getClassId()));
        }

        // 5) mask + polygon
        // - polygons：按实例输出（每个框一个轮廓）
        // - masks：按类别输出 union mask（避免同类多实例重叠重复计数），并计算类别占比 ratio
        OnnxInferenceResult out = new OnnxInferenceResult();
        out.setImageWidth(ctx.getPre().getOriginalWidth());
        out.setImageHeight(ctx.getPre().getOriginalHeight());
        out.setBoxes(keptOrig);

        Map<Integer, byte[][]> unionByClass = new HashMap<>();

        // 以 model-space 的 keptModel 顺序生成实例 mask（与 coeffMap 对齐），再写入 polygons，并 union 到对应类别
        for (OnnxInferenceResult.DetectionBox bm : keptModel) {
            float[] coeff = coeffMap.get(bm);
            if (coeff == null) continue;

            // 生成原图分辨率的二值实例 mask
            byte[][] inst = buildInstanceMaskBinary(coeff, proto, mh, mw, ctx, bm);

            // union 到对应 classId
            byte[][] uni = unionByClass.computeIfAbsent(bm.getClassId(),
                k -> new byte[out.getImageHeight()][out.getImageWidth()]);
            orInto(uni, inst);

            // polygon：从实例 mask 提取最大外轮廓；失败则退化为 box
            OnnxInferenceResult.Polygon poly = buildPolygonFromMaskOrBox(inst,
                bm, ctx.getPre().getGain(), ctx.getPre().getPadX(), ctx.getPre().getPadY(),
                out.getImageWidth(), out.getImageHeight());
            out.getPolygons().add(poly);
        }

        // 生成按类别的 mask + ratio
        List<Integer> classIds = new ArrayList<>(unionByClass.keySet());
        Collections.sort(classIds);
        for (Integer cid : classIds) {
            byte[][] uni = unionByClass.get(cid);
            float ratio = calcRatio(uni);
            OnnxInferenceResult.Mask m = new OnnxInferenceResult.Mask(cid, ratio);
            m.setMaskData(uni);
            out.getMasks().add(m);
        }

        return out;

    }


    /**
     * end2end(seg 内置 NMS) 分支：
     * det: [N][6+nm]，每行 [x1,y1,x2,y2,conf,classId, coeff(nm)]
     * proto: [nm][mh][mw]
     */
    private OnnxInferenceResult processEnd2End(PostprocessContext ctx,
                                               float[][] det,
                                               float[][][] proto,
                                               int nm, int mh, int mw) {

        int modelW = ctx.getPre().getModelWidth();
        int modelH = ctx.getPre().getModelHeight();

        // conf 可能是 logits：若出现 <0 或 >1，则对 conf 做 sigmoid
        boolean sigmoidConf = false;
        for (int i = 0; i < Math.min(det.length, 16); i++) {
            float[] o = det[i];
            if (o == null || o.length < 6) continue;
            float v = o[4];
            if (v < 0.0f || v > 1.0f) { sigmoidConf = true; break; }
        }

        List<OnnxInferenceResult.DetectionBox> keptModel = new ArrayList<>(Math.min(det.length, 256));
        IdentityHashMap<OnnxInferenceResult.DetectionBox, float[]> coeffMap = new IdentityHashMap<>();

        for (float[] o : det) {
            if (o == null || o.length < 6 + nm) continue;

            float x1 = o[0], y1 = o[1], x2 = o[2], y2 = o[3];
            float conf = o[4];
            if (sigmoidConf) conf = sigmoid(conf);

            if (conf < ctx.getConfThres()) continue;

            int classId;
            try {
                classId = (int) Math.round(o[5]);
            } catch (Throwable t) {
                classId = 0;
            }

            // targetClasses 过滤
            if (ctx.getTargetClasses() != null && ctx.getTargetClasses().length > 0) {
                boolean hit = false;
                for (int tid : ctx.getTargetClasses()) {
                    if (tid == classId) { hit = true; break; }
                }
                if (!hit) continue;
            }

            x1 = clamp(x1, 0, modelW - 1);
            y1 = clamp(y1, 0, modelH - 1);
            x2 = clamp(x2, 0, modelW - 1);
            y2 = clamp(y2, 0, modelH - 1);
            if (x2 <= x1 || y2 <= y1) continue;

            OnnxInferenceResult.DetectionBox b = new OnnxInferenceResult.DetectionBox(x1, y1, x2, y2, conf, classId);
            keptModel.add(b);

            float[] coeff = new float[nm];
            System.arraycopy(o, 6, coeff, 0, nm);
            coeffMap.put(b, coeff);
        }

        if (keptModel.isEmpty()) return emptyResult(ctx);

        // 按置信度排序并应用 topK/maxDet（此处不做 NMS，因为模型内置）
        keptModel.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());

        int topK = ctx.getTopK();
        if (topK > 0 && keptModel.size() > topK) {
            keptModel = new ArrayList<>(keptModel.subList(0, topK));
        }
        int maxDet = ctx.getMaxDet();
        if (maxDet > 0 && keptModel.size() > maxDet) {
            keptModel = new ArrayList<>(keptModel.subList(0, maxDet));
        }

        // scale_boxes：模型坐标 -> 原图坐标
        List<OnnxInferenceResult.DetectionBox> keptOrig = new ArrayList<>(keptModel.size());
        for (OnnxInferenceResult.DetectionBox b : keptModel) {
            float ox1 = (b.getX1() - ctx.getPre().getPadX()) / ctx.getPre().getGain();
            float oy1 = (b.getY1() - ctx.getPre().getPadY()) / ctx.getPre().getGain();
            float ox2 = (b.getX2() - ctx.getPre().getPadX()) / ctx.getPre().getGain();
            float oy2 = (b.getY2() - ctx.getPre().getPadY()) / ctx.getPre().getGain();

            ox1 = clamp(ox1, 0, ctx.getPre().getOriginalWidth() - 1);
            oy1 = clamp(oy1, 0, ctx.getPre().getOriginalHeight() - 1);
            ox2 = clamp(ox2, 0, ctx.getPre().getOriginalWidth() - 1);
            oy2 = clamp(oy2, 0, ctx.getPre().getOriginalHeight() - 1);

            if (ox2 <= ox1 || oy2 <= oy1) continue;
            keptOrig.add(new OnnxInferenceResult.DetectionBox(ox1, oy1, ox2, oy2, b.getConfidence(), b.getClassId()));
        }

        // 输出：boxes(最终框)、polygons(按实例)、masks(按类别 union + ratio)
        OnnxInferenceResult out = new OnnxInferenceResult();
        out.setImageWidth(ctx.getPre().getOriginalWidth());
        out.setImageHeight(ctx.getPre().getOriginalHeight());
        out.setBoxes(keptOrig);

        Map<Integer, byte[][]> unionByClass = new HashMap<>();

        for (OnnxInferenceResult.DetectionBox bm : keptModel) {
            float[] coeff = coeffMap.get(bm);
            if (coeff == null) continue;

            byte[][] inst = buildInstanceMaskBinary(coeff, proto, mh, mw, ctx, bm);

            byte[][] uni = unionByClass.computeIfAbsent(bm.getClassId(),
                k -> new byte[out.getImageHeight()][out.getImageWidth()]);
            orInto(uni, inst);

            OnnxInferenceResult.Polygon poly = buildPolygonFromMaskOrBox(inst,
                bm, ctx.getPre().getGain(), ctx.getPre().getPadX(), ctx.getPre().getPadY(),
                out.getImageWidth(), out.getImageHeight());
            out.getPolygons().add(poly);
        }

        List<Integer> classIds = new ArrayList<>(unionByClass.keySet());
        Collections.sort(classIds);
        for (Integer cid : classIds) {
            byte[][] uni = unionByClass.get(cid);
            float ratio = calcRatio(uni);
            OnnxInferenceResult.Mask m = new OnnxInferenceResult.Mask(cid, ratio);
            m.setMaskData(uni);
            out.getMasks().add(m);
        }

        return out;
    }

    /**
     * seg 专用 det 适配：
     * - float[][][] 可能是 [1][F][N] 也可能是 [1][N][F]（end2end 内置 NMS 常见）
     * - 若提供 expectedF，则优先用 expectedF 判定布局并必要时转置
     */
    private static float[][] toDetNxFSeg(Object detObj, int expectedF) {
        if (detObj == null) return null;

        if (detObj instanceof float[][][]) {
            float[][][] a3 = (float[][][]) detObj;
            if (a3.length == 0) return null;
            float[][] m = a3[0];
            if (m == null || m.length == 0) return null;

            int A = m.length;
            int B = m[0].length;

            // 若 expectedF 命中：优先判定
            if (expectedF > 0) {
                if (B == expectedF) return m; // [N][F]
                if (A == expectedF) {         // [F][N] -> transpose
                    float[][] det = new float[B][A];
                    for (int f = 0; f < A; f++) for (int i = 0; i < B; i++) det[i][f] = m[f][i];
                    return det;
                }
            }

            // 启发式：F 一般较小（<=512），N 较大
            if (B <= 512 && A > B) return m; // [N][F]
            if (A <= 512 && B > A) {         // [F][N] -> transpose
                float[][] det = new float[B][A];
                for (int f = 0; f < A; f++) for (int i = 0; i < B; i++) det[i][f] = m[f][i];
                return det;
            }
            return m;
        }

        if (detObj instanceof float[][]) {
            float[][] m = (float[][]) detObj;
            if (m.length == 0) return null;
            int A = m.length;
            int B = m[0].length;

            if (expectedF > 0) {
                if (B == expectedF) return m;
                if (A == expectedF) {
                    float[][] det = new float[B][A];
                    for (int f = 0; f < A; f++) for (int i = 0; i < B; i++) det[i][f] = m[f][i];
                    return det;
                }
            }
            return m;
        }

        // fallback
        return OutputAdapter.toDetNxF(detObj);
    }

    /** union |= inst（inst!=0 的位置置 1） */
    private static void orInto(byte[][] union, byte[][] inst) {
        if (union == null || inst == null) return;
        int h = Math.min(union.length, inst.length);
        if (h <= 0) return;
        int w = Math.min(union[0].length, inst[0].length);
        for (int y = 0; y < h; y++) {
            byte[] ur = union[y];
            byte[] ir = inst[y];
            for (int x = 0; x < w; x++) {
                if (ir[x] != 0) ur[x] = 1;
            }
        }
    }
    private static OnnxInferenceResult emptyResult(PostprocessContext ctx) {
        OnnxInferenceResult out = new OnnxInferenceResult();
        if (ctx != null && ctx.getPre() != null) {
            out.setImageWidth(ctx.getPre().getOriginalWidth());
            out.setImageHeight(ctx.getPre().getOriginalHeight());
        }
        out.setBoxes(new ArrayList<>());
        out.setPolygons(new ArrayList<>());
        out.setMasks(new ArrayList<>());
        return out;
    }

    private static byte[][] buildInstanceMaskBinary(float[] coeff,
                                                    float[][][] proto,
                                                    int mh, int mw,
                                                    PostprocessContext ctx,
                                                    OnnxInferenceResult.DetectionBox boxModel) {

        int modelW = ctx.getPre().getModelWidth();
        int modelH = ctx.getPre().getModelHeight();
        int origW = ctx.getPre().getOriginalWidth();
        int origH = ctx.getPre().getOriginalHeight();

        // 1) 在 proto 分辨率上生成 mask 概率图（mh x mw）
        Mat mProto = new Mat(mh, mw, opencv_core.CV_32F);
        FloatIndexer fi = mProto.createIndexer();
        try {
            int nm = coeff.length;
            for (int y = 0; y < mh; y++) {
                for (int x = 0; x < mw; x++) {
                    float v = 0.0f;
                    for (int k = 0; k < nm; k++) {
                        v += coeff[k] * proto[k][y][x];
                    }
                    v = sigmoid(v); // instance mask sigmoid
                    fi.put(y, x, v);
                }
            }
        } finally {
            fi.release();
        }

        // 2) resize 到 model 输入分辨率（1280x1280）
        Mat mModel = new Mat();
        opencv_imgproc.resize(mProto, mModel, new Size(modelW, modelH), 0, 0, opencv_imgproc.INTER_LINEAR);

        // 3) crop 到 box（仍在 model 坐标系）
        FloatIndexer mi = mModel.createIndexer();
        try {
            int x1 = (int) Math.floor(boxModel.getX1());
            int y1 = (int) Math.floor(boxModel.getY1());
            int x2 = (int) Math.ceil(boxModel.getX2());
            int y2 = (int) Math.ceil(boxModel.getY2());
            x1 = clampInt(x1, 0, modelW - 1);
            y1 = clampInt(y1, 0, modelH - 1);
            x2 = clampInt(x2, 0, modelW - 1);
            y2 = clampInt(y2, 0, modelH - 1);

            for (int y = 0; y < modelH; y++) {
                for (int x = 0; x < modelW; x++) {
                    if (x < x1 || x > x2 || y < y1 || y > y2) {
                        mi.put(y, x, 0.0f);
                    }
                }
            }
        } finally {
            mi.release();
        }

        // 4) unletterbox：裁剪掉 pad 并 resize 回原图分辨率
        int padX = Math.round(ctx.getPre().getPadX());
        int padY = Math.round(ctx.getPre().getPadY());
        int unpadW = Math.round(ctx.getPre().getGain() * origW);
        int unpadH = Math.round(ctx.getPre().getGain() * origH);

        padX = clampInt(padX, 0, modelW - 1);
        padY = clampInt(padY, 0, modelH - 1);
        unpadW = clampInt(unpadW, 1, modelW - padX);
        unpadH = clampInt(unpadH, 1, modelH - padY);

        Rect roi = new Rect(padX, padY, unpadW, unpadH);
        Mat cropped = new Mat(mModel, roi);

        Mat mOrig = new Mat();
        opencv_imgproc.resize(cropped, mOrig, new Size(origW, origH), 0, 0, opencv_imgproc.INTER_LINEAR);

        // 5) threshold -> byte[][]
        byte[][] mask = new byte[origH][origW];
        FloatIndexer oi = mOrig.createIndexer();
        try {
            for (int y = 0; y < origH; y++) {
                for (int x = 0; x < origW; x++) {
                    float v = oi.get(y, x);
                    mask[y][x] = (byte) (v > 0.5f ? 1 : 0);
                }
            }
        } finally {
            oi.release();
        }
        return mask;
    }

    private static float calcRatio(byte[][] mask) {
        if (mask == null || mask.length == 0) return 0f;
        long h = mask.length;
        long w = mask[0].length;
        long total = h * w;
        long cnt = 0;
        for (byte[] row : mask) {
            for (byte v : row) {
                if (v != 0) cnt++;
            }
        }
        return total <= 0 ? 0f : (float) cnt / (float) total;
    }

    private static OnnxInferenceResult.Polygon buildPolygonFromMaskOrBox(byte[][] maskData,
                                                                         OnnxInferenceResult.DetectionBox boxModel,
                                                                         float gain, float padX, float padY,
                                                                         int origW, int origH) {
        // 先尝试 contour
        try {
            Mat bin = maskToMat(maskData);
            MatVector contours = new MatVector();
            Mat hierarchy = new Mat();
            opencv_imgproc.findContours(bin, contours, hierarchy,
                opencv_imgproc.RETR_EXTERNAL, opencv_imgproc.CHAIN_APPROX_SIMPLE);

            long n = contours.size();
            if (n > 0) {
                // 选最大面积轮廓
                double bestArea = -1;
                Mat best = null;
                for (long i = 0; i < n; i++) {
                    Mat c = contours.get(i);
                    double area = opencv_imgproc.contourArea(c);
                    if (area > bestArea) {
                        bestArea = area;
                        best = c;
                    }
                }

                if (best != null && bestArea > 1.0) {
                    // 近似多边形，减少点数
                    Mat approx = new Mat();
                    double eps = 2.0; // 像素级简化，可按需调整
                    opencv_imgproc.approxPolyDP(best, approx, eps, true);

                    List<OnnxInferenceResult.Point> pts = extractPointsFromContourMat(approx);
                    if (pts != null && !pts.isEmpty()) {
                        return new OnnxInferenceResult.Polygon(pts, boxModel.getConfidence(), boxModel.getClassId());
                    }
                }
            }
        } catch (Throwable t) {
            // ignore -> fallback to box polygon
        }

        // fallback：用 box 四角（注意：boxModel 仍是 model 坐标，需要先 scale 到原图）
        float x1 = (boxModel.getX1() - padX) / gain;
        float y1 = (boxModel.getY1() - padY) / gain;
        float x2 = (boxModel.getX2() - padX) / gain;
        float y2 = (boxModel.getY2() - padY) / gain;

        x1 = clamp(x1, 0, origW - 1);
        y1 = clamp(y1, 0, origH - 1);
        x2 = clamp(x2, 0, origW - 1);
        y2 = clamp(y2, 0, origH - 1);

        List<OnnxInferenceResult.Point> pts = new ArrayList<>(4);
        pts.add(new OnnxInferenceResult.Point(x1, y1));
        pts.add(new OnnxInferenceResult.Point(x2, y1));
        pts.add(new OnnxInferenceResult.Point(x2, y2));
        pts.add(new OnnxInferenceResult.Point(x1, y2));

        return new OnnxInferenceResult.Polygon(pts, boxModel.getConfidence(), boxModel.getClassId());
    }

    private static Mat maskToMat(byte[][] mask) {
        int h = mask.length;
        int w = mask[0].length;
        Mat m = new Mat(h, w, opencv_core.CV_8UC1);
        UByteIndexer ui = m.createIndexer();
        try {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    ui.put(y, x, mask[y][x] != 0 ? 255 : 0);
                }
            }
        } finally {
            ui.release();
        }
        return m;
    }

    private static List<OnnxInferenceResult.Point> extractPointsFromContourMat(Mat contour) {
        if (contour == null || contour.empty()) return Collections.emptyList();

        int rows = contour.rows();
        int cols = contour.cols();
        int ch = contour.channels();

        List<OnnxInferenceResult.Point> pts = new ArrayList<>(rows);

        IntIndexer idx = contour.createIndexer();
        try {
            for (int i = 0; i < rows; i++) {
                int x, y;

                // 尝试几种常见布局（OpenCV contour Mat 的维度在不同版本/封装下可能不完全一致）
                try {
                    // [rows, 1, 2]
                    x = idx.get(i, 0, 0);
                    y = idx.get(i, 0, 1);
                } catch (Throwable ignore1) {
                    try {
                        // [rows, 2]
                        x = idx.get(i, 0);
                        y = idx.get(i, 1);
                    } catch (Throwable ignore2) {
                        // 最后兜底：按通道取
                        if (cols >= 1 && ch >= 2) {
                            x = idx.get(i, 0);
                            y = idx.get(i, 0 + 1);
                        } else {
                            continue;
                        }
                    }
                }

                pts.add(new OnnxInferenceResult.Point(x, y));
            }
        } finally {
            idx.release();
        }
        return pts;
    }

    private static boolean hasLogits(float[][] det, int start, int endExclusive) {
        int n = Math.min(det.length, 64);
        if (n <= 0) return false;
        int stepRow = Math.max(1, n / 16);
        int stepCol = Math.max(1, (endExclusive - start) / 8);

        for (int i = 0; i < n; i += stepRow) {
            float[] o = det[i];
            if (o == null) continue;
            for (int c = start; c < endExclusive; c += stepCol) {
                float v = o[c];
                if (v < 0.0f || v > 1.0f) return true;
            }
        }
        return false;
    }

    private static float clamp(float v, float lo, float hi) {
        if (v < lo) return lo;
        if (v > hi) return hi;
        return v;
    }

    private static int clampInt(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float sigmoid(float x) {
        if (x >= 16f) return 1.0f;
        if (x <= -16f) return 0.0f;
        return (float) (1.0 / (1.0 + Math.exp(-x)));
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
            try {
                return Boolean.parseBoolean(s);
            } catch (Throwable ignore) {
            }
        }
        return false;
    }

    private static int parseIntMeta(PostprocessContext ctx, String key1, String key2, int defVal) {
        if (ctx == null || ctx.getMeta() == null) return defVal;
        Object v = ctx.getMeta().get(key1);
        if (v == null) v = ctx.getMeta().get(key2);
        if (v == null) return defVal;
        try {
            return Integer.parseInt(String.valueOf(v));
        } catch (Throwable ignore) {
            return defVal;
        }
    }
}
