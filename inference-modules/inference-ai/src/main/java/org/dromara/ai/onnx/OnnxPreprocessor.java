package org.dromara.ai.onnx;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.global.opencv_core;
import org.bytedeco.opencv.global.opencv_dnn;
import org.bytedeco.opencv.global.opencv_imgproc;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Size;
import org.bytedeco.opencv.opencv_core.Scalar;

import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * 完全对齐 Ultralytics YOLOv11 的预处理（推理侧常规路径）
 *
 * 对齐点：
 * 1) LetterBox：等比缩放 + padding 到 modelWidth/modelHeight
 * 2) BGR -> RGB
 * 3) uint8 -> float32, /255.0
 * 4) HWC -> CHW（NCHW 输入）
 *
 * 说明：
 * - 为了降低端侧预处理耗时并避免“无信息的放大”，这里默认 scaleUp=false：
 *   当原图小于模型输入张量时，不再放大原图内容，只做 padding；
 *   当原图大于张量时，会按 letterbox 规则等比缩小到不超过张量。
 * - 默认不做 stride 对齐（auto=false），保持和 export/推理一致性更强。
 */
@Slf4j
public class OnnxPreprocessor {

    /** 预处理输出：NCHW + letterbox 参数（用于后处理 scale_boxes） */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PreprocessResult {
        /** NCHW float 数组（长度 = 3*inH*inW），已 /255 且 RGB */
        private float[] nchw;
        /** 输入 Tensor 形状：{1,3,inH,inW} */
        private long[] shape;

        /** letterbox 的缩放因子 gain（r） */
        private float gain;
        /** letterbox padX（左侧 pad 像素数；右侧同值或差 1） */
        private float padX;
        /** letterbox padY（上侧 pad 像素数；下侧同值或差 1） */
        private float padY;

        /** 原图宽高 */
        private int originalWidth;
        private int originalHeight;

        /** 模型输入宽高 */
        private int modelWidth;
        private int modelHeight;
    }

    /**
     * Ultralytics 风格 letterbox + RGB + /255 + NCHW
     *
     * @param bgrInput OpenCV Mat（BGR）
     * @param modelWidth  例如 1280
     * @param modelHeight 例如 1280
     */
    public static PreprocessResult preprocessUltralyticsYolo(Mat bgrInput, int modelWidth, int modelHeight) {
        if (bgrInput == null || bgrInput.empty()) {
            throw new IllegalArgumentException("input Mat is null/empty");
        }

        int origH = bgrInput.rows();
        int origW = bgrInput.cols();

        // Letterbox: compute gain & padding (Ultralytics-style)
        float r = Math.min((float) modelWidth / origW, (float) modelHeight / origH);

        // 默认不放大（scaleUp=false）：原图小于张量时不做内容放大，只 pad 到张量
        boolean scaleUp = false;
        if (!scaleUp) r = Math.min(r, 1.0f);

        int newUnpadW = Math.round(origW * r);
        int newUnpadH = Math.round(origH * r);

        float dw = modelWidth - newUnpadW;
        float dh = modelHeight - newUnpadH;

        // Ultralytics：dw, dh 均分到两侧
        dw /= 2.0f;
        dh /= 2.0f;

        // resize（等比）。如果只需要 padding（r==1 且尺寸不变），可跳过 resize。
        Mat resized;
        if (newUnpadW == origW && newUnpadH == origH) {
            resized = bgrInput;
        } else {
            resized = new Mat();
            opencv_imgproc.resize(bgrInput, resized, new Size(newUnpadW, newUnpadH), 0, 0, opencv_imgproc.INTER_LINEAR);
        }

        // padding（默认边界填充 114，Ultralytics 常用）
        int top = Math.round(dh - 0.1f);
        int bottom = Math.round(dh + 0.1f);
        int left = Math.round(dw - 0.1f);
        int right = Math.round(dw + 0.1f);

        Mat padded;
        if (top == 0 && bottom == 0 && left == 0 && right == 0 && resized == bgrInput) {
            // 完全同尺寸且无需 pad，直接复用输入 Mat
            padded = bgrInput;
        } else {
            padded = new Mat();
            opencv_core.copyMakeBorder(resized, padded, top, bottom, left, right, opencv_core.BORDER_CONSTANT,
                new Scalar(114.0, 114.0, 114.0, 0.0));
        }

        // 使用 OpenCV DNN blobFromImage 一次性完成：BGR->RGB(swapRB) + /255 + HWC->NCHW
        // 说明：blob 的 shape 是 [1,3,H,W]，Mat 通常为 CV_32F 且 channels=1（4D blob）。
        Mat blob = invokeBlobFromImage(padded, modelWidth, modelHeight);

        int inH = modelHeight;
        int inW = modelWidth;
        int channels = 3;
        long total = blob.total(); // 1*3*H*W
        if (total != (long) channels * inH * inW) {
            // 兜底：某些 OpenCV 版本 total() 行为差异，按预期大小分配
            total = (long) channels * inH * inW;
        }

        float[] nchw = new float[(int) total];
        // 直接从连续内存拷贝 float 数据到 Java 数组，避免逐像素循环
        try (org.bytedeco.javacpp.FloatPointer fp = new org.bytedeco.javacpp.FloatPointer(blob.data())) {
            fp.get(nchw);
        }

        // 释放临时 Mat（注意：resized/padded 可能指向 bgrInput）
        if (blob != null) blob.release();
        if (padded != null && padded != bgrInput) padded.release();
        if (resized != null && resized != bgrInput) resized.release();

        PreprocessResult out = new PreprocessResult();
        out.setNchw(nchw);
        out.setShape(new long[]{1, 3, inH, inW});
        out.setGain(r);
        out.setPadX(left);
        out.setPadY(top);
        out.setOriginalWidth(origW);
        out.setOriginalHeight(origH);
        out.setModelWidth(modelWidth);
        out.setModelHeight(modelHeight);
        return out;
    }

