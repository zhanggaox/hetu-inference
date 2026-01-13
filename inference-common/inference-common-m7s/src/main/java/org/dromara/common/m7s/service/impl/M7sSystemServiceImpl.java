package org.dromara.common.m7s.service.impl;

import org.dromara.common.m7s.dto.SummaryResponse;
import org.dromara.common.m7s.dto.SysInfoResponse;
import org.dromara.common.m7s.service.M7sSystemService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * M7sSystemServiceImpl
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:02:14
 */
@Service
public class M7sSystemServiceImpl implements M7sSystemService {

    @Autowired
    private M7sHttpClient apiClient;

    @Override
    public SysInfoResponse getSysInfo() {
        String response = apiClient.get("/api/sysinfo");
        return apiClient.parseResponse(response, SysInfoResponse.class);
    }

    @Override
    public SummaryResponse getSummary() {
        String response = apiClient.get("/api/summary");
        return apiClient.parseResponse(response, SummaryResponse.class);
    }
}
