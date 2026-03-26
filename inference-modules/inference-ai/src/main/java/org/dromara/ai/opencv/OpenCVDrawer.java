package org.dromara.ai.opencv;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacpp.BytePointer;
import org.bytedeco.javacpp.indexer.IntIndexer;
import org.bytedeco.javacpp.indexer.UByteIndexer;
import org.bytedeco.opencv.global.opencv_core;
import org.bytedeco.opencv.global.opencv_imgcodecs;
import org.bytedeco.opencv.global.opencv_imgproc;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.MatVector;
import org.bytedeco.opencv.opencv_core.Scalar;
import org.bytedeco.opencv.opencv_core.Size;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.runtime.DetectionMeta;
import org.dromara.ai.util.FontUtils;

import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * OpenCV绘制工具类
 * 使用JavaCV的OpenCV进行高性能图像绘制
 *
 * @author zhanggaoxue
 * @since 2025-12-25
 */
@Slf4j
public class OpenCVDrawer {

    private static Font chineseFont;

    static {
        try {
            // 加载中文字体
            chineseFont = FontUtils.getChineseFont("youai.ttf", 28);
            log.info("成功加载字体文件: {}", chineseFont.getName());
            if (chineseFont == null) {
                log.warn("字体文件不存在，使用默认字体");
                chineseFont = new Font("Microsoft YaHei", Font.BOLD, 26);
            }
        } catch (Exception e) {
            log.error("加载字体文件失败，使用默认字体", e);
            chineseFont = new Font("Microsoft YaHei", Font.BOLD, 26);
        }
    }

    public static Mat drawBoundingBoxes(Mat image, AnalysisResultVo result) {
        if (result == null || result.getBoxes() == null || result.getBoxes().isEmpty()) {
            return image;
        }

        Mat output = image.clone();

        // 计算缩放
        double[] scales = calculateScale(image, result);
        double scaleX = scales[0];
        double scaleY = scales[1];

        for (AnalysisResultVo.BBox box : result.getBoxes()) {
            // 应用缩放
            int x1 = (int) Math.round(box.getX1() * scaleX);
            int y1 = (int) Math.round(box.getY1() * scaleY);
            int x2 = (int) Math.round(box.getX2() * scaleX);
            int y2 = (int) Math.round(box.getY2() * scaleY);

            org.bytedeco.opencv.opencv_core.Point pt1 = new org.bytedeco.opencv.opencv_core.Point(x1, y1);
            org.bytedeco.opencv.opencv_core.Point pt2 = new org.bytedeco.opencv.opencv_core.Point(x2, y2);

            Scalar color = parseRgbColor(box.getRgb());
            opencv_imgproc.rectangle(output, pt1, pt2, color, 3, opencv_imgproc.LINE_AA, 0);

            String label = String.format("%s %.2f", box.getClassName(), box.getConfidence());
            int[] baseLine = new int[1];
            Size labelSize = opencv_imgproc.getTextSize(label, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                0.9, 2, baseLine);

            int labelY = Math.max(y1, labelSize.height());
            org.bytedeco.opencv.opencv_core.Point labelPt = new org.bytedeco.opencv.opencv_core.Point(x1, labelY);

            opencv_imgproc.rectangle(output,
                new org.bytedeco.opencv.opencv_core.Point(x1, labelY - labelSize.height() - 5),
                new org.bytedeco.opencv.opencv_core.Point(x1 + labelSize.width(), labelY + baseLine[0]),
                color, -1, opencv_imgproc.LINE_AA, 0);

            opencv_imgproc.putText(output, label, labelPt, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                0.9, new Scalar(255, 255, 255, 0), 2, opencv_imgproc.LINE_AA, false);
        }

        return output;
    }

