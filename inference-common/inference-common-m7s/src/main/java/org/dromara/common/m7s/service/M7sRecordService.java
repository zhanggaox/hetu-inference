package org.dromara.common.m7s.service;

import org.dromara.common.m7s.dto.DeleteRecordRequest;
import org.dromara.common.m7s.dto.RecordCatalogResponse;
import org.dromara.common.m7s.dto.RecordListResponse;

/**
 * M7sRecordService
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:52:57
 */
public interface M7sRecordService {
    RecordListResponse getRecordList();
    RecordCatalogResponse getRecordCatalog(String type);
    boolean deleteRecord(String type, String streamPath, DeleteRecordRequest request);
}
