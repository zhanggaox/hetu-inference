package org.dromara.common.m7s.dto;

import lombok.Data;

/**
 * StreamInfo
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:57:24
 */
@Data
public class StreamInfo {
    private String path;
    private int state;
    private int subscribers;
    private AudioTrack audioTrack;
    private VideoTrack videoTrack;
    private String startTime;
    private String pluginName;
    private String type;
    private String meta;
    private boolean isPaused;
    private int gop;
    private int speed;
    private String bufferTime;
    private boolean stopOnIdle;
}
