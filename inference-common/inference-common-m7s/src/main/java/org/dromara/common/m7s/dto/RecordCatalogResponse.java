package org.dromara.common.m7s.dto;

import lombok.Data;

import java.util.List;

/**
 * RecordCatalogResponse
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:00:09
 */
@Data
public class RecordCatalogResponse {
    private int code;
    private String message;
    private List<RecordCatalogItem> data;
}
