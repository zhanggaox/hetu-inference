package org.dromara.common.m7s.dto;

import lombok.Data;

import java.util.List;

/**
 * SysInfoResponse
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:53:40
 */
@Data
public class SysInfoResponse {
    private int code;
    private String message;
    private SysInfoData data;

    @Data
    public static class SysInfoData {
        private String startTime;
        private String localIP;
        private String publicIP;
        private String version;
        private String goVersion;
        private String os;
        private String arch;
        private int cpus;
        private List<PluginInfo> plugins;
    }

    @Data
    public static class PluginInfo {
        private String name;
        private PluginDescription description;
    }

    @Data
    public static class PluginDescription {
        private String playAddr;
        private String version;
        private String downloadAddr;
        private String userConfig;
        private String pushAddr;
        private String tcp;
        private String udp;
        private String pullAddr;
    }
}
