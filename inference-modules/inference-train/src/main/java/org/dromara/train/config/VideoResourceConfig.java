package org.dromara.train.config;

import lombok.RequiredArgsConstructor;
import org.dromara.train.config.properties.VideoProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * VideoResourceConfig
 *
 * @author zhanggaoxue
 * @since 2026-04-17  17:32:59
 */
@Configuration
@RequiredArgsConstructor
public class VideoResourceConfig implements WebMvcConfigurer {

    private final VideoProperties videoProperties;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String rootPath = videoProperties.getRootPath();

        // 确保路径以 / 结尾
        if (!rootPath.endsWith("/")) {
            rootPath = rootPath + "/";
        }

        // Windows路径需要特殊处理
        String resourceLocation;
        if (rootPath.matches("^[A-Za-z]:.*")) {
            // Windows路径: E:/aidata/ -> file:///E:/aidata/
            resourceLocation = "file:///" + rootPath.replace("\\", "/");
        } else {
            // Linux路径: /aidata/ -> file:/aidata/
            resourceLocation = "file:" + rootPath;
        }

        registry.addResourceHandler("/videos/**")
            .addResourceLocations(resourceLocation)
            .setCachePeriod(3600 * 24 * 30); // 缓存30天

        System.out.println("[VideoResource] 视频资源映射: /videos/** -> " + resourceLocation);
    }
}
