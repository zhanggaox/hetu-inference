package org.dromara.qwen.exception;

/**
 * vLLM API 调用异常
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
public class QWenApiException extends QWenException {

    private final int statusCode;
    private final String responseBody;

    public QWenApiException(int statusCode, String message, String responseBody) {
        super(message);
        this.statusCode = statusCode;
        this.responseBody = responseBody;
    }

    public QWenApiException(int statusCode, String message, String responseBody, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
        this.responseBody = responseBody;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public String getResponseBody() {
        return responseBody;
    }

    @Override
    public String toString() {
        return "VllmApiException{" +
                "statusCode=" + statusCode +
                ", message='" + getMessage() + '\'' +
                ", responseBody='" + responseBody + '\'' +
                '}';
    }
}
