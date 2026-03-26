package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

import java.util.Objects;

/**
 * 场景类型枚举
 */
@Getter
public enum SceneType implements BaseEnum<Integer> {
    /**
     * 服务创建
     */
    SERVICE(0, "服务创建"),

    /**
     * 插件创建
     */
    PLUGIN(1, "插件创建");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    SceneType(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    public static SceneType valueOf(Integer code) {
        if (code == null) {
            return SERVICE;
        }
        for (SceneType type : values()) {
            if (Objects.equals(type.getCode(), code)) {
                return type;
            }
        }
        return SERVICE;
    }
}
