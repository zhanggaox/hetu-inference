package org.dromara.common.m7s.service.impl;

import org.dromara.common.m7s.dto.SubscriberListResponse;
import org.dromara.common.m7s.service.M7sSubscriptionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * M7sSubscriptionServiceImpl
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:03:05
 */
@Service
public class M7sSubscriptionServiceImpl implements M7sSubscriptionService {

    @Autowired
    private M7sHttpClient apiClient;

    @Override
    public SubscriberListResponse getSubscribers(String streamPath) {
        String response = apiClient.get("/api/subscribers/" + streamPath);
        return apiClient.parseResponse(response, SubscriberListResponse.class);
    }

    @Override
    public boolean stopSubscribe(int id) {
        String response = apiClient.post("/api/subscribe/stop/" + id, "");
        return handleResponse(response);
    }

    @Override
    public boolean changeSubscribe(int id, String streamPath) {
        String response = apiClient.post("/api/subscribe/change/" + id + "/" + streamPath, "");
        return handleResponse(response);
    }

    private boolean handleResponse(String response) {
        return response != null && !response.isEmpty();
    }
}
