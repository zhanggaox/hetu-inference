package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

/**
 * 批量任务项文件类型
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Getter
public enum BatchItemType implements BaseEnum<Integer> {
    IMAGE(0, "图片"),
    VIDEO(1, "视频");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    BatchItemType(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    @JsonValue
    public Integer getCode() {
        return code;
    }

    @JsonCreator
    public static BatchItemType fromCode(int code) {
        for (BatchItemType type : values()) {
            if (type.getCode() == code) {
                return type;
            }
        }
        throw new IllegalArgumentException("未知的 BatchItemType 枚举代码: " + code);
    }

    public static BatchItemType valueOf(Integer code) {
        for (BatchItemType type : values()) {
            if (type.getCode().equals(code)) {
                return type;
            }
        }
        return null;
    }
}
