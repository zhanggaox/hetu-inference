package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

import java.util.Objects;

/**
 * 模型状态枚举
 */
@Getter
public enum ModelStatus implements BaseEnum<Integer> {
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

    ModelStatus(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    public static ModelStatus valueOf(Integer code) {
        for (ModelStatus status : values()) {
            if (Objects.equals(status.getCode(), code)) {
                return status;
            }
        }
        throw new IllegalArgumentException("无效的状态码: " + code);
    }

    public boolean isEnabled() {
        return this == ENABLE;
    }
}
