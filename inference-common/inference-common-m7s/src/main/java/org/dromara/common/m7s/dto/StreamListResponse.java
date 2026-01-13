package org.dromara.common.m7s.dto;

import lombok.Data;

import java.util.List;

/**
 * StreamListResponse
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:57:03
 */
@Data
public class StreamListResponse {
    private int code;
    private String message;
    private int total;
    private int pageNum;
    private int pageSize;
    private List<StreamInfo> data;
}
