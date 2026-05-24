package org.dromara.common.social.xjbtsso;

import cn.hutool.core.lang.Dict;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import me.zhyd.oauth.cache.AuthStateCache;
import me.zhyd.oauth.config.AuthConfig;
import me.zhyd.oauth.exception.AuthException;
import me.zhyd.oauth.model.AuthCallback;
import me.zhyd.oauth.model.AuthResponse;
import me.zhyd.oauth.model.AuthToken;
import me.zhyd.oauth.model.AuthUser;
import me.zhyd.oauth.request.AuthDefaultRequest;
import me.zhyd.oauth.utils.UrlBuilder;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.json.utils.JsonUtils;

/**
 * 新疆兵团统一认证 OAuth2.0 请求实现
 *
 * @author zhanggaoxue
 * @date 2026-05-19
 */
public class AuthXjbtSsoRequest extends AuthDefaultRequest {

    public static final String SERVER_URL = SpringUtils.getProperty("justauth.type.xjbt_sso.server-url",
        "https://10.66.241.101");

    public AuthXjbtSsoRequest(AuthConfig config) {
        super(config, AuthXjbtSsoSource.XJBT_SSO);
    }

    public AuthXjbtSsoRequest(AuthConfig config, AuthStateCache authStateCache) {
        super(config, AuthXjbtSsoSource.XJBT_SSO, authStateCache);
    }

    /**
     * 获取访问令牌
     *
     * @param authCallback 授权回调
     * @return token
     */
    @Override
    public AuthToken getAccessToken(AuthCallback authCallback) {
        String body = doPostAuthorizationCode(authCallback.getCode());
        Dict object = JsonUtils.parseMap(body);
        checkResponse(object);

        return AuthToken.builder()
            .accessToken(object.getStr("access_token"))
            .expireIn(object.getInt("expires_in"))
            .build();
    }

    /**
     * 获取用户信息
     *
     * @param authToken token
     * @return 用户信息
     */
    @Override
    public AuthUser getUserInfo(AuthToken authToken) {
        String body = doGetUserInfo(authToken);
        Dict object = JsonUtils.parseMap(body);
        checkResponse(object);

        return AuthUser.builder()
            .uuid(object.getStr("usercode"))
            .username(object.getStr("loginname"))
            .nickname(object.getStr("username"))
            .avatar(object.getStr("avatar"))
            .remark(object.getStr("userorg"))
            .token(authToken)
            .source(source.toString())
            .build();
    }

    /**
     * 执行 POST 请求，获取授权码对应的 access_token
     */
    @Override
    protected String doPostAuthorizationCode(String code) {
        HttpRequest request = HttpRequest.post(source.accessToken())
            .form("grant_type", "authorization_code")
            .form("client_id", config.getClientId())
            .form("client_secret", config.getClientSecret())
            .form("code", code)
            .form("redirect_uri", config.getRedirectUri());

        HttpResponse response = request.execute();
        return response.body();
    }

    /**
     * 执行 GET 请求，获取用户信息
     */
    @Override
    protected String doGetUserInfo(AuthToken authToken) {
        HttpRequest request = HttpRequest.get(source.userInfo())
            .form("access_token", authToken.getAccessToken())
            .form("client_id", config.getClientId());

        HttpResponse response = request.execute();
        return response.body();
    }

    /**
     * 返回带 scope 的授权 URL
     */
    @Override
    public String authorize(String state) {
        return UrlBuilder.fromBaseUrl(super.authorize(state))
            .queryParam("response_type", "code")
            .build();
    }

    @Override
    public AuthResponse<AuthToken> refresh(AuthToken authToken) {

        HttpRequest request = HttpRequest.get(source.refresh()).form("token", authToken.getAccessToken());

        HttpResponse response = request.execute();
        String body = response.body();
        Dict result = JsonUtils.parseMap(body);

        if (!"0".equals(result.getStr("code"))) {
            throw new RuntimeException("令牌刷新失败: " + result.getStr("message"));
        }

        Dict data = (Dict) result.get("data");

        return AuthResponse.<AuthToken>builder()
            .code(Integer.valueOf(result.getStr("code")))
            .msg(result.getStr("message"))
            .data(AuthToken.builder()
                .accessToken(data.getStr("access_token"))
                .expireIn(data.getInt("expires_in"))
                .userId(data.getStr("user_id"))
                .build())
            .build();

    }

    /**
     * 校验响应结果
     *
     * @param object 响应对象
     */
    private static void checkResponse(Dict object) {
        // oauth/token 验证异常
        if (object.containsKey("error")) {
            throw new AuthException(object.getStr("error_description"));
        }
        // user 验证异常
        if (object.containsKey("error_description")) {
            throw new AuthException(object.getStr("error_description"));
        }
    }
}
