package org.dromara.common.m7s.dto;

import lombok.Data;

/**
 * RecordCatalogItem
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:01:03
 */
@Data
public class RecordCatalogItem {
    private String streamPath;
    private int count;
    private String startTime;
    private String endTime;
}
