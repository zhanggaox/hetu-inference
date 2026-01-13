package org.dromara.common.m7s.dto;

import lombok.Data;

/**
 * PullProxyRequest
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:59:29
 */
@Data
public class PullProxyRequest {
    private Integer ID;
    private int parentID;
    private String name;
    private String type;
    private String pullURL;
    private Boolean pullOnStart;
    private Boolean stopOnIdle;
    private Boolean audio;
    private String description;
    private String recordPath;
    private String recordFragment;
    private String streamPath;
}
