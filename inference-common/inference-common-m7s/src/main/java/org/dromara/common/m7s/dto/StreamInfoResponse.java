package org.dromara.common.m7s.dto;

import lombok.Data;

/**
 * StreamInfoResponse
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:19:07
 */
@Data
public class StreamInfoResponse {
    private int code;
    private String message;
    private StreamInfoData data;

    @Data
    public static class StreamInfoData {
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
}
