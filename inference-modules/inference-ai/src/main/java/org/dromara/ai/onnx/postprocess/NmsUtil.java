package org.dromara.ai.onnx.postprocess;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacpp.FloatPointer;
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
import java.util.*;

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
                    // 回退到Java实现的NMS
                    log.warn("OpenCV NMSBoxes 失败，使用Java NMS实现: {}", fallback.getMessage());
                    return nmsJavaImplementation(boxes, scoreThreshold, iouThreshold, agnostic);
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
                // 回退到Java实现的NMS
                log.warn("OpenCV NMSBoxes 失败，使用Java NMS实现: {}", fallback.getMessage());
                return nmsJavaImplementation(boxes, scoreThreshold, iouThreshold, false);
            }
        }
    }

    private static List<OnnxInferenceResult.DetectionBox> nmsJavaImplementation(
            List<OnnxInferenceResult.DetectionBox> boxes,
            float scoreThreshold,
            float iouThreshold,
            boolean agnostic) {

        if (boxes == null || boxes.isEmpty()) return boxes;

        // 首先过滤低置信度的框
        List<OnnxInferenceResult.DetectionBox> filteredBoxes = new ArrayList<>();
        for (OnnxInferenceResult.DetectionBox box : boxes) {
            if (box.getConfidence() >= scoreThreshold) {
                filteredBoxes.add(box);
            }
        }

        if (filteredBoxes.isEmpty()) return new ArrayList<>();

        List<OnnxInferenceResult.DetectionBox> result = new ArrayList<>();

        if (agnostic) {
            // class-agnostic NMS: 所有类别一起处理
            result.addAll(performNms(filteredBoxes, iouThreshold));
        } else {
            // class-aware NMS: 按类别分组处理
            Map<Integer, List<OnnxInferenceResult.DetectionBox>> boxesByClass = new HashMap<>();
            for (OnnxInferenceResult.DetectionBox box : filteredBoxes) {
                boxesByClass.computeIfAbsent(box.getClassId(), k -> new ArrayList<>()).add(box);
            }

            for (List<OnnxInferenceResult.DetectionBox> classBoxes : boxesByClass.values()) {
                result.addAll(performNms(classBoxes, iouThreshold));
            }
        }

        // 按置信度排序
        result.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
        return result;
    }

    private static List<OnnxInferenceResult.DetectionBox> performNms(
            List<OnnxInferenceResult.DetectionBox> boxes,
            float iouThreshold) {

        if (boxes.size() <= 1) {
            return new ArrayList<>(boxes);
        }

        // 按置信度降序排序
        boxes.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());

        List<OnnxInferenceResult.DetectionBox> selected = new ArrayList<>();
        boolean[] suppressed = new boolean[boxes.size()];

        for (int i = 0; i < boxes.size(); i++) {
            if (suppressed[i]) continue;

            OnnxInferenceResult.DetectionBox boxI = boxes.get(i);
            selected.add(boxI);

            // 计算当前框与其他框的IoU，对高IoU的框进行抑制
            for (int j = i + 1; j < boxes.size(); j++) {
                if (suppressed[j]) continue;

                OnnxInferenceResult.DetectionBox boxJ = boxes.get(j);

                // 快速IoU计算优化：先检查边界框是否可能相交
                if (boxI.getX2() < boxJ.getX1() || boxJ.getX2() < boxI.getX1() ||
                        boxI.getY2() < boxJ.getY1() || boxJ.getY2() < boxI.getY1()) {
                    continue; // 不可能相交，跳过
                }

                float iou = calculateIoU(boxI, boxJ);

                if (iou > iouThreshold) {
                    suppressed[j] = true;
                }
            }
        }

        return selected;
    }

    private static float calculateIoU(OnnxInferenceResult.DetectionBox box1, OnnxInferenceResult.DetectionBox box2) {
        // 计算交集区域
        float x1 = Math.max(box1.getX1(), box2.getX1());
        float y1 = Math.max(box1.getY1(), box2.getY1());
        float x2 = Math.min(box1.getX2(), box2.getX2());
        float y2 = Math.min(box1.getY2(), box2.getY2());

        if (x2 <= x1 || y2 <= y1) {
            return 0.0f; // 无交集
        }

        float intersectionArea = (x2 - x1) * (y2 - y1);

        // 计算两个框的面积
        float area1 = (box1.getX2() - box1.getX1()) * (box1.getY2() - box1.getY1());
        float area2 = (box2.getX2() - box2.getX1()) * (box2.getY2() - box2.getY1());

        // 计算IoU
        float unionArea = area1 + area2 - intersectionArea;
        return unionArea > 0 ? intersectionArea / unionArea : 0.0f;
    }

    private static List<OnnxInferenceResult.DetectionBox> nmsOpenCvRect2dClassAware(
            List<OnnxInferenceResult.DetectionBox> boxes,
            float scoreThreshold,
            float iouThreshold) throws Exception {

        Map<Integer, List<OnnxInferenceResult.DetectionBox>> byCls = new HashMap<>();
        for (OnnxInferenceResult.DetectionBox b : boxes) {
            if (b.getConfidence() >= scoreThreshold) {
                byCls.computeIfAbsent(b.getClassId(), k -> new ArrayList<>()).add(b);
            }
        }

        List<OnnxInferenceResult.DetectionBox> kept = new ArrayList<>();

        for (List<OnnxInferenceResult.DetectionBox> clsBoxes : byCls.values()) {
            if (clsBoxes == null || clsBoxes.isEmpty()) continue;

            clsBoxes.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
            int n = clsBoxes.size();

            // 如果框数量过多，考虑提高阈值或使用Java实现
            if (n > 500) {
                log.warn("单类别框数量过多({}), 可能影响NMS性能，建议提高置信度阈值", n);
            }

            Rect2dVector rects = new Rect2dVector(n);
            FloatPointer scoresPtr = new FloatPointer(n);
            Mat scoresMat = new Mat(n, 1, opencv_core.CV_32F);

            for (int i = 0; i < n; i++) {
                OnnxInferenceResult.DetectionBox b = clsBoxes.get(i);
                rects.put(i, new Rect2d(
                        b.getX1(),
                        b.getY1(),
                        Math.max(0.0, b.getX2() - b.getX1()),
                        Math.max(0.0, b.getY2() - b.getY1())
                ));
                float s = b.getConfidence();
                scoresPtr.put(i, s);
            }

            Object indices = createIndicesContainer();
            try (FloatIndexer scoreIndexer = scoresMat.createIndexer()) {
                for (int i = 0; i < n; i++) {
                    scoreIndexer.put(i, scoresPtr.get(i));
                }
            }
            invokeNMSBoxes(rects, scoresPtr, scoresMat, scoreThreshold, iouThreshold, indices);
            appendIndices(kept, clsBoxes, n, indices);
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

        // 预先过滤低置信度框
        List<OnnxInferenceResult.DetectionBox> filteredBoxes = new ArrayList<>();
        for (OnnxInferenceResult.DetectionBox b : boxes) {
            if (b.getConfidence() >= scoreThreshold) {
                filteredBoxes.add(b);
            }
        }

        if (filteredBoxes.isEmpty()) return new ArrayList<>();

        filteredBoxes.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
        int n = filteredBoxes.size();

        // 如果框数量过多，记录警告
        if (n > 500) {
            log.warn("总框数量过多({}), 可能影响NMS性能，建议提高置信度阈值", n);
        }

        Rect2dVector rects = new Rect2dVector(n);
        FloatPointer scoresPtr = new FloatPointer(n);
        Mat scoresMat = new Mat(n, 1, opencv_core.CV_32F);

        for (int i = 0; i < n; i++) {
            OnnxInferenceResult.DetectionBox b = filteredBoxes.get(i);
            rects.put(i, new Rect2d(b.getX1(), b.getY1(),
                    Math.max(0.0, b.getX2() - b.getX1()),
                    Math.max(0.0, b.getY2() - b.getY1())));
            float s = b.getConfidence();
            scoresPtr.put(i, s);
        }

        Object indices = createIndicesContainer();
        try (FloatIndexer scoreIndexer = scoresMat.createIndexer()) {
            for (int i = 0; i < n; i++) {
                scoreIndexer.put(i, scoresPtr.get(i));
            }
        }
        invokeNMSBoxes(rects, scoresPtr, scoresMat, scoreThreshold, iouThreshold, indices);

        List<OnnxInferenceResult.DetectionBox> kept = new ArrayList<>();
        appendIndices(kept, filteredBoxes, n, indices);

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
            FloatPointer scoresPtr = new FloatPointer(n);
            Mat scoresMat = new Mat(n, 1, opencv_core.CV_32F);

            for (int i = 0; i < n; i++) {
                OnnxInferenceResult.DetectionBox b = clsBoxes.get(i);
                rects.put(i, new Rect(
                        (int) Math.round(b.getX1()),
                        (int) Math.round(b.getY1()),
                        Math.max(0, (int) Math.round(b.getX2() - b.getX1())),
                        Math.max(0, (int) Math.round(b.getY2() - b.getY1()))
                ));
                float s = b.getConfidence();
                scoresPtr.put(i, s);
            }

            Object indices = createIndicesContainer();
            try (FloatIndexer scoreIndexer = scoresMat.createIndexer()) {
                for (int i = 0; i < n; i++) {
                    scoreIndexer.put(i, scoresPtr.get(i));
                }
            }
            invokeNMSBoxes(rects, scoresPtr, scoresMat, scoreThreshold, iouThreshold, indices);
            appendIndices(kept, clsBoxes, n, indices);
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
        FloatPointer scoresPtr = new FloatPointer(n);
        Mat scoresMat = new Mat(n, 1, opencv_core.CV_32F);

        for (int i = 0; i < n; i++) {
            OnnxInferenceResult.DetectionBox b = boxes.get(i);
            rects.put(i, new Rect(
                    (int) Math.round(b.getX1()),
                    (int) Math.round(b.getY1()),
                    Math.max(0, (int) Math.round(b.getX2() - b.getX1())),
                    Math.max(0, (int) Math.round(b.getY2() - b.getY1()))
            ));
            float s = b.getConfidence();
            scoresPtr.put(i, s);
        }

        Object indices = createIndicesContainer();
        try (FloatIndexer scoreIndexer = scoresMat.createIndexer()) {
            for (int i = 0; i < n; i++) {
                scoreIndexer.put(i, scoresPtr.get(i));
            }
        }
        invokeNMSBoxes(rects, scoresPtr, scoresMat, scoreThreshold, iouThreshold, indices);

        List<OnnxInferenceResult.DetectionBox> kept = new ArrayList<>();
        appendIndices(kept, boxes, n, indices);

        kept.sort(Comparator.comparing(OnnxInferenceResult.DetectionBox::getConfidence).reversed());
        return kept;
    }

    // -------- OpenCV NMSBoxes via reflection --------

    private static void invokeNMSBoxes(Object rects,
                                       FloatPointer scoresPtr,
                                       Mat scoresMat,
                                       float scoreThreshold,
                                       float iouThreshold,
                                       Object indices) throws Exception {

        Method[] methods = opencv_dnn.class.getMethods();
        List<Method> candidates = new ArrayList<>();
        for (Method m : methods) {
            if ("NMSBoxes".equals(m.getName())) candidates.add(m);
        }

        // 尝试不同的参数组合
        Object[] scoreCandidates = new Object[]{scoresPtr, scoresMat};
        Object[] indexCandidates = new Object[]{indices};

        // 添加额外的参数类型选项
        for (int pass = 0; pass < 3; pass++) {
            int wantLen = (pass == 0) ? 5 : 7;

            // 遍历所有可能的参数组合
            for (Object scores : scoreCandidates) {
                for (Object idx : indexCandidates) {
                    // 尝试 FloatPointer + IntPointer 组合
                    if (scores instanceof FloatPointer && idx instanceof Mat) {
                        // 尝试转换 Mat 为 IntPointer
                        try {
                            Class<?> intPointerClass = Class.forName("org.bytedeco.javacpp.IntPointer");
                            if (intPointerClass != null) {
                                Method mm = findNmsMethodForIntPointer(candidates, wantLen, rects, scores, idx);
                                if (mm != null) {
                                    if (wantLen == 5) {
                                        mm.invoke(null, rects, scores, scoreThreshold, iouThreshold, idx);
                                    } else {
                                        mm.invoke(null, rects, scores, scoreThreshold, iouThreshold, idx, 1.0f, 0);
                                    }
                                    return;
                                }
                            }
                        } catch (Exception e) {
                            // 忽略转换失败
                        }
                    }

                    Method mm = findNmsMethod(candidates, wantLen, rects, scores, idx);
                    if (mm == null) continue;

                    if (wantLen == 5) {
                        mm.invoke(null, rects, scores, scoreThreshold, iouThreshold, idx);
                    } else {
                        // eta=1.0, top_k=0
                        mm.invoke(null, rects, scores, scoreThreshold, iouThreshold, idx, 1.0f, 0);
                    }
                    return;
                }
            }
        }

        // 如果上述方法都不行，尝试使用 float[] 和 int[] 的方法
        try {
            Object[] rectCandidates = {rects};
            if (rects instanceof Rect2dVector) {
                rectCandidates = new Object[]{rects, ((Rect2dVector) rects).get()};
            } else if (rects instanceof RectVector) {
                rectCandidates = new Object[]{rects, ((RectVector) rects).get()};
            }

            for (Object rectObj : rectCandidates) {
                Method mm = findNmsMethodWithPrimitiveArrays(candidates, rectObj, scoresPtr, indices);
                if (mm != null) {
                    mm.invoke(null, rectObj, convertFloatPointerToFloatArray(scoresPtr),
                            scoreThreshold, iouThreshold, convertIndicesToIntArray(indices));
                    return;
                }
            }
        } catch (Exception e) {
            // 继续尝试其他方法
        }

        throw new NoSuchMethodException(
                "No matching opencv_dnn.NMSBoxes(Rect/Rect2dVector, FloatPointer, float, float, indices [, float, int])");
    }

    private static Method findNmsMethodForIntPointer(List<Method> methods,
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
            if (!isIntPointerType(p[4])) continue;

            if (paramLen == 7) {
                if (!p[5].equals(float.class) || !p[6].equals(int.class)) continue;
            }
            return m;
        }
        return null;
    }

    private static boolean isIntPointerType(Class<?> paramType) {
        return paramType.isAssignableFrom(Mat.class) ||
                "org.bytedeco.javacpp.IntPointer".equals(paramType.getName()) ||
                paramType.getName().endsWith("IntVector") ||
                paramType.isArray() && paramType.getComponentType() == int.class;
    }

    private static Method findNmsMethodWithPrimitiveArrays(List<Method> methods,
                                                           Object rects,
                                                           FloatPointer scores,
                                                           Object indices) {
        for (Method m : methods) {
            Class<?>[] p = m.getParameterTypes();
            if (p.length != 5) continue; // 仅检查5参数版本

            if (!p[0].isAssignableFrom(rects.getClass())) continue;
            if (!p[1].equals(float[].class)) continue; // float[] 类型
            if (!p[2].equals(float.class) || !p[3].equals(float.class)) continue;
            if (!p[4].equals(int[].class)) continue; // int[] 类型

            return m;
        }
        return null;
    }

    private static float[] convertFloatPointerToFloatArray(FloatPointer fp) {
        int size = (int) fp.limit();
        float[] arr = new float[size];
        for (int i = 0; i < size; i++) {
            arr[i] = fp.get(i);
        }
        return arr;
    }

    private static int[] convertIndicesToIntArray(Object indices) throws Exception {
        if (indices instanceof Mat) {
            Mat mat = (Mat) indices;
            int total = (int) mat.total();
            int[] arr = new int[total];
            try (IntIndexer indexer = mat.createIndexer()) {
                for (int i = 0; i < total; i++) {
                    arr[i] = indexer.get(i);
                }
            }
            return arr;
        } else {
            // 尝试反射获取IntVector等类型的数据
            try {
                Method sizeMethod = indices.getClass().getMethod("size");
                Method getMethod = indices.getClass().getMethod("get", long.class);
                long size = (long) sizeMethod.invoke(indices);
                int[] arr = new int[(int) size];
                for (int i = 0; i < size; i++) {
                    arr[i] = ((Number) getMethod.invoke(indices, (long) i)).intValue();
                }
                return arr;
            } catch (Exception e) {
                throw new RuntimeException("无法转换indices为int数组: " + e.getMessage(), e);
            }
        }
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

    private static Object createIndicesContainer() throws Exception {
        List<String> candidates = Arrays.asList(
                "org.bytedeco.opencv.opencv_core.IntVector",
                "org.bytedeco.opencv.opencv_text.IntVector"
        );
        for (String name : candidates) {
            try {
                Class<?> clazz = Class.forName(name);
                Constructor<?> ctor = clazz.getDeclaredConstructor();
                ctor.setAccessible(true);
                return ctor.newInstance();
            } catch (ClassNotFoundException ignore) {
                // try next
            }
        }
        return new Mat();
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
// -------- signature logging --------
    private static volatile boolean printedNmsSig = false;

    private static void logAvailableNmsBoxesSignaturesOnce() {
        if (printedNmsSig) return;
        printedNmsSig = true;
        try {
            for (Method m : opencv_dnn.class.getMethods()) {
                if (!"NMSBoxes".equals(m.getName())) continue;
                log.debug("可用 OpenCV NMSBoxes 签名: {}", m.toGenericString());
            }
        } catch (Throwable ignore) {
        }
    }

    /**
     * 调试方法：打印所有可用的NMSBoxes方法签名，用于排查版本兼容性问题
     */
    public static void printNmsBoxesSignatures() {
        log.info("=== OpenCV NMSBoxes 方法签名信息 ===");
        try {
            Method[] methods = opencv_dnn.class.getMethods();
            for (Method m : methods) {
                if ("NMSBoxes".equals(m.getName())) {
                    System.out.println("方法签名: " + m.toGenericString());
                    Class<?>[] paramTypes = m.getParameterTypes();
                    System.out.println("  参数类型: ");
                    for (int i = 0; i < paramTypes.length; i++) {
                        System.out.println("    [" + i + "] " + paramTypes[i].getName());
                    }
                    System.out.println();
                }
            }
        } catch (Exception e) {
            log.warn("获取NMSBoxes方法签名时出错: " + e.getMessage());
            e.printStackTrace();
        }

        // 打印版本信息
        log.info("=== JavaCV/OpenCV 版本信息 ===");
        try {
            Class<?> versionClass = Class.forName("org.bytedeco.opencv.global.opencv_imgcodecs");
            log.info("OpenCV JavaCPP 绑定类加载成功");
        } catch (ClassNotFoundException e) {
            log.warn("OpenCV JavaCPP 绑定类未找到: " + e.getMessage());
        }
    }
}
