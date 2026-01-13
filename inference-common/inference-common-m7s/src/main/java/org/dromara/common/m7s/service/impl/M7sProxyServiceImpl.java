package org.dromara.common.m7s.service.impl;

import org.dromara.common.m7s.dto.PullProxyListResponse;
import org.dromara.common.m7s.dto.PullProxyRequest;
import org.dromara.common.m7s.service.M7sProxyService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * M7sProxyServiceImpl
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:03:34
 */
@Service
public class M7sProxyServiceImpl implements M7sProxyService {

    @Autowired
    private M7sHttpClient apiClient;

    @Override
    public PullProxyListResponse getPullProxyList() {
        String response = apiClient.get("/api/proxy/pull/list");
        return apiClient.parseResponse(response, PullProxyListResponse.class);
    }

    @Override
    public boolean addPullProxy(PullProxyRequest request) {
        String body = apiClient.toJson(request);
        String response = apiClient.post("/api/proxy/pull/add", body);
        return handleResponse(response);
    }

    @Override
    public boolean updatePullProxy(PullProxyRequest request) {
        String body = apiClient.toJson(request);
        String response = apiClient.post("/api/proxy/pull/update", body);
        return handleResponse(response);
    }

    @Override
    public boolean removePullProxy(int id) {
        String response = apiClient.post("/api/proxy/pull/remove/" + id, "");
        return handleResponse(response);
    }

    private boolean handleResponse(String response) {
        return response != null && !response.isEmpty();
    }
}
