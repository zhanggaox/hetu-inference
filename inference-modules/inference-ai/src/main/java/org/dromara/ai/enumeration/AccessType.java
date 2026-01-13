package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

/**
 * 接入类型枚举
 */
@Getter
public enum AccessType implements BaseEnum<Integer> {
    /**
     * 视频流接入
     */
    VIDEO_STREAM(0, "视频流"),

    /**
     * 图片接入
     */
    IMAGE(1, "图片"),

    /**
     * 其他类型（为将来扩展预留）
     */
    OTHER(2, "其他");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    AccessType(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    @JsonValue
    public Integer getCode() {
        return code;
    }

    @JsonCreator
    public static AccessType fromCode(int code) {
        for (AccessType type : values()) {
            if (type.getCode() == code) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown AccessTypeEnum code: " + code);
    }

    public static AccessType valueOf(Integer code) {
        for (AccessType type : values()) {
            if (type.getCode().equals(code)) {
                return type;
            }
        }
        return null;
    }
}
