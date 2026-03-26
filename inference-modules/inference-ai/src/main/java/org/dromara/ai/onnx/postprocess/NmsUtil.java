package org.dromara.ai.onnx.postprocess;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacpp.FloatPointer;
import org.bytedeco.javacpp.IntPointer;
import org.bytedeco.javacpp.Loader;
import org.bytedeco.javacpp.indexer.FloatIndexer;
import org.bytedeco.javacpp.indexer.IntIndexer;
import org.bytedeco.opencv.global.opencv_dnn;
import org.bytedeco.opencv.global.opencv_core;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Rect;
import org.bytedeco.opencv.opencv_core.Rect2d;
import org.bytedeco.opencv.opencv_core.Rect2dVector;
import org.bytedeco.opencv.opencv_core.RectVector;
import org.dromara.ai.onnx.OnnxInferenceResult;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * NMS 工具：
 * - 优先使用 OpenCV dnn.NMSBoxes 的 Rect2dVector（浮点 bbox），避免 int Rect 量化误差
 * - 若 OpenCV 签名不匹配或不可用，抛出异常提示修复绑定
 * <p>
 * 注意：
 * - class-aware：按 classId 分组分别 NMS，与 Ultralytics 默认行为一致。
 */
@Slf4j
public final class NmsUtil {

    private NmsUtil() {
    }

    /**
     * NMS 入口：
     *
     * @param agnostic true=class-agnostic（所有类别一起做 NMS）；false=class-aware（按 classId 分组做 NMS，Ultralytics 默认）
     */
    public static List<OnnxInferenceResult.DetectionBox> nms(
        List<OnnxInferenceResult.DetectionBox> boxes,
        float scoreThreshold,
        float iouThreshold,
        boolean agnostic) {

        if (agnostic) {
            if (boxes == null || boxes.isEmpty()) return boxes;
            try {
                return nmsOpenCvRect2dAgnostic(boxes, scoreThreshold, iouThreshold);
            } catch (Throwable t) {
                try {
                    return nmsOpenCvRectAgnostic(boxes, scoreThreshold, iouThreshold);
                } catch (Throwable fallback) {
                    logAvailableNmsBoxesSignaturesOnce();
                    throw new IllegalStateException("OpenCV NMSBoxes 不可用，请检查 OpenCV 绑定版本与签名", fallback);
                }
            }
        }
        return nmsClassAware(boxes, scoreThreshold, iouThreshold);
    }

    public static List<OnnxInferenceResult.DetectionBox> nmsClassAware(
        List<OnnxInferenceResult.DetectionBox> boxes,
        float scoreThreshold,
        float iouThreshold) {

        if (boxes == null || boxes.isEmpty()) return boxes;

        try {
            return nmsOpenCvRect2dClassAware(boxes, scoreThreshold, iouThreshold);
        } catch (Throwable t) {
            try {
                return nmsOpenCvRectClassAware(boxes, scoreThreshold, iouThreshold);
            } catch (Throwable fallback) {
                logAvailableNmsBoxesSignaturesOnce();
                throw new IllegalStateException("OpenCV NMSBoxes 不可用，请检查 OpenCV 绑定版本与签名", fallback);
            }
        }
    }

    private static List<OnnxInferenceResult.DetectionBox> nmsOpenCvRect2dClassAware(
        List<OnnxInferenceResult.DetectionBox> boxes,
        float scoreThreshold,
        float iouThreshold) throws Exception {

        Map<Integer, List<OnnxInferenceResult.DetectionBox>> byCls = new HashMap<>();
        for (OnnxInferenceResult.DetectionBox b : boxes) {
            byCls.computeIfAbsent(b.getClassId(), k -> new ArrayList<>()).add(b);
        }

        List<OnnxInferenceResult.DetectionBox> kept = new ArrayList<>();

        for (List<OnnxInferenceResult.DetectionBox> clsBoxes : byCls.values()) {
            if (clsBoxes == null || clsBoxes.isEmpty()) continue;

            clsBoxes.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
            int n = clsBoxes.size();

            Rect2dVector rects = new Rect2dVector(n);
            ScoreInputs scores = buildScoreInputs(n);

            for (int i = 0; i < n; i++) {
                OnnxInferenceResult.DetectionBox b = clsBoxes.get(i);
                rects.put(i, new Rect2d(
                    b.getX1(),
                    b.getY1(),
                    Math.max(0.0, b.getX2() - b.getX1()),
                    Math.max(0.0, b.getY2() - b.getY1())
                ));
                float s = b.getConfidence();
                scores.scoresPtr.put(i, s);
            }

            List<Object> indicesCandidates = createIndicesCandidates();
            scores.populateMat();
            scores.populateFloatVector();
            Object usedIndices = invokeNMSBoxes(rects, scores.scoreCandidates, scoreThreshold, iouThreshold, indicesCandidates);
            appendIndices(kept, clsBoxes, n, usedIndices);
        }

        kept.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
        return kept;
    }

