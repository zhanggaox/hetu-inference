package org.dromara.common.m7s.service;

import org.dromara.common.m7s.dto.PullProxyListResponse;
import org.dromara.common.m7s.dto.PullProxyRequest;

/**
 * M7sProxyService
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:52:36
 */
public interface M7sProxyService {
    PullProxyListResponse getPullProxyList();
    boolean addPullProxy(PullProxyRequest request);
    boolean updatePullProxy(PullProxyRequest request);
    boolean removePullProxy(int id);
}
