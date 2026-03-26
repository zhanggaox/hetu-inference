package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

import java.util.Objects;

/**
 * 场景状态枚举
 */
@Getter
public enum SceneStatus implements BaseEnum<Integer> {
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

    SceneStatus(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    public static SceneStatus valueOf(Integer code) {
        if (code == null) {
            return DISABLE;
        }
        for (SceneStatus status : values()) {
            if (Objects.equals(status.getCode(), code)) {
                return status;
            }
        }
        return DISABLE;
    }

    /**
     * 判断是否为启用状态
     *
     * @return true-启用，false-停用
     */
    public boolean isEnable() {
        return this == ENABLE;
    }

    /**
     * 判断是否为停用状态
     *
     * @return true-停用，false-启用
     */
    public boolean isDisable() {
        return this == DISABLE;
    }
}
