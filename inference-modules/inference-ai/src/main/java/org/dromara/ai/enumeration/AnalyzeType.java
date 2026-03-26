package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

/**
 * 场景分析类型
 */
@Getter
public enum AnalyzeType implements BaseEnum<Integer> {
    /**
     * 视频流接入
     */
    VIDEO_STREAM(0, "视频流"),

    /**
     * 图片接入
     */
    IMAGE(1, "图片"),

    /**
     * 静态媒体
     */
    MEDIA(2, "静态媒体");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    AnalyzeType(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    @JsonValue
    public Integer getCode() {
        return code;
    }

    @JsonCreator
    public static AnalyzeType fromCode(int code) {
        for (AnalyzeType type : values()) {
            if (type.getCode() == code) {
                return type;
            }
        }
        throw new IllegalArgumentException("未知的 AccessType 枚举代码: " + code);
    }

    public static AnalyzeType valueOf(Integer code) {
        for (AnalyzeType type : values()) {
            if (type.getCode().equals(code)) {
                return type;
            }
        }
        return null;
    }
}
