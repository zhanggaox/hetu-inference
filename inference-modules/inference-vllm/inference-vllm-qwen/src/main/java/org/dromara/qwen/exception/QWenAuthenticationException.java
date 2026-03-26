package org.dromara.qwen.exception;

/**
 * vLLM 认证异常
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
public class QWenAuthenticationException extends QWenException {

    public QWenAuthenticationException(String message) {
        super(message);
    }

    public QWenAuthenticationException(String message, Throwable cause) {
        super(message, cause);
    }
}