    /**
     * OpenCV NMS：class-agnostic（所有框一起做 NMS）
     */
    private static List<OnnxInferenceResult.DetectionBox> nmsOpenCvRect2dAgnostic(
        List<OnnxInferenceResult.DetectionBox> boxes,
        float scoreThreshold,
        float iouThreshold) throws Exception {

        boxes.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
        int n = boxes.size();

        Rect2dVector rects = new Rect2dVector(n);
        ScoreInputs scores = buildScoreInputs(n);

        for (int i = 0; i < n; i++) {
            OnnxInferenceResult.DetectionBox b = boxes.get(i);
            rects.put(i, new Rect2d(b.getX1(), b.getY1(),
                Math.max(0.0, b.getX2() - b.getX1()),
                Math.max(0.0, b.getY2() - b.getY1())));
            float s = b.getConfidence();
            scores.scoresPtr.put(i, s);
        }

        List<Object> indicesCandidates = createIndicesCandidates();
        scores.populateMat();
        scores.populateFloatVector();
        Object usedIndices = invokeNMSBoxes(rects, scores.scoreCandidates, scoreThreshold, iouThreshold, indicesCandidates);

        List<OnnxInferenceResult.DetectionBox> kept = new ArrayList<>();
        appendIndices(kept, boxes, n, usedIndices);

        kept.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
        return kept;
    }

    private static List<OnnxInferenceResult.DetectionBox> nmsOpenCvRectClassAware(
        List<OnnxInferenceResult.DetectionBox> boxes,
        float scoreThreshold,
        float iouThreshold) throws Exception {

        Map<Integer, List<OnnxInferenceResult.DetectionBox>> byCls = new HashMap<>();
        for (OnnxInferenceResult.DetectionBox b : boxes) {
            byCls.computeIfAbsent(b.getClassId(), k -> new ArrayList<>()).add(b);
        }

        List<OnnxInferenceResult.DetectionBox> kept = new ArrayList<>();

        for (List<OnnxInferenceResult.DetectionBox> clsBoxes : byCls.values()) {
            if (clsBoxes == null || clsBoxes.isEmpty()) continue;

            clsBoxes.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
            int n = clsBoxes.size();

            RectVector rects = new RectVector(n);
            ScoreInputs scores = buildScoreInputs(n);

            for (int i = 0; i < n; i++) {
                OnnxInferenceResult.DetectionBox b = clsBoxes.get(i);
                rects.put(i, new Rect(
                    (int) Math.round(b.getX1()),
                    (int) Math.round(b.getY1()),
                    Math.max(0, (int) Math.round(b.getX2() - b.getX1())),
                    Math.max(0, (int) Math.round(b.getY2() - b.getY1()))
                ));
                float s = b.getConfidence();
                scores.scoresPtr.put(i, s);
            }

            List<Object> indicesCandidates = createIndicesCandidates();
            scores.populateMat();
            scores.populateFloatVector();
            Object usedIndices = invokeNMSBoxes(rects, scores.scoreCandidates, scoreThreshold, iouThreshold, indicesCandidates);
            appendIndices(kept, clsBoxes, n, usedIndices);
        }

        kept.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
        return kept;
    }

    private static List<OnnxInferenceResult.DetectionBox> nmsOpenCvRectAgnostic(
        List<OnnxInferenceResult.DetectionBox> boxes,
        float scoreThreshold,
        float iouThreshold) throws Exception {

        boxes.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
        int n = boxes.size();

        RectVector rects = new RectVector(n);
        ScoreInputs scores = buildScoreInputs(n);

        for (int i = 0; i < n; i++) {
            OnnxInferenceResult.DetectionBox b = boxes.get(i);
            rects.put(i, new Rect(
                (int) Math.round(b.getX1()),
                (int) Math.round(b.getY1()),
                Math.max(0, (int) Math.round(b.getX2() - b.getX1())),
                Math.max(0, (int) Math.round(b.getY2() - b.getY1()))
            ));
            float s = b.getConfidence();
            scores.scoresPtr.put(i, s);
        }

        List<Object> indicesCandidates = createIndicesCandidates();
        scores.populateMat();
        scores.populateFloatVector();
        Object usedIndices = invokeNMSBoxes(rects, scores.scoreCandidates, scoreThreshold, iouThreshold, indicesCandidates);

        List<OnnxInferenceResult.DetectionBox> kept = new ArrayList<>();
        appendIndices(kept, boxes, n, usedIndices);

        kept.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
        return kept;
    }