    public static Mat drawBoundingBoxesByServer(Mat image, AnalysisResultVo result) {
        if (result == null || result.getBoxes() == null || result.getBoxes().isEmpty()) {
            return image;
        }

        // 计算缩放
        double[] scales = calculateScale(image, result);
        double scaleX = scales[0];
        double scaleY = scales[1];

        // 直接在原始图像上绘制，不 clone，确保直播效果图框被绘制
        for (AnalysisResultVo.BBox box : result.getBoxes()) {
            // 应用缩放
            int x1 = (int) Math.round(box.getX1() * scaleX);
            int y1 = (int) Math.round(box.getY1() * scaleY);
            int x2 = (int) Math.round(box.getX2() * scaleX);
            int y2 = (int) Math.round(box.getY2() * scaleY);

            org.bytedeco.opencv.opencv_core.Point pt1 = new org.bytedeco.opencv.opencv_core.Point(x1, y1);
            org.bytedeco.opencv.opencv_core.Point pt2 = new org.bytedeco.opencv.opencv_core.Point(x2, y2);

            Scalar color = parseRgbColor(box.getRgb());
            opencv_imgproc.rectangle(image, pt1, pt2, color, 3, opencv_imgproc.LINE_AA, 0);

            String label = String.format("%s %.2f", box.getServerName(), box.getConfidence());
            int[] baseLine = new int[1];
            Size labelSize = opencv_imgproc.getTextSize(label, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                0.9, 2, baseLine);

            int labelY = Math.max(y1, labelSize.height());
            org.bytedeco.opencv.opencv_core.Point labelPt = new org.bytedeco.opencv.opencv_core.Point(x1, labelY);

            opencv_imgproc.rectangle(image,
                new org.bytedeco.opencv.opencv_core.Point(x1, labelY - labelSize.height() - 5),
                new org.bytedeco.opencv.opencv_core.Point(x1 + labelSize.width(), labelY + baseLine[0]),
                color, -1, opencv_imgproc.LINE_AA, 0);

            opencv_imgproc.putText(image, label, labelPt, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                0.9, new Scalar(255, 255, 255, 0), 2, opencv_imgproc.LINE_AA, false);
        }

        return image;
    }

    public static Mat drawBoundingBoxesByServerChinese(Mat image, AnalysisResultVo result) {
        if (result == null || result.getBoxes() == null || result.getBoxes().isEmpty()) {
            return image;
        }

        // 计算缩放
        double[] scales = calculateScale(image, result);
        double scaleX = scales[0];
        double scaleY = scales[1];

        // 使用 OpenCV 绘制边界框（高性能）
        for (AnalysisResultVo.BBox box : result.getBoxes()) {
            // 应用缩放
            int x1 = (int) Math.round(box.getX1() * scaleX);
            int y1 = (int) Math.round(box.getY1() * scaleY);
            int x2 = (int) Math.round(box.getX2() * scaleX);
            int y2 = (int) Math.round(box.getY2() * scaleY);

            org.bytedeco.opencv.opencv_core.Point pt1 = new org.bytedeco.opencv.opencv_core.Point(x1, y1);
            org.bytedeco.opencv.opencv_core.Point pt2 = new org.bytedeco.opencv.opencv_core.Point(x2, y2);

            Scalar color = parseRgbColor(box.getRgb());
            opencv_imgproc.rectangle(image, pt1, pt2, color, 3, opencv_imgproc.LINE_AA, 0);

            // 调试日志：验证 RGB 字段
            if (log.isDebugEnabled()) {
                log.debug("绘制边界框: serverName={}, rgb={}, BGR=({},{},{})",
                    box.getServerName(), box.getRgb(), color.get(0), color.get(1), color.get(2));
            }
        }

        // 使用 AWT 绘制中文标签（只处理文字部分，影响最小）
        drawChineseLabelsOptimized(image, result, scaleX, scaleY);

        return image;
    }

