package org.dromara.common.m7s.dto;

import lombok.Data;

/**
 * PullProxyInfo
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:59:12
 */
@Data
public class PullProxyInfo {
    private int ID;
    private String createTime;
    private String updateTime;
    private int parentID;
    private String name;
    private String type;
    private int status;
    private String pullURL;
}
