package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

import java.util.Objects;

/**
 * 服务类型枚举
 */
@Getter
public enum ServerType implements BaseEnum<Integer> {
    /**
     * 单服务
     */
    SINGLE(0, "单服务"),

    /**
     * 复合服务
     */
    COMPOSITE(1, "复合服务");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    ServerType(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    public static ServerType valueOf(Integer code) {
        for (ServerType type : values()) {
            if (Objects.equals(type.getCode(), code)) {
                return type;
            }
        }
        throw new IllegalArgumentException("无效的类型码: " + code);
    }

    /**
     * 判断是否为复合服务
     * @return true-复合服务，false-单服务
     */
    public boolean isComposite() {
        return this == COMPOSITE;
    }

    /**
     * 判断是否为单服务
     * @return true-单服务，false-复合服务
     */
    public boolean isSingle() {
        return this == SINGLE;
    }
}
