package org.dromara.common.m7s.config;

import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * M7sProperties
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:07:38
 */
@Data
@ConfigurationProperties(prefix = "m7s")
public class M7sProperties {
    private String ip;
    private Integer httpPort;
    private String accessKey;
    private String accessSecret;
    private String secretKey;
    private Long  timeout;

    @Value("${public-network.m7s.ip}")
    private String publicIp;

    @Value("${public-network.m7s.port}")
    private String publicHttpPort;

    private String domain;
    private Integer rtmpPort;
    private Integer rtspPort;
    private Integer sslPort;

    private String rtmpPrefix = "rtmp://";
    private String httpPrefix = "http://";
    private String httpsPrefix = "https://";
    private String wsPrefix = "ws://";
    private String wssPrefix = "wss://";
    private String livePrefix = "live/";
    private String playerPrefix = "player/";
    private String wsFlvPrefix = "/flv/";
    private String wssFlvPrefix = "/flv/";
    private String httpFlvPrefix = "/flv/";
    private String httpsFlvPrefix = "/flv/";
    private String videoFlvPrefix = "/flv/vod/live/";
    private String httpMp4Prefix = "/mp4/";
}
