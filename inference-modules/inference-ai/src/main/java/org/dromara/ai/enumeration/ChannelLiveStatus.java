package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

import java.util.Objects;

/**
 * ChannelLiveStatus
 *
 * @author zhanggaoxue
 * @since 2025-10-23  14:46:33
 */
@Getter
public enum ChannelLiveStatus implements BaseEnum<Integer> {
    /**
     * 未直播
     */
    DISABLE(0, "未直播"),

    /**
     * 直播中
     */
    ENABLE(1, "直播中"),

    /**
     * 直播异常
     */
    ERROR(2, "直播异常");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    ChannelLiveStatus(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    public static ChannelLiveStatus valueOf(Integer code) {
        for (ChannelLiveStatus status : values()) {
            if (Objects.equals(status.getCode(), code)) {
                return status;
            }
        }
        throw new IllegalArgumentException("无效的状态码: " + code);
    }
}
