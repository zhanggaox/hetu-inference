package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

import java.util.Objects;

/**
 * 能力状态枚举
 */
@Getter
public enum AbilityStatus implements BaseEnum<Integer> {
    /**
     * 停用
     */
    DISABLE(0, "停用"),

    /**
     * 启用
     */
    ENABLE(1, "启用");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    AbilityStatus(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    public static AbilityStatus valueOf(Integer code) {
        for (AbilityStatus status : values()) {
            if (Objects.equals(status.getCode(), code)) {
                return status;
            }
        }
        throw new IllegalArgumentException("无效的状态码: " + code);
    }

    public boolean isEnable() {
        return this == ENABLE;
    }
}
