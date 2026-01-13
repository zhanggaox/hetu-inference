package org.dromara.common.m7s.dto;

import lombok.Data;

/**
 * LoginResponse
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:01:36
 */
@Data
public class LoginResponse {
    private int code;
    private String message;
    private LoginData data;

    @Data
    public static class LoginData {
        private String token;
        private UserInfo userInfo;
    }

    @Data
    public static class UserInfo {
        private String username;
        private String expiresAt;
    }
}
