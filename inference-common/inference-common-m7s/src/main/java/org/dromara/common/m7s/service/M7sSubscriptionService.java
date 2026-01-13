package org.dromara.common.m7s.service;

import org.dromara.common.m7s.dto.SubscriberListResponse;

/**
 * M7sSubscriptionService
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:52:25
 */
public interface M7sSubscriptionService {
    SubscriberListResponse getSubscribers(String streamPath);
    boolean stopSubscribe(int id);
    boolean changeSubscribe(int id, String streamPath);
}
