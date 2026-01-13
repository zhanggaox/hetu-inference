package org.dromara.common.m7s.service;

import org.dromara.common.m7s.dto.SummaryResponse;
import org.dromara.common.m7s.dto.SysInfoResponse;

/**
 * M7sSystemService
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:51:56
 */
public interface M7sSystemService {
    SysInfoResponse getSysInfo();
    SummaryResponse getSummary();
}
