package org.dromara.common.m7s.dto;

import lombok.Data;

import java.util.List;

/**
 * PullProxyListResponse
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:58:59
 */
@Data
public class PullProxyListResponse {
    private int code;
    private String message;
    private List<PullProxyInfo> data;
}
