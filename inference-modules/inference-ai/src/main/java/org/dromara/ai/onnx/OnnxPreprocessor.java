package org.dromara.ai.onnx;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.global.opencv_core;
import org.bytedeco.opencv.global.opencv_imgproc;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Size;
import org.bytedeco.opencv.opencv_core.Scalar;
import org.bytedeco.javacpp.indexer.FloatIndexer;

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
 * - 默认 scaleUp=true（与常见推理一致），如需禁用可自行改参数
 * - 默认不做 stride 对齐（auto=false），保持和 export/推理一致性更强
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

        // ---- 1) Letterbox: compute gain & padding (Ultralytics-style)
        float r = Math.min((float) modelWidth / origW, (float) modelHeight / origH);

        // scaleUp = true（推理常见）
        boolean scaleUp = true;
        if (!scaleUp) {
            r = Math.min(r, 1.0f);
        }

        int newUnpadW = Math.round(origW * r);
        int newUnpadH = Math.round(origH * r);

        float dw = modelWidth - newUnpadW;
        float dh = modelHeight - newUnpadH;

        // Ultralytics：dw, dh 均分到两侧
        dw /= 2.0f;
        dh /= 2.0f;

        // resize（等比）
        Mat resized = new Mat();
        opencv_imgproc.resize(bgrInput, resized, new Size(newUnpadW, newUnpadH), 0, 0, opencv_imgproc.INTER_LINEAR);

        // padding（默认边界填充 114，Ultralytics 常用）
        int top = Math.round(dh - 0.1f);
        int bottom = Math.round(dh + 0.1f);
        int left = Math.round(dw - 0.1f);
        int right = Math.round(dw + 0.1f);

        Mat padded = new Mat();
        opencv_core.copyMakeBorder(resized, padded, top, bottom, left, right, opencv_core.BORDER_CONSTANT,
            new Scalar(114.0, 114.0, 114.0, 0.0));

        // 保证最终尺寸严格等于模型输入
        if (padded.cols() != modelWidth || padded.rows() != modelHeight) {
            Mat fixed = new Mat();
            opencv_imgproc.resize(padded, fixed, new Size(modelWidth, modelHeight), 0, 0, opencv_imgproc.INTER_LINEAR);
            padded = fixed;
        }

        // ---- 2) BGR -> RGB
        Mat rgb = new Mat();
        opencv_imgproc.cvtColor(padded, rgb, opencv_imgproc.COLOR_BGR2RGB);

        // ---- 3) to float32 and /255
        Mat fp32 = new Mat();
        rgb.convertTo(fp32, opencv_core.CV_32FC3, 1.0 / 255.0, 0.0);

        // ---- 4) HWC -> CHW (NCHW)
        int inH = fp32.rows();
        int inW = fp32.cols();
        int channels = fp32.channels(); // should be 3
        if (channels != 3) {
            throw new IllegalStateException("Expected 3 channels after COLOR_BGR2RGB, got " + channels);
        }

        float[] nchw = new float[channels * inH * inW];
        int hw = inH * inW;

        // 使用 FloatIndexer 读取 CV_32FC3，兼容 bytedeco/opencv 的 Mat API
        FloatIndexer indexer = fp32.createIndexer();
        try {
            for (int y = 0; y < inH; y++) {
                for (int x = 0; x < inW; x++) {
                    float rCh = indexer.get(y, x, 0);
                    float gCh = indexer.get(y, x, 1);
                    float bCh = indexer.get(y, x, 2);

                    int pos = y * inW + x;
                    nchw[pos] = rCh;            // R
                    nchw[hw + pos] = gCh;       // G
                    nchw[2 * hw + pos] = bCh;   // B
                }
            }
        } finally {
            indexer.release();
        }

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
}