    /**
     * 优化的中文标签绘制：只对标签区域进行 Mat<->BufferedImage 转换
     */
    private static void drawChineseLabelsOptimized(Mat image, AnalysisResultVo result, double scaleX, double scaleY) {
        try {
            int imgWidth = image.cols();
            int imgHeight = image.rows();
            UByteIndexer indexer = image.createIndexer();

            for (AnalysisResultVo.BBox box : result.getBoxes()) {
                String label = String.format("%s %.2f", box.getServerName(), box.getConfidence());

                // 解析 RGB 字符串为 AWT Color（注意：AWT 使用 RGB 格式）
                Color bgColor = parseAwtColor(box.getRgb());

                // 使用临时 BufferedImage 计算文字大小
                BufferedImage tempImg = new BufferedImage(1, 1, BufferedImage.TYPE_3BYTE_BGR);
                Graphics2D g2dTemp = tempImg.createGraphics();
                g2dTemp.setFont(chineseFont);
                g2dTemp.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                FontMetrics fm = g2dTemp.getFontMetrics();
                int labelWidth = fm.stringWidth(label);
                int labelHeight = fm.getHeight();
                g2dTemp.dispose();

                // 应用缩放
                int x1 = (int) Math.round(box.getX1() * scaleX);
                int y1 = (int) Math.round(box.getY1() * scaleY);

                int labelX = x1;
                int labelY = Math.max(y1 - 5, labelHeight);

                // 计算标签区域
                int rectX = Math.max(0, labelX - 4);
                int rectY = Math.max(0, labelY - labelHeight);
                int rectW = Math.min(labelWidth + 12, imgWidth - rectX);
                int rectH = Math.min(labelHeight + 12, imgHeight - rectY);

                if (rectW <= 0 || rectH <= 0) {
                    continue;
                }

                // 创建小的 BufferedImage 用于绘制标签（使用 TYPE_3BYTE_BGR 与 OpenCV 保持一致）
                BufferedImage labelImg = new BufferedImage(rectW, rectH, BufferedImage.TYPE_3BYTE_BGR);
                Graphics2D g2d = labelImg.createGraphics();
                g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2d.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

                // 绘制背景（AWT 会自动转换 RGB → BGR）
                g2d.setColor(bgColor);
                g2d.fillRect(0, 0, rectW, rectH);

                // 绘制白色文字
                g2d.setColor(Color.WHITE);
                g2d.setFont(chineseFont);
                g2d.drawString(label, 6, labelHeight - fm.getDescent() + 2);
                g2d.dispose();

                // 将标签图像复制回 Mat（TYPE_3BYTE_BGR 已经是 BGR 顺序）
                byte[] labelData = (byte[]) labelImg.getRaster().getDataElements(0, 0, rectW, rectH, null);
                for (int y = 0; y < rectH; y++) {
                    for (int x = 0; x < rectW; x++) {
                        int idx = (y * rectW + x) * 3;
                        int matY = rectY + y;
                        int matX = rectX + x;
                        if (matY < imgHeight && matX < imgWidth) {
                            indexer.put(matY, matX, 0, labelData[idx] & 0xFF);     // B
                            indexer.put(matY, matX, 1, labelData[idx + 1] & 0xFF); // G
                            indexer.put(matY, matX, 2, labelData[idx + 2] & 0xFF); // R
                        }
                    }
                }
            }

            indexer.release();
        } catch (Exception e) {
            log.error("绘制中文标签失败", e);
        }
    }

    /**
     * 将RGB字符串转换为AWT Color
     */
    private static Color parseAwtColor(String rgb) {
        if (rgb == null || rgb.isEmpty()) {
            return new Color(0, 255, 0);
        }
        try {
            String[] parts = rgb.split(",");
            if (parts.length == 3) {
                int r = Integer.parseInt(parts[0].trim());
                int g = Integer.parseInt(parts[1].trim());
                int b = Integer.parseInt(parts[2].trim());
                return new Color(r, g, b);
            }
        } catch (Exception e) {
            log.warn("解析RGB颜色失败: {}", rgb, e);
        }
        return new Color(0, 255, 0);
    }

