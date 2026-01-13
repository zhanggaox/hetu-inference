package org.dromara.common.m7s.dto;

import lombok.Data;

/**
 * VideoTrack
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:57:55
 */
@Data
public class VideoTrack {
    private String codec;
    private String delta;
    private String meta;
    private int bps;
    private int fps;
    private int width;
    private int height;
    private int gop;
}
