package org.dromara.common.m7s.dto;

import lombok.Data;

import java.util.List;

/**
 * SubscriberListResponse
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:58:12
 */
@Data
public class SubscriberListResponse {
    private int code;
    private String message;
    private int total;
    private int pageNum;
    private int pageSize;
    private List<SubscriberInfo> data;
}