    public static Mat drawPolygons(Mat image, AnalysisResultVo result) {
        if (result == null || result.getPolys() == null || result.getPolys().isEmpty()) {
            return image;
        }

        // 计算缩放
        double[] scales = calculateScale(image, result);
        double scaleX = scales[0];
        double scaleY = scales[1];

        // 直接在原始图像上绘制，不 clone
        for (AnalysisResultVo.Polygon poly : result.getPolys()) {
            if (poly.getPoints() == null || poly.getPoints().isEmpty()) {
                continue;
            }

            MatVector contours = new MatVector(1);
            Mat contour = new Mat(poly.getPoints().size(), 1, opencv_core.CV_32SC2);

            IntIndexer indexer = contour.createIndexer();
            for (int i = 0; i < poly.getPoints().size(); i++) {
                AnalysisResultVo.Point point = poly.getPoints().get(i);
                // 应用缩放
                indexer.put(i, 0, 0, (int) Math.round(point.getX() * scaleX));
                indexer.put(i, 0, 1, (int) Math.round(point.getY() * scaleY));
            }
            indexer.release();

            contours.put(0, contour);

            Scalar color = parseRgbColor(poly.getRgb());
            opencv_imgproc.drawContours(image, contours, 0, color, 3, opencv_imgproc.LINE_AA,
                new Mat(), Integer.MAX_VALUE, new org.bytedeco.opencv.opencv_core.Point());

            if (!poly.getPoints().isEmpty()) {
                AnalysisResultVo.Point firstPoint = poly.getPoints().get(0);
                String label = String.format("%s %.2f", poly.getClassName(), poly.getConfidence());

                // 应用缩放
                int fx = (int) Math.round(firstPoint.getX() * scaleX);
                int fy = (int) Math.round(firstPoint.getY() * scaleY);
                org.bytedeco.opencv.opencv_core.Point labelPt = new org.bytedeco.opencv.opencv_core.Point(fx, fy - 10);
                opencv_imgproc.putText(image, label, labelPt, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                    0.9, new Scalar(255, 255, 255, 0), 2, opencv_imgproc.LINE_AA, false);
            }

            contour.release();
            contours.close();
        }

        return image;
    }

    /**
     * 计算坐标缩放比例
     */
    private static double[] calculateScale(Mat image, AnalysisResultVo result) {
        int imgW = image.cols();
        int imgH = image.rows();

        // 统一约定：当 originalWidth/originalHeight 可用时，bbox 已经处于“原图坐标系”，
        // 否则会把已经还原到原图的框再次缩放，表现为框整体偏向左上、尺寸偏小。
        if (result.getOriginalWidth() > 0 && result.getOriginalHeight() > 0) {
            double scaleX = (double) imgW / result.getOriginalWidth();
            double scaleY = (double) imgH / result.getOriginalHeight();
            return new double[]{scaleX, scaleY};
        }

        // 若没有 originalWidth/originalHeight，才退化使用 scaleRatio。
        // 意味着结果框可能仍处于缩放后/模型输入坐标系。
        double scaleX = 1.0;
        double scaleY = 1.0;
        if (result.getScaleRatio() > 0.1) {
            scaleX *= result.getScaleRatio();
            scaleY *= result.getScaleRatio();
        }

        return new double[]{scaleX, scaleY};
    }

    /**
     * 绘制 DetectionMeta (Live Stream Overlay)
     */
    public static Mat drawBoundingBoxes(Mat image, DetectionMeta meta) {
        if (meta == null || meta.getBoxes() == null || meta.getBoxes().isEmpty()) {
            return image;
        }

        Mat output = image.clone();
        drawBoundingBoxesInPlace(output, meta);
        return output;
    }

    /**
     * 就地绘制 DetectionMeta (无 clone，高性能) - 默认样式
     */
    public static void drawBoundingBoxesInPlace(Mat image, DetectionMeta meta) {
        if (meta == null || meta.getBoxes() == null || meta.getBoxes().isEmpty()) {
            return;
        }
        // 默认自适应逻辑
        int imgW = image.cols();
        double adaptiveScale = Math.max(0.5, Math.min(2.0, imgW / 1920.0));
        int thickness = Math.max(1, (int) Math.round(3 * adaptiveScale));
        double fontScale = Math.max(0.5, 0.9 * adaptiveScale);

        drawBoundingBoxesInPlace(image, meta, thickness, fontScale, thickness, 5);
    }

