package org.dromara.ai.opencv;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacpp.BytePointer;
import org.bytedeco.javacpp.IntPointer;
import org.bytedeco.javacpp.indexer.IntIndexer;
import org.bytedeco.javacpp.indexer.UByteIndexer;
import org.bytedeco.opencv.global.opencv_core;
import org.bytedeco.opencv.global.opencv_imgcodecs;
import org.bytedeco.opencv.global.opencv_imgproc;
import org.bytedeco.opencv.opencv_core.*;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.util.FontUtils;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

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
            chineseFont = FontUtils.getChineseFont("youai.ttf", 20);
            log.info("成功加载字体文件: {}", chineseFont.getName());
            if (chineseFont == null) {
                log.warn("字体文件不存在，使用默认字体");
                chineseFont = new Font("Microsoft YaHei", Font.BOLD, 18);
            }
        } catch (Exception e) {
            log.error("加载字体文件失败，使用默认字体", e);
            chineseFont = new Font("Microsoft YaHei", Font.BOLD, 18);
        }
    }

    public static Mat drawBoundingBoxes(Mat image, AnalysisResultVo result) {
        if (result == null || result.getBoxes() == null || result.getBoxes().isEmpty()) {
            return image;
        }

        Mat output = image.clone();

        for (AnalysisResultVo.BBox box : result.getBoxes()) {
            org.bytedeco.opencv.opencv_core.Point pt1 = new org.bytedeco.opencv.opencv_core.Point(Math.round(box.getX1()), Math.round(box.getY1()));
            org.bytedeco.opencv.opencv_core.Point pt2 = new org.bytedeco.opencv.opencv_core.Point(Math.round(box.getX2()), Math.round(box.getY2()));

            Scalar color = parseRgbColor(box.getRgb());
            opencv_imgproc.rectangle(output, pt1, pt2, color, 2, opencv_imgproc.LINE_AA, 0);

            String label = String.format("%s %.2f", box.getClassName(), box.getConfidence());
            int[] baseLine = new int[1];
            Size labelSize = opencv_imgproc.getTextSize(label, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                0.5, 1, baseLine);

            int labelY = Math.max(Math.round(box.getY1()), labelSize.height());
            org.bytedeco.opencv.opencv_core.Point labelPt = new org.bytedeco.opencv.opencv_core.Point(Math.round(box.getX1()), labelY);

            opencv_imgproc.rectangle(output,
                new org.bytedeco.opencv.opencv_core.Point(Math.round(box.getX1()), labelY - labelSize.height() - 5),
                new org.bytedeco.opencv.opencv_core.Point(Math.round(box.getX1()) + labelSize.width(), labelY + baseLine[0]),
                color, -1, opencv_imgproc.LINE_AA, 0);

            opencv_imgproc.putText(output, label, labelPt, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                0.5, new Scalar(255, 255, 255, 0), 1, opencv_imgproc.LINE_AA, false);
        }

        return output;
    }

    public static Mat drawBoundingBoxesByServer(Mat image, AnalysisResultVo result) {
        if (result == null || result.getBoxes() == null || result.getBoxes().isEmpty()) {
            return image;
        }

        // 直接在原始图像上绘制，不 clone，确保直播效果图框被绘制
        for (AnalysisResultVo.BBox box : result.getBoxes()) {
            org.bytedeco.opencv.opencv_core.Point pt1 = new org.bytedeco.opencv.opencv_core.Point(Math.round(box.getX1()), Math.round(box.getY1()));
            org.bytedeco.opencv.opencv_core.Point pt2 = new org.bytedeco.opencv.opencv_core.Point(Math.round(box.getX2()), Math.round(box.getY2()));

            Scalar color = parseRgbColor(box.getRgb());
            opencv_imgproc.rectangle(image, pt1, pt2, color, 2, opencv_imgproc.LINE_AA, 0);

            String label = String.format("%s %.2f", box.getServerName(), box.getConfidence());
            int[] baseLine = new int[1];
            Size labelSize = opencv_imgproc.getTextSize(label, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                0.5, 1, baseLine);

            int labelY = Math.max(Math.round(box.getY1()), labelSize.height());
            org.bytedeco.opencv.opencv_core.Point labelPt = new org.bytedeco.opencv.opencv_core.Point(Math.round(box.getX1()), labelY);

            opencv_imgproc.rectangle(image,
                new org.bytedeco.opencv.opencv_core.Point(Math.round(box.getX1()), labelY - labelSize.height() - 5),
                new org.bytedeco.opencv.opencv_core.Point(Math.round(box.getX1()) + labelSize.width(), labelY + baseLine[0]),
                color, -1, opencv_imgproc.LINE_AA, 0);

            opencv_imgproc.putText(image, label, labelPt, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                0.5, new Scalar(255, 255, 255, 0), 1, opencv_imgproc.LINE_AA, false);
        }

        return image;
    }

    public static Mat drawBoundingBoxesByServerChinese(Mat image, AnalysisResultVo result) {
        if (result == null || result.getBoxes() == null || result.getBoxes().isEmpty()) {
            return image;
        }

        // 使用 OpenCV 绘制边界框（高性能）
        for (AnalysisResultVo.BBox box : result.getBoxes()) {
            org.bytedeco.opencv.opencv_core.Point pt1 = new org.bytedeco.opencv.opencv_core.Point(Math.round(box.getX1()), Math.round(box.getY1()));
            org.bytedeco.opencv.opencv_core.Point pt2 = new org.bytedeco.opencv.opencv_core.Point(Math.round(box.getX2()), Math.round(box.getY2()));

            Scalar color = parseRgbColor(box.getRgb());
            opencv_imgproc.rectangle(image, pt1, pt2, color, 2, opencv_imgproc.LINE_AA, 0);

            // 调试日志：验证 RGB 字段
            if (log.isDebugEnabled()) {
                log.debug("绘制边界框: serverName={}, rgb={}, BGR=({},{},{})",
                    box.getServerName(), box.getRgb(), color.get(0), color.get(1), color.get(2));
            }
        }

        // 使用 AWT 绘制中文标签（只处理文字部分，影响最小）
        drawChineseLabelsOptimized(image, result);

        return image;
    }

    /**
     * 优化的中文标签绘制：只对标签区域进行 Mat<->BufferedImage 转换
     */
    private static void drawChineseLabelsOptimized(Mat image, AnalysisResultVo result) {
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

                int x1 = Math.round(box.getX1());
                int y1 = Math.round(box.getY1());
                int labelX = x1;
                int labelY = Math.max(y1 - 5, labelHeight);

                // 计算标签区域
                int rectX = Math.max(0, labelX - 2);
                int rectY = Math.max(0, labelY - labelHeight);
                int rectW = Math.min(labelWidth + 4, imgWidth - rectX);
                int rectH = Math.min(labelHeight + 4, imgHeight - rectY);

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
                g2d.drawString(label, 2, labelHeight - fm.getDescent());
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
                indexer.put(i, 0, 0, Math.round(point.getX()));
                indexer.put(i, 0, 1, Math.round(point.getY()));
            }
            indexer.release();

            contours.put(0, contour);

            Scalar color = parseRgbColor(poly.getRgb());
            opencv_imgproc.drawContours(image, contours, 0, color, 2, opencv_imgproc.LINE_AA,
                new Mat(), Integer.MAX_VALUE, new org.bytedeco.opencv.opencv_core.Point());

            if (!poly.getPoints().isEmpty()) {
                AnalysisResultVo.Point firstPoint = poly.getPoints().get(0);
                String label = String.format("%s %.2f", poly.getClassName(), poly.getConfidence());

                org.bytedeco.opencv.opencv_core.Point labelPt = new org.bytedeco.opencv.opencv_core.Point(Math.round(firstPoint.getX()), Math.round(firstPoint.getY()) - 10);
                opencv_imgproc.putText(image, label, labelPt, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                    0.5, color, 2, opencv_imgproc.LINE_AA, false);
            }

            contour.release();
            contours.close();
        }

        return image;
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
                    opencv_imgproc.FONT_HERSHEY_SIMPLEX, 0.6,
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
