package org.dromara.common.m7s.dto;

import lombok.Data;

import java.util.List;

/**
 * RecordListResponse
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:59:43
 */
@Data
public class RecordListResponse {
    private int code;
    private String message;
    private List<RecordInfo> data;
}
