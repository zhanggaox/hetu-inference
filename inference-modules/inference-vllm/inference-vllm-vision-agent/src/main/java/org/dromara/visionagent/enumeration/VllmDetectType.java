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
public enum VllmDetectType implements BaseEnum<Integer> {

    /**
     * 图片
     */
    IMAGE(0, "图片检测"),

    /**
     * 视频
     */
    VIDEO(1, "视频检测");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    VllmDetectType(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    /**
     * 根据code获取枚举对象
     */
    @JsonCreator
    public static VllmDetectType fromCode(Integer code) {
        for (VllmDetectType type : values()) {
            if (Objects.equals(type.getCode(), code)) {
                return type;
            }
        }
        return null;
    }

}
