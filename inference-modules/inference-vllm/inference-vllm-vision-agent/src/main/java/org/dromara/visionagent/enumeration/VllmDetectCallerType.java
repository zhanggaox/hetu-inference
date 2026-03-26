package org.dromara.visionagent.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

import java.util.Objects;

/**
 * 检测类型
 *
 * @author zhanggaoxue
 * @since 2025-08-21  09:35:21
 */
@Getter
public enum VllmDetectCallerType implements BaseEnum<Integer> {

    /**
     * 内部平台
     */
    PLATFORM(0, "内部平台"),

    /**
     * 外部
     */
    EXTERNAL(1, "外部");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    VllmDetectCallerType(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    /**
     * 根据code获取枚举对象
     */
    @JsonCreator
    public static VllmDetectCallerType fromCode(Integer code) {
        for (VllmDetectCallerType type : values()) {
            if (Objects.equals(type.getCode(), code)) {
                return type;
            }
        }
        return null;
    }

}
