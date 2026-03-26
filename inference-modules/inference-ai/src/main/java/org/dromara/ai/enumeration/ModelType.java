package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

import java.util.Objects;

/**
 * 模型类型
 */
@Getter
public enum ModelType implements BaseEnum<Integer> {
    /**
     * 目标检测
     */
    DETECT(0, "目标检测", "detect"),

    /**
     * 语义分割
     */
    SEGMENT(1, "语义分割", "segment"),

    /**
     * 目标分类
     */
    CHANGE(2, "目标分类", "change");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;
    private final String value;

    ModelType(Integer code, String name, String value) {
        this.code = code;
        this.name = name;
        this.value = value;
    }

    public static ModelType valueOf(Integer code) {
        for (ModelType status : values()) {
            if (Objects.equals(status.getCode(), code)) {
                return status;
            }
        }
        throw new IllegalArgumentException("无效的状态码: " + code);
    }
}