    // -------- OpenCV NMSBoxes via reflection --------

    private static Object invokeNMSBoxes(Object rects,
                                         List<Object> scoreCandidates,
                                         float scoreThreshold,
                                         float iouThreshold,
                                         List<Object> indicesCandidates) throws Exception {

        Method[] methods = opencv_dnn.class.getMethods();
        List<Method> candidates = new ArrayList<>();
        for (Method m : methods) {
            if ("NMSBoxes".equals(m.getName())) candidates.add(m);
        }

        for (int pass = 0; pass < 2; pass++) {
            int wantLen = (pass == 0) ? 5 : 7;
            for (Object scores : scoreCandidates) {
                for (Object indices : indicesCandidates) {
                    Method mm = findNmsMethod(candidates, wantLen, rects, scores, indices);
                    if (mm == null) continue;

                    if (wantLen == 5) {
                        mm.invoke(null, rects, scores, scoreThreshold, iouThreshold, indices);
                    } else {
                        // eta=1.0, top_k=0
                        mm.invoke(null, rects, scores, scoreThreshold, iouThreshold, indices, 1.0f, 0);
                    }
                    return indices;
                }
            }
        }

        throw new NoSuchMethodException(
            "No matching opencv_dnn.NMSBoxes(Rect/Rect2dVector, scores, float, float, indices [, float, int])");
    }

    private static Method findNmsMethod(List<Method> methods,
                                        int paramLen,
                                        Object rects,
                                        Object scores,
                                        Object indices) {
        for (Method m : methods) {
            Class<?>[] p = m.getParameterTypes();
            if (p.length != paramLen) continue;

            if (!p[0].isAssignableFrom(rects.getClass())) continue;
            if (!p[1].isAssignableFrom(scores.getClass())) continue;
            if (!p[2].equals(float.class) || !p[3].equals(float.class)) continue;
            if (!p[4].isAssignableFrom(indices.getClass())) continue;

            if (paramLen == 7) {
                if (!p[5].equals(float.class) || !p[6].equals(int.class)) continue;
            }
            return m;
        }
        return null;
    }

    private static List<Object> createIndicesCandidates() throws Exception {
        List<Object> candidates = new ArrayList<>();
        List<String> classCandidates = Arrays.asList(
            "org.bytedeco.opencv.opencv_core.IntVector",
            "org.bytedeco.opencv.opencv_text.IntVector"
        );
        for (String name : classCandidates) {
            try {
                Class<?> clazz = Class.forName(name);
                Constructor<?> ctor = clazz.getDeclaredConstructor();
                ctor.setAccessible(true);
                candidates.add(ctor.newInstance());
            } catch (ClassNotFoundException ignore) {
                // try next
            }
        }
        candidates.add(new Mat(1, 0, opencv_core.CV_32S));
        candidates.add(new IntPointer());
        return candidates;
    }

    private static ScoreInputs buildScoreInputs(int size) throws Exception {
        return new ScoreInputs(size);
    }

    private static final class ScoreInputs {
        private final FloatPointer scoresPtr;
        private final Mat scoresMat;
        private final List<Object> scoreCandidates = new ArrayList<>();
        private Object floatVector;

        private ScoreInputs(int size) {
            this.scoresPtr = new FloatPointer(size);
            this.scoresMat = new Mat(1, size, opencv_core.CV_32F);
            this.scoreCandidates.add(this.scoresPtr);
            this.scoreCandidates.add(this.scoresMat);
        }

        private void populateMat() {
            try (FloatIndexer scoreIndexer = scoresMat.createIndexer()) {
                int cols = (int) scoresMat.cols();
                for (int i = 0; i < cols; i++) {
                    scoreIndexer.put(0, i, scoresPtr.get(i));
                }
            }
        }

