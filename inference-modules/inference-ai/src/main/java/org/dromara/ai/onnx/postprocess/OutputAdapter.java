package org.dromara.ai.onnx.postprocess;

import java.util.Map;

/**
 * ORT 输出适配工具：把常见输出布局统一为 [N][F]（每行一个候选，每列一个特征）。
 * <p>
 * YOLO 常见导出：
 * - float[][][]: [1][F][N]
 * - float[][]  : [N][F] 或 [F][N]
 */
public final class OutputAdapter {
    private OutputAdapter() {
    }

    public static float[][] toDetNxF(Object output) {
        if (output == null) return null;

        if (output instanceof float[][][]) {
            float[][][] o = (float[][][]) output;
            if (o.length == 0 || o[0].length == 0) return null;
            float[][] feat = o[0]; // [F][N]
            int F = feat.length;
            int N = feat[0].length;
            float[][] det = new float[N][F];
            for (int f = 0; f < F; f++) {
                for (int i = 0; i < N; i++) {
                    det[i][f] = feat[f][i];
                }
            }
            return det;
        }

        if (output instanceof float[][]) {
            float[][] o = (float[][]) output;
            if (o.length == 0) return null;

            int a = o.length;
            int b = o[0].length;

            // 常见：N=33600, F=84/85（即 [N][F]）
            if (b <= 512) {
                return o;
            }

            // 常见： [F][N]（F 很小，N 很大） -> transpose
            if (a <= 512 && b > a) {
                int F = a;
                int N = b;
                float[][] det = new float[N][F];
                for (int f = 0; f < F; f++) {
                    for (int i = 0; i < N; i++) {
                        det[i][f] = o[f][i];
                    }
                }
                return det;
            }

            return o;
        }

        throw new IllegalArgumentException("Unsupported output type: " + output.getClass());
    }

    /**
     * 为 YOLO Segment 选出 det 与 proto 两个输出：
     * - det: float[][][] 或 float[][]
     * - proto: float[][][][]
     * <p>
     * 你可以把全部 ORT 输出放进 ctx.ortOutputs（outputName->value），此处会自动扫描；
     * 也兼容把 ctx.ortOutput 直接设为 Object[]{det, proto}。
     *
     * @return Object[]{detObj, protoObj}
     */
    public static Object[] pickYoloSegDetAndProto(PostprocessContext ctx) {
        if (ctx == null) return new Object[]{null, null};

        // 1) 优先从 ortOutputs 扫描
        Map<String, Object> outs = ctx.getOrtOutputs();
        if (outs != null && !outs.isEmpty()) {
            Object det = null;
            Object proto = null;
            for (Object v : outs.values()) {
                if (v == null) continue;
                if (proto == null && v instanceof float[][][][]) proto = v;
                if (det == null && (v instanceof float[][][] || v instanceof float[][])) det = v;
            }
            if (det != null || proto != null) return new Object[]{det, proto};
        }

        // 2) 兼容 ctx.ortOutput = Object[]{det, proto}
        Object o = ctx.getOrtOutput();
        if (o instanceof Object[]) {
            Object[] arr = (Object[]) o;
            Object det = arr.length > 0 ? arr[0] : null;
            Object proto = arr.length > 1 ? arr[1] : null;
            return new Object[]{det, proto};
        }

        // 3) 只有单输出（detect）
        return new Object[]{ctx.getOrtOutput(), null};
    }

    public static float[][] toDetNxF(Object output, boolean builtInNms) {
        if (output == null) return null;

        if (output instanceof float[][][]) {
            float[][][] o = (float[][][]) output;
            if (o.length == 0 || o[0].length == 0) return null;
            float[][] feat = o[0]; // [F][N]
            int F = feat.length;
            int N = feat[0].length;
            if (builtInNms) {
                float[][] det = new float[F][N];
                for (int f = 0; f < F; f++) {
                    if (feat[0][4] > 0) {
                        det[f] = feat[f];
                    }
                }
                return det;
            }

            float[][] det = new float[N][F];
            for (int f = 0; f < F; f++) {
                for (int i = 0; i < N; i++) {
                    det[i][f] = feat[f][i];
                }
            }
            return det;
        }

        if (output instanceof float[][]) {
            float[][] o = (float[][]) output;
            if (o.length == 0) return null;

            int a = o.length;
            int b = o[0].length;

            // 如果是内置NMS的模型
            if (builtInNms) {
                // 内置NMS模型输出格式：每行是 [x1, y1, x2, y2, conf, classId]
                // 直接返回，因为已经是正确的格式 [detections, features]
                if (b == 6) { // [x1, y1, x2, y2, conf, classId] 格式
                    return o;
                }
            }

            // 常见：N=33600, F=84/85（即 [N][F]）
            if (b <= 512) {
                return o;
            }

            // 常见： [F][N]（F 很小，N 很大） -> transpose
            if (a <= 512 && b > a) {
                int F = a;
                int N = b;
                float[][] det = new float[N][F];
                for (int f = 0; f < F; f++) {
                    for (int i = 0; i < N; i++) {
                        det[i][f] = o[f][i];
                    }
                }
                return det;
            }

            return o;
        }

        throw new IllegalArgumentException("Unsupported output type: " + output.getClass());
    }
}
