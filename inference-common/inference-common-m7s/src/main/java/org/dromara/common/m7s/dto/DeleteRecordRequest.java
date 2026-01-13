package org.dromara.common.m7s.dto;

import lombok.Data;

/**
 * DeleteRecordRequest
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:01:15
 */
@Data
public class DeleteRecordRequest {
    private String startTime;
    private String endTime;
    private String range;
}
