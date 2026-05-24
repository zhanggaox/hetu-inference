package org.dromara.train.config.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * VideoProperties
 *
 * @author zhanggaoxue
 * @since 2026-04-17  17:32:29
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "video")
public class VideoProperties {
    /**
     * 视频文件根目录
     */
    private String rootPath = "/aidata/";
}
