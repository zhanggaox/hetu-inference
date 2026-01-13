package org.dromara.common.m7s.service;

import org.dromara.common.m7s.dto.LoginResponse;

/**
 * M7sAuthService
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:53:07
 */
public interface M7sAuthService {
    LoginResponse login(String username, String password);
    boolean logout();
}
