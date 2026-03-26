package org.dromara.qwen.exception;

/**
 * vLLM SDK 基础异常类
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
public class QWenException extends RuntimeException {

    public QWenException(String message) {
        super(message);
    }

    public QWenException(String message, Throwable cause) {
        super(message, cause);
    }

    public QWenException(Throwable cause) {
        super(cause);
    }
}