    /**
     * 就地绘制 DetectionMeta (自定义样式)
     */
    public static void drawBoundingBoxesInPlace(Mat image, DetectionMeta meta,
                                                int boxThickness, double fontScale,
                                                int fontThickness, int labelPadding) {
        if (meta == null || meta.getBoxes() == null || meta.getBoxes().isEmpty()) {
            return;
        }

        // 计算缩放
        double[] scales = calculateScale(image, meta);
        double scaleX = scales[0];
        double scaleY = scales[1];

        for (DetectionMeta.BBox box : meta.getBoxes()) {
            if (box == null) continue;

            // 应用缩放
            int x1 = (int) Math.round(box.getX1() * scaleX);
            int y1 = (int) Math.round(box.getY1() * scaleY);
            int x2 = (int) Math.round(box.getX2() * scaleX);
            int y2 = (int) Math.round(box.getY2() * scaleY);

            org.bytedeco.opencv.opencv_core.Point pt1 = new org.bytedeco.opencv.opencv_core.Point(x1, y1);
            org.bytedeco.opencv.opencv_core.Point pt2 = new org.bytedeco.opencv.opencv_core.Point(x2, y2);

            Scalar color = parseRgbColor(box.getRgb());
            opencv_imgproc.rectangle(image, pt1, pt2, color, boxThickness, opencv_imgproc.LINE_AA, 0);

            String label = String.format("%s %.2f", box.getLabel() == null ? "" : box.getLabel(), box.getConfidence());
            int[] baseLine = new int[1];
            Size labelSize = opencv_imgproc.getTextSize(label, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                fontScale, fontThickness, baseLine);

            int labelY = Math.max(y1, labelSize.height());
            org.bytedeco.opencv.opencv_core.Point labelPt = new org.bytedeco.opencv.opencv_core.Point(x1, labelY);

            // 标签背景
            opencv_imgproc.rectangle(image,
                new org.bytedeco.opencv.opencv_core.Point(x1, labelY - labelSize.height() - labelPadding),
                new org.bytedeco.opencv.opencv_core.Point(x1 + labelSize.width(), labelY + baseLine[0]),
                color, -1, opencv_imgproc.LINE_AA, 0);

            // 标签文字
            opencv_imgproc.putText(image, label, labelPt, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                fontScale, new Scalar(255, 255, 255, 0), fontThickness, opencv_imgproc.LINE_AA, false);
        }
    }

    /**
     * 计算坐标缩放比例 (DetectionMeta)
     */
    private static double[] calculateScale(Mat image, DetectionMeta meta) {
        int imgW = image.cols();
        int imgH = image.rows();

        // 当 originalWidth/originalHeight 可用时，DetectionMeta.boxes 视为原图坐标。
        // VideoPipelineOrchestrator 的直播叠框、溯源图绘制都走这里；如果再叠乘 scaleRatio，
        // 会把已经还原到原图的框再缩放一遍，导致“框没对准目标、整体向左上偏”。
        if (meta.getOriginalWidth() > 0 && meta.getOriginalHeight() > 0) {
            double scaleX = (double) imgW / meta.getOriginalWidth();
            double scaleY = (double) imgH / meta.getOriginalHeight();
            return new double[]{scaleX, scaleY};
        }

        // 兼容旧链路：若没有 originalWidth/originalHeight，才退化使用 scaleRatio。
        double scaleX = 1.0;
        double scaleY = 1.0;
        if (meta.getScaleRatio() > 0.1) {
            scaleX *= meta.getScaleRatio();
            scaleY *= meta.getScaleRatio();
        }

        return new double[]{scaleX, scaleY};
    }

    public static Mat drawMaskArea(Mat image, AnalysisResultVo result) {
        if (result == null || result.getMaskArea() == null) {
            return image;
        }

        // 直接在原始图像上绘制，不 clone
        AnalysisResultVo.MaskAreaInfo maskArea = result.getMaskArea();

        if (maskArea.getPerClassRatios() != null && !maskArea.getPerClassRatios().isEmpty()) {
            int y = 30;
            for (AnalysisResultVo.PerClassRatios ratio : maskArea.getPerClassRatios()) {
                String text = String.format("%s: %.2f%%", ratio.getClassName(), ratio.getRatio() * 100);

                opencv_imgproc.putText(image, text, new org.bytedeco.opencv.opencv_core.Point(10, y),
                    opencv_imgproc.FONT_HERSHEY_SIMPLEX, 0.9,
                    new Scalar(0, 255, 0, 0), 2, opencv_imgproc.LINE_AA, false);
                y += 25;
            }
        }

        return image;
    }