    /**
     * 兼容不同 bytedeco/opencv 版本的 blobFromImage 重载差异。
     * 目标效果：
     * - scalefactor=1/255
     * - swapRB=true（BGR->RGB）
     * - 不做 crop（我们已经做了 letterbox）
     * - 输出 NCHW float32
     */
    private static Mat invokeBlobFromImage(Mat bgrPadded, int modelWidth, int modelHeight) {
        if (bgrPadded == null || bgrPadded.empty()) {
            throw new IllegalArgumentException("blobFromImage input is null/empty");
        }

        Size size = new Size(modelWidth, modelHeight);
        Scalar mean = new Scalar(0.0, 0.0, 0.0, 0.0);
        double scalefactor = 1.0 / 255.0;
        boolean swapRB = true;
        boolean crop = false;

        // 优先直接调用常见签名
        try {
            // Mat blobFromImage(Mat image, double scalefactor, Size size, Scalar mean, boolean swapRB, boolean crop, int ddepth)
            return opencv_dnn.blobFromImage(bgrPadded, scalefactor, size, mean, swapRB, crop, opencv_core.CV_32F);
        } catch (Throwable ignore) {
            // fallback to reflection
        }

        try {
            // 兼容 6 参数签名：blobFromImage(Mat, double, Size, Scalar, boolean, boolean)
            Method m6 = opencv_dnn.class.getMethod(
                "blobFromImage", Mat.class, double.class, Size.class, Scalar.class, boolean.class, boolean.class);
            Object blob = m6.invoke(null, bgrPadded, scalefactor, size, mean, swapRB, crop);
            return (Mat) blob;
        } catch (Throwable ignore) {
            // try next
        }

        // 扫描方法签名（避免不同平台打包差异）
        for (Method m : opencv_dnn.class.getMethods()) {
            if (!"blobFromImage".equals(m.getName())) continue;
            Class<?>[] p = m.getParameterTypes();
            try {
                if (p.length == 7 && p[0] == Mat.class) {
                    Object blob = m.invoke(null, bgrPadded, scalefactor, size, mean, swapRB, crop, opencv_core.CV_32F);
                    return (Mat) blob;
                }
                if (p.length == 6 && p[0] == Mat.class) {
                    Object blob = m.invoke(null, bgrPadded, scalefactor, size, mean, swapRB, crop);
                    return (Mat) blob;
                }
            } catch (Throwable e) {
                // continue
            }
        }

        throw new IllegalStateException("opencv_dnn.blobFromImage not available in current OpenCV build");
    }
}
