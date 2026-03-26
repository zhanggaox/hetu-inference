package org.dromara.qwen.model.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 消息内容部分，支持多模态
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ContentPart {

    /**
     * 内容类型：text, image_url 等
     */
    private String type;

    /**
     * 文本内容（当 type=text 时）
     */
    private String text;

    /**
     * 图片 URL（当 type=image_url 时）
     */
    private ImageUrl imageUrl;

    /**
     * 创建文本内容
     */
    public static ContentPart text(String text) {
        return ContentPart.builder()
                .type("text")
                .text(text)
                .build();
    }

    /**
     * 创建图片内容
     */
    public static ContentPart imageUrl(String url) {
        return ContentPart.builder()
                .type("image_url")
                .imageUrl(new ImageUrl(url, null))
                .build();
    }

    /**
     * 创建图片内容（带细节级别）
     */
    public static ContentPart imageUrl(String url, String detail) {
        return ContentPart.builder()
                .type("image_url")
                .imageUrl(new ImageUrl(url, detail))
                .build();
    }

    /**
     * 图片 URL 内部类
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ImageUrl {
        private String url;
        private String detail; // auto, low, high
    }
}
