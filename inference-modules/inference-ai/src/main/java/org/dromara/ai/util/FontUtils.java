package org.dromara.ai.util;

import lombok.extern.slf4j.Slf4j;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 字体工具类
 * 解决在Linux环境下无法显示中文的问题
 */
@Slf4j
public class FontUtils {

    private static final ConcurrentHashMap<String, Font> FONT_CACHE = new ConcurrentHashMap<>();

    // 定义字体目录
    private static final String CUSTOM_FONT_DIR = "/home/hetu/inference/service/hetu-inference/fonts";

    /**
     * 获取中文字体
     * @param size 字体大小
     * @return Font对象
     */
    public static Font getChineseFont(float size) {
        return getChineseFont("youai", size);
    }

    /**
     * 获取指定名称的中文字体
     * @param fontName 字体名称
     * @param size 字体大小
     * @return Font对象
     */
    public static Font getChineseFont(String fontName, float size) {
        String key = fontName + "_" + size;
        Font font = FONT_CACHE.get(key);
        if (font != null) {
            return font;
        }

        // 从资源目录加载字体
        font = loadFontFromResource(fontName, size);
        if (font != null) {
            FONT_CACHE.put(key, font);
            return font;
        }

        // 尝试从系统获取字体
        font = getSystemFont(fontName, size);
        if (font != null) {
            FONT_CACHE.put(key, font);
            return font;
        }

        // 从自定义字体目录加载字体
//        font = loadFontFromFile(fontName, size);
//        if (font != null) {
//            FONT_CACHE.put(key, font);
//            return font;
//        }

        // 尝试使用常见的中文字体
        font = getFallbackFont(size);
        if (font != null) {
            FONT_CACHE.put(key, font);
            return font;
        }

        // 如果都获取不到，使用默认字体
        font = new Font("SansSerif", Font.PLAIN, (int) size);
        FONT_CACHE.put(key, font);
        log.warn("无法加载中文字体: {}，使用默认字体", fontName);
        return font;
    }

    /**
     * 从系统获取字体
     * @param fontName 字体名称
     * @param size 字体大小
     * @return Font对象
     */
    private static Font getSystemFont(String fontName, float size) {
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        Font[] fonts = ge.getAllFonts();

        // 优先查找完全匹配的字体名称
        for (Font font : fonts) {
            if (font.getName().equalsIgnoreCase(fontName)) {
                log.info("找到完全匹配的系统字体: {}", font.getName());
                return font.deriveFont(Font.BOLD, size);
            }
        }

        // 然后查找包含关键词的字体
        for (Font font : fonts) {
            if (font.getName().toLowerCase().contains(fontName.toLowerCase()) ||
                font.getName().contains("抖音") ||
                font.getName().contains("douyin") ||
                font.getName().contains("有爱") ||
                font.getName().contains("youai")) {
                log.info("找到匹配字体: {}", font.getName());
                return font.deriveFont(Font.BOLD, size);
            }
        }

        // 最后查找其他常见中文字体
        for (Font font : fonts) {
            if (font.getName().contains("微软雅黑") ||
                font.getName().contains("Microsoft YaHei") ||
                font.getName().contains("文泉驿") ||
                font.getName().contains("WenQuanYi") ||
                font.getName().contains("黑体") ||
                font.getName().contains("SimHei") ||
                font.getName().contains("宋体") ||
                font.getName().contains("SimSun")) {
                log.info("找到备选中文字体: {}", font.getName());
                return font.deriveFont(Font.BOLD, size);
            }
        }

        return null;
    }

    /**
     * 从资源目录加载字体
     * @param fontName 字体名称
     * @param size 字体大小
     * @return Font对象
     */
    private static Font loadFontFromResource(String fontName, float size) {
        // 尝试多种可能的字体资源路径
        String[] fontResourcePaths = {
            "fonts/" + fontName + ".ttc",
            "fonts/" + fontName + ".ttf",
            "fonts/youai.ttf",
            "fonts/douyin.ttf",
            "fonts/youai.ttc",
            "fonts/douyin.ttc"
        };

        for (String fontPath : fontResourcePaths) {
            try (InputStream is = FontUtils.class.getClassLoader().getResourceAsStream(fontPath)) {
                if (is != null) {
                    Font font = Font.createFont(Font.TRUETYPE_FONT, is);
                    log.info("成功从资源目录加载字体文件: {}", fontPath);
                    return font.deriveFont(Font.BOLD, size);
                } else {
                    log.debug("资源目录中未找到字体文件: {}", fontPath);
                }
            } catch (Exception e) {
                log.warn("从资源目录加载字体失败: {}", fontPath, e);
            }
        }

        return null;
    }


    /**
     * 从文件系统加载字体
     * @param fontName 字体名称
     * @param size 字体大小
     * @return Font对象
     */
    private static Font loadFontFromFile(String fontName, float size) {
        // 尝试多种可能的字体文件路径
        String[] fontPaths = {
            CUSTOM_FONT_DIR + "/" + fontName + ".ttc",
            CUSTOM_FONT_DIR + "/" + fontName + ".ttf",
            CUSTOM_FONT_DIR + "/youai.ttf",
            CUSTOM_FONT_DIR + "/douyin.ttf",
            CUSTOM_FONT_DIR + "/youai.ttc",
            CUSTOM_FONT_DIR + "/douyin.ttc"
        };

        for (String fontPath : fontPaths) {
            try {
                Path path = Paths.get(fontPath);
                if (Files.exists(path) && Files.isReadable(path)) {
                    File fontFile = path.toFile();
                    Font font = Font.createFont(Font.TRUETYPE_FONT, fontFile);
                    log.info("成功从文件系统加载字体文件: {}", fontPath);
                    return font.deriveFont(Font.BOLD, size);
                } else {
                    log.debug("字体文件不存在或不可读: {}", fontPath);
                }
            } catch (Exception e) {
                log.warn("从文件系统加载字体失败: {}", fontPath, e);
            }
        }

        // 列出目录中的所有字体文件以供调试
        try {
            log.info("自定义字体目录中的文件:");
            Files.list(Paths.get(CUSTOM_FONT_DIR)).forEach(path ->
                log.info("  {}", path.getFileName().toString()));
        } catch (Exception e) {
            log.warn("无法列出字体目录内容", e);
        }

        return null;
    }

    /**
     * 获取备选字体
     * @param size 字体大小
     * @return Font对象
     */
    private static Font getFallbackFont(float size) {
        // 尝试使用系统中常见的中文字体
        String[] fallbackFonts = {"Microsoft YaHei", "SimHei", "SimSun", "Noto Sans CJK SC", "WenQuanYi Zen Hei", "DejaVu Sans"};

        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        Font[] allFonts = ge.getAllFonts();

        for (String fallbackFont : fallbackFonts) {
            for (Font font : allFonts) {
                if (font.getName().equalsIgnoreCase(fallbackFont) || font.getName().contains(fallbackFont)) {
                    log.info("使用备选字体: {}", font.getName());
                    return font.deriveFont(Font.BOLD, size);
                }
            }
        }

        // 如果连备选字体都找不到，尝试使用任何可用的字体
        if (allFonts.length > 0) {
            Font font = allFonts[0];
            log.info("使用系统默认字体: {}", font.getName());
            return font.deriveFont(Font.BOLD, size);
        }

        return null;
    }
}