        private void populateFloatVector() {
            if (floatVector != null) {
                scoreCandidates.add(floatVector);
                return;
            }

            // 安全地尝试构建 FloatVector，避免InvocationTargetException
            List<String> candidates = Arrays.asList(
                "org.bytedeco.opencv.opencv_core.FloatVector",
                "org.bytedeco.opencv.opencv_text.FloatVector"
            );

            for (String name : candidates) {
                try {
                    Class<?> clazz = Class.forName(name);
                    Constructor<?> ctor = clazz.getDeclaredConstructor(int.class); // 尝试带参数构造函数

                    // 创建空的vector，然后逐个添加元素
                    Object vector = ctor.newInstance(0);

                    // 获取add或put方法
                    Method addMethod = null;
                    try {
                        addMethod = clazz.getMethod("add", float.class);
                    } catch (NoSuchMethodException e) {
                        try {
                            addMethod = clazz.getMethod("push_back", float.class);
                        } catch (NoSuchMethodException e2) {
                            // 尝试其他可能的方法
                            try {
                                addMethod = clazz.getMethod("put", long.class, float.class);
                            } catch (NoSuchMethodException e3) {
                                addMethod = clazz.getMethod("put", int.class, float.class);
                            }
                        }
                    }

                    int cols = (int) scoresMat.cols();
                    for (int i = 0; i < cols; i++) {
                        float v = scoresPtr.get(i);
                        if ("put".equals(addMethod.getName())) {
                            // 对于put方法，使用索引
                            addMethod.invoke(vector, (long) i, v);
                        } else {
                            // 对于add/push_back方法，直接添加
                            addMethod.invoke(vector, v);
                        }
                    }

                    floatVector = vector;
                    scoreCandidates.add(vector);
                    return;
                } catch (ClassNotFoundException e) {
                    // 类不存在，尝试下一个
                    continue;
                } catch (Exception e) {
                    // 构造函数或方法调用失败，记录但继续尝试
                    log.debug("构建 FloatVector 失败 ({})，将继续尝试其他选项: {}", name, e.toString());
                    continue;
                }
            }

            // 如果所有FloatVector构建都失败，仍然使用现有的Mat和FloatPointer
            log.debug("所有 FloatVector 构建选项均失败，将仅使用 Mat/FloatPointer");
        }
    }

    private static void appendIndices(List<OnnxInferenceResult.DetectionBox> kept,
                                      List<OnnxInferenceResult.DetectionBox> boxes,
                                      int boxCount,
                                      Object indices) throws Exception {
        if (indices instanceof Mat) {
            Mat mat = (Mat) indices;
            if (mat.empty()) {
                return;
            }
            int total = (int) mat.total();
            try (IntIndexer indexer = mat.createIndexer()) {
                for (int i = 0; i < total; i++) {
                    int idx = indexer.get(i);
                    if (idx >= 0 && idx < boxCount) {
                        kept.add(boxes.get(idx));
                    }
                }
            }
            return;
        }
        if (indices instanceof IntPointer) {
            IntPointer pointer = (IntPointer) indices;
            long total = pointer.limit();
            if (total <= 0) {
                total = pointer.capacity();
            }
            for (long i = 0; i < total; i++) {
                int idx = pointer.get(i);
                if (idx >= 0 && idx < boxCount) {
                    kept.add(boxes.get(idx));
                }
            }
            return;
        }

        Method sizeMethod = indices.getClass().getMethod("size");
        Method getMethod = indices.getClass().getMethod("get", long.class);
        long size = (long) sizeMethod.invoke(indices);
        for (long i = 0; i < size; i++) {
            int idx = ((Number) getMethod.invoke(indices, i)).intValue();
            if (idx >= 0 && idx < boxCount) {
                kept.add(boxes.get(idx));
            }
        }
    }

    // -------- signature logging --------
    private static volatile boolean printedNmsSig = false;

    private static void logAvailableNmsBoxesSignaturesOnce() {
        if (printedNmsSig) return;
        printedNmsSig = true;
        logNativeDiagnosticsOnce();
        try {
            for (Method m : opencv_dnn.class.getMethods()) {
                if (!"NMSBoxes".equals(m.getName())) continue;
                log.debug("可用 OpenCV NMSBoxes 签名: {}", m.toGenericString());
            }
        } catch (Throwable ignore) {
        }
    }

    private static void logNativeDiagnosticsOnce() {
        try {
            log.info("OpenCV native diagnostics: opencv_version={}, java.library.path={}",
                opencv_core.CV_VERSION, System.getProperty("java.library.path"));
        } catch (Throwable ignore) {
        }
        try {
            Loader.load(opencv_dnn.class);
            log.info("JavaCPP loaded libraries: {}", Loader.getLoadedLibraries());
        } catch (Throwable t) {
            log.warn("JavaCPP native load diagnostics failed: {}", t.toString());
        }
    }
}
