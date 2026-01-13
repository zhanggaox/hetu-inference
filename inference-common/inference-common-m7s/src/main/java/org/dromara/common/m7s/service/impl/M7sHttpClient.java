package org.dromara.common.m7s.service.impl;

import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.dromara.common.m7s.config.M7sConfig;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * M7sApiClient
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:03:56
 */
@Component
public class M7sHttpClient {
    private final M7sConfig config;
    private final ObjectMapper objectMapper;

    public M7sHttpClient(M7sConfig config, ObjectMapper objectMapper) {
        this.config = config;
        this.objectMapper = objectMapper;
    }

    // todo 待完善 由于m7s服务接口需要携带token，故需添加token实现方法，缓存redis，供其它接口使用

    public String get(String path) {
        try {
            String url = config.getApiBaseUrl() + path;
            Map<String, String> headers = new HashMap<>();
            headers.put("Accept", "application/json");

            HttpResponse response = HttpUtil.createGet(url)
                .addHeaders(headers)
                .execute();

            return response.body();
        } catch (Exception e) {
            throw new RuntimeException("Failed to send GET request to " + path, e);
        }
    }

    public String post(String path, String body) {
        try {
            String url = config.getApiBaseUrl() + path;

            HttpResponse response = HttpUtil.createPost(url)
                .body(body)
                .contentType("application/json")
                .execute();

            return response.body();
        } catch (Exception e) {
            throw new RuntimeException("Failed to send POST request to " + path, e);
        }
    }

    public <T> T parseResponse(String json, Class<T> clazz) {
        try {
            return objectMapper.readValue(json, clazz);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse response", e);
        }
    }

    public String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new RuntimeException("Failed to convert object to JSON", e);
        }
    }
}
