package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

import java.util.Objects;

/**
 * VideoConfigMode
 *
 * @author zhanggaoxue
 * @since 2025-08-28  15:51:26
 */
@Getter
public enum VideoConfigMode implements BaseEnum<Integer> {

    /**
     * 轮巡
     */
    WHEEL_PATROL(0, "轮巡"),

    /**
     * 实时
     */
    REALTIME(1, "实时");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    VideoConfigMode(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    /**
     * 根据code获取枚举对象
     */
    @JsonCreator
    public static VideoConfigMode fromCode(Integer code) {
        for (VideoConfigMode type : values()) {
            if (Objects.equals(type.getCode(), code)) {
                return type;
            }
        }
        return null;
    }
}
