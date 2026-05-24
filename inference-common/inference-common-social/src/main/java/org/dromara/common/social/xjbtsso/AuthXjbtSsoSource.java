package org.dromara.common.social.xjbtsso;

import me.zhyd.oauth.config.AuthSource;
import me.zhyd.oauth.request.AuthDefaultRequest;

/**
 * 新疆兵团统一认证 OAuth2.0 认证源
 *
 * @author zhanggaoxue
 * @date 2026-05-19
 */
public enum AuthXjbtSsoSource implements AuthSource {

    /**
     * 新疆兵团统一认证平台
     */
    XJBT_SSO {
        /**
         * 授权页面地址
         */
        @Override
        public String authorize() {
            return AuthXjbtSsoRequest.SERVER_URL + "/authcenter/getOauth2Authorize";
        }

        /**
         * 获取accessToken的接口
         */
        @Override
        public String accessToken() {
            return AuthXjbtSsoRequest.SERVER_URL + "/authcenter/getOauth2Token";
        }

        /**
         * 获取用户信息的接口
         */
        @Override
        public String userInfo() {
            return AuthXjbtSsoRequest.SERVER_URL + "/authcenter/getOauth2UserInfo";
        }

        /**
         * 平台对应的 AuthRequest 实现类
         */
        @Override
        public Class<? extends AuthDefaultRequest> getTargetClass() {
            return AuthXjbtSsoRequest.class;
        }

        /**
         * 刷新 accessToken 的接口
         */
        @Override
        public String refresh() {
            return AuthXjbtSsoRequest.SERVER_URL + "/authcenter/tokenRefresh";
        }


    }
}
