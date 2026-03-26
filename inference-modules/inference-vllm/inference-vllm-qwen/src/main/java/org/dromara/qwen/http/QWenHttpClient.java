package org.dromara.qwen.http;

import okhttp3.*;
import okhttp3.logging.HttpLoggingInterceptor;
import okhttp3.sse.EventSource;
import okhttp3.sse.EventSourceListener;
import okhttp3.sse.EventSources;
import org.dromara.qwen.config.QWenClientConfig;
import org.dromara.qwen.exception.QWenApiException;
import org.dromara.qwen.exception.QWenAuthenticationException;
import org.dromara.qwen.exception.QWenException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * vLLM HTTP 客户端
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
public class QWenHttpClient {

    private static final Logger log = LoggerFactory.getLogger(QWenHttpClient.class);
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final OkHttpClient httpClient;
    private final QWenClientConfig config;

    public QWenHttpClient(QWenClientConfig config) {
        this.config = config;

        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .connectTimeout(config.getConnectTimeout())
                .readTimeout(config.getReadTimeout())
                .writeTimeout(config.getWriteTimeout());

        if (config.isEnableLogging()) {
            builder.addInterceptor(new HttpLoggingInterceptor()
                    .setLevel(HttpLoggingInterceptor.Level.BODY));
        }

        this.httpClient = builder.build();
    }

    /**
     * 同步 POST 请求
     *
     * @param endpoint 接口路径
     * @param body     请求体 JSON 字符串
     * @return 响应体字符串
     */
    public String post(String endpoint, String body) {
        String url = buildUrl(endpoint);
        Request request = buildRequest(url, body);

        try (Response response = httpClient.newCall(request).execute()) {
            return handleResponse(response);
        } catch (IOException e) {
            throw new QWenException("Failed to execute HTTP request", e);
        }
    }

    /**
     * 异步 POST 请求
     *
     * @param endpoint 接口路径
     * @param body     请求体 JSON 字符串
     * @return CompletableFuture 包装的响应体字符串
     */
    public CompletableFuture<String> postAsync(String endpoint, String body) {
        String url = buildUrl(endpoint);
        Request request = buildRequest(url, body);

        CompletableFuture<String> future = new CompletableFuture<>();

        httpClient.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                future.completeExceptionally(new QWenException("Failed to execute HTTP request", e));
            }

            @Override
            public void onResponse(Call call, Response response) {
                try {
                    future.complete(handleResponse(response));
                } catch (Exception e) {
                    future.completeExceptionally(e);
                } finally {
                    response.close();
                }
            }
        });

        return future;
    }

    /**
     * SSE 流式请求
     *
     * @param endpoint 接口路径
     * @param body     请求体 JSON 字符串
     * @param onChunk  每个数据块的回调
     * @param onError  错误回调
     * @param onComplete 完成回调
     * @return EventSource 对象，可用于取消请求
     */
    public EventSource postStream(String endpoint, String body,
                                   Consumer<String> onChunk,
                                   Consumer<Throwable> onError,
                                   Runnable onComplete) {
        String url = buildUrl(endpoint);
        Request request = buildRequest(url, body);

        EventSourceListener listener = new EventSourceListener() {
            @Override
            public void onOpen(EventSource eventSource, Response response) {
                log.debug("SSE connection opened: {}", url);
            }

            @Override
            public void onEvent(EventSource eventSource, String id, String type, String data) {
                if ("[DONE]".equals(data)) {
                    onComplete.run();
                    return;
                }
                try {
                    onChunk.accept(data);
                } catch (Exception e) {
                    log.error("Error processing SSE chunk", e);
                    onError.accept(e);
                }
            }

            @Override
            public void onClosed(EventSource eventSource) {
                log.debug("SSE connection closed: {}", url);
                onComplete.run();
            }

            @Override
            public void onFailure(EventSource eventSource, Throwable t, Response response) {
                log.error("SSE connection failed", t);
                if (response != null) {
                    try {
                        String errorBody = response.body() != null ? response.body().string() : "";
                        onError.accept(new QWenApiException(response.code(),
                                "Stream request failed", errorBody, t));
                    } catch (IOException e) {
                        onError.accept(new QWenException("Failed to read error response", e));
                    } finally {
                        response.close();
                    }
                } else {
                    onError.accept(new QWenException("Stream request failed", t));
                }
            }
        };

        return EventSources.createFactory(httpClient).newEventSource(request, listener);
    }

    /**
     * 构建完整 URL
     */
    private String buildUrl(String endpoint) {
        String baseUrl = config.getBaseUrl();
        if (baseUrl.endsWith("/") && endpoint.startsWith("/")) {
            return baseUrl + endpoint.substring(1);
        } else if (!baseUrl.endsWith("/") && !endpoint.startsWith("/")) {
            return baseUrl + "/" + endpoint;
        }
        return baseUrl + endpoint;
    }

    /**
     * 构建 HTTP 请求
     */
    private Request buildRequest(String url, String body) {
        Request.Builder builder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body, JSON))
                .addHeader("Content-Type", "application/json");

        if (config.getApiKey() != null && !config.getApiKey().isEmpty()) {
            builder.addHeader("Authorization", "Bearer " + config.getApiKey());
        }

        return builder.build();
    }

    /**
     * 处理 HTTP 响应
     */
    private String handleResponse(Response response) throws IOException {
        int statusCode = response.code();
        String responseBody = response.body() != null ? response.body().string() : "";

        if (!response.isSuccessful()) {
            if (statusCode == 401 || statusCode == 403) {
                throw new QWenAuthenticationException("Authentication failed: " + responseBody);
            }
            throw new QWenApiException(statusCode, "API request failed", responseBody);
        }

        return responseBody;
    }

    /**
     * 关闭客户端
     */
    public void close() {
        httpClient.dispatcher().executorService().shutdown();
        httpClient.connectionPool().evictAll();
    }

    /**
     * 获取底层 OkHttpClient
     */
    public OkHttpClient getHttpClient() {
        return httpClient;
    }
}
