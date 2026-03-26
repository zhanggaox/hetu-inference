package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

/**
 * 样本类型
 */
@Getter
public enum SampleType implements BaseEnum<Integer> {
    /**
     * 正样本
     */
    POSITIVE(0, "正样本"),

    /**
     * 负样本
     */
    NEGATIVE(1, "负样本");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    SampleType(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    @JsonValue
    public Integer getCode() {
        return code;
    }

    @JsonCreator
    public static SampleType fromCode(int code) {
        for (SampleType type : values()) {
            if (type.getCode() == code) {
                return type;
            }
        }
        throw new IllegalArgumentException("未知的 SampleType 枚举代码: " + code);
    }

    public static SampleType valueOf(Integer code) {
        for (SampleType type : values()) {
            if (type.getCode().equals(code)) {
                return type;
            }
        }
        return null;
    }
}