    public static byte[] matToJpegBytes(Mat mat) {
        BytePointer buffer = new BytePointer();
        opencv_imgcodecs.imencode(".jpg", mat, buffer);

        byte[] bytes = new byte[(int) buffer.limit()];
        buffer.get(bytes);

        buffer.deallocate();
        return bytes;
    }

    public static Mat jpegBytesToMat(byte[] jpegBytes) {
        Mat buffer = new Mat(jpegBytes);
        Mat image = opencv_imgcodecs.imdecode(buffer, opencv_imgcodecs.IMREAD_COLOR);
        buffer.release();
        return image;
    }

    /**
     * BufferedImage 转 OpenCV Mat
     * Java2DFrameConverter 返回 TYPE_3BYTE_BGR 但实际数据是 RGB 顺序，需要交换通道
     */
    public static Mat bufferedImageToMat(BufferedImage img) {
        if (img == null) {
            return new Mat();
        }

        int width = img.getWidth();
        int height = img.getHeight();
        Mat mat = new Mat(height, width, opencv_core.CV_8UC3);

        // 获取 BufferedImage 的像素数据
        byte[] data = (byte[]) img.getRaster().getDataElements(0, 0, width, height, null);

        // 使用 UByteIndexer 将数据复制到 Mat
        UByteIndexer indexer = mat.createIndexer();

        // Java2DFrameConverter 的 TYPE_3BYTE_BGR 实际存储的是 RGB 数据
        // 需要交换 R 和 B 通道才能与 OpenCV 的 BGR 格式匹配
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int idx = (y * width + x) * 3;
                // data[idx] 实际是 R，data[idx+2] 实际是 B
                // OpenCV 需要：channel 0=B, channel 1=G, channel 2=R
                indexer.put(y, x, 0, data[idx + 2] & 0xFF);     // R -> B (channel 0)
                indexer.put(y, x, 1, data[idx + 1] & 0xFF);     // G -> G (channel 1)
                indexer.put(y, x, 2, data[idx] & 0xFF);         // B -> R (channel 2)
            }
        }

        indexer.release();
        return mat;
    }

    /**
     * OpenCV Mat 转 BufferedImage
     * Mat 是 BGR 顺序，TYPE_3BYTE_BGR 也是 BGR 顺序，直接对应复制
     */
    public static BufferedImage matToBufferedImage(Mat mat) {
        if (mat == null || mat.isNull() || mat.empty()) {
            return null;
        }

        int width = mat.cols();
        int height = mat.rows();
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);

        // 获取像素数据
        byte[] data = (byte[]) img.getRaster().getDataElements(0, 0, width, height, null);

        // 创建临时 Mat 并 clone，确保数据独立
        Mat tempMat = mat.clone();
        try {
            UByteIndexer indexer = tempMat.createIndexer();

            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int idx = (y * width + x) * 3;
                    // OpenCV Mat: channel 0=B, channel 1=G, channel 2=R
                    // TYPE_3BYTE_BGR: data[idx]=B, data[idx+1]=G, data[idx+2]=R
                    // 直接对应复制，无需转换
                    data[idx] = (byte) indexer.get(y, x, 0);     // B <- channel 0
                    data[idx + 1] = (byte) indexer.get(y, x, 1); // G <- channel 1
                    data[idx + 2] = (byte) indexer.get(y, x, 2); // R <- channel 2
                }
            }

            indexer.release();
        } finally {
            tempMat.release();
        }

        return img;
    }

    /**
     * 将RGB颜色字符串解析为OpenCV Scalar对象
     */
    private static Scalar parseRgbColor(String rgb) {
        if (rgb == null || rgb.isEmpty()) {
            return new Scalar(0, 255, 0, 0);
        }

        try {
            String[] parts = rgb.split(",");
            if (parts.length == 3) {
                int r = Integer.parseInt(parts[0].trim());
                int g = Integer.parseInt(parts[1].trim());
                int b = Integer.parseInt(parts[2].trim());
                return new Scalar(b, g, r, 0);
            }
        } catch (Exception e) {
            log.warn("解析RGB颜色失败: {}", rgb, e);
        }

        return new Scalar(0, 255, 0, 0);
    }
}
