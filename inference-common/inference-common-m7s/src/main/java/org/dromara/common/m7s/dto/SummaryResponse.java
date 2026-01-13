package org.dromara.common.m7s.dto;

import lombok.Data;

import java.util.List;

/**
 * SummaryResponse
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:20:28
 */
@Data
public class SummaryResponse {
    private String address;
    private MemoryInfo memory;
    private int cpuUsage;
    private HardDiskInfo hardDisk;
    private List<NetworkInfo> netWork;
    private int streamCount;
    private int subscribeCount;
    private int pullCount;
    private int pushCount;
    private int recordCount;
    private int transformCount;

    @Data
    public static class MemoryInfo {
        private String total;
        private String free;
        private String used;
        private double usage;
    }

    @Data
    public static class HardDiskInfo {
        private String total;
        private String free;
        private String used;
        private double usage;
    }

    @Data
    public static class NetworkInfo {
        private String name;
        private String receive;
        private String sent;
        private String receiveSpeed;
        private String sentSpeed;
    }


}
