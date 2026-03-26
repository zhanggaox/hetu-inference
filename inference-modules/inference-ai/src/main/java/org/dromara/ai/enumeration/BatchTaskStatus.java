package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

/**
 * 批量任务状态
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Getter
public enum BatchTaskStatus implements BaseEnum<Integer> {
    PENDING(0, "待处理"),
    PROCESSING(1, "处理中"),
    COMPLETED(2, "完成"),
    FAILED(3, "失败"),
    RETRY(4, "重试");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    BatchTaskStatus(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    @JsonValue
    public Integer getCode() {
        return code;
    }

    @JsonCreator
    public static BatchTaskStatus fromCode(int code) {
        for (BatchTaskStatus type : values()) {
            if (type.getCode() == code) {
                return type;
            }
        }
        throw new IllegalArgumentException("未知的 BatchTaskStatus 枚举代码: " + code);
    }

    public static BatchTaskStatus valueOf(Integer code) {
        for (BatchTaskStatus type : values()) {
            if (type.getCode().equals(code)) {
                return type;
            }
        }
        return null;
    }

    public static boolean isPendingOrProcessing(BatchTaskStatus status) {
        return status != null && (status.equals(PENDING) || status.equals(PROCESSING));
    }
}
