package org.dromara.common.m7s.dto;

import lombok.Data;

/**
 * AudioTrack
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:57:40
 */
@Data
public class AudioTrack {
    private String codec;
    private String delta;
    private String meta;
    private int bps;
    private int fps;
    private int sampleRate;
    private int channels;
}
