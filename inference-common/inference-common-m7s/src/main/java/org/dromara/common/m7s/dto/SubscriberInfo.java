package org.dromara.common.m7s.dto;

import lombok.Data;

/**
 * SubscriberInfo
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:58:29
 */
@Data
public class SubscriberInfo {
    private int id;
    private String startTime;
    private ReaderInfo audioReader;
    private ReaderInfo videoReader;
    private String meta;
    private String bufferTime;
    private int subMode;
    private int syncMode;
    private String pluginName;
    private String type;
}
