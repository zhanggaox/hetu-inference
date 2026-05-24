package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

/**
 * 事件生成类型
 */
@Getter
public enum AuditType implements BaseEnum<Integer> {
    /**
     * 自动
     */
    AUTO(0, "自动"),

    /**
     * 人工
     */
    SALARY(1, "人工");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    AuditType(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    @JsonValue
    public Integer getCode() {
        return code;
    }

    @JsonCreator
    public static AuditType fromCode(int code) {
        for (AuditType type : values()) {
            if (type.getCode() == code) {
                return type;
            }
        }
        throw new IllegalArgumentException("未知的 AccessType 枚举代码: " + code);
    }

    public static AuditType valueOf(Integer code) {
        for (AuditType type : values()) {
            if (type.getCode().equals(code)) {
                return type;
            }
        }
        return null;
    }
}
