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
public enum VllmDetectTaskSource implements BaseEnum<Integer> {

    /**
     * 手动
     */
    MANUAL(0, "手动"),

    /**
     * URL调用
     */
    URL(1, "URL调用");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    VllmDetectTaskSource(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    /**
     * 根据code获取枚举对象
     */
    @JsonCreator
    public static VllmDetectTaskSource fromCode(Integer code) {
        for (VllmDetectTaskSource type : values()) {
            if (Objects.equals(type.getCode(), code)) {
                return type;
            }
        }
        return null;
    }

}
