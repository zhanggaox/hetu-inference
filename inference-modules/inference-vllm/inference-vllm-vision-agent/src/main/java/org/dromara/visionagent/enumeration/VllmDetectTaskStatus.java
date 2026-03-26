package org.dromara.visionagent.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

import java.util.Objects;

/**
 * 任务状态
 *
 * @author zhanggaoxue
 * @since 2025-08-21  09:35:21
 */
@Getter
public enum VllmDetectTaskStatus implements BaseEnum<Integer> {

    /**
     * 待分析
     */
    WAIT(0, "待分析"),

    /**
     * 分析中
     */
    RUNNING(1, "分析中"),

    /**
     * 停止
     */
    STOPPED(2, "停止"),

    /**
     * 完成
     */
    COMPLETED(3, "完成"),

    /**
     * 错误
     */
    ERROR(4, "错误");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    VllmDetectTaskStatus(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    /**
     * 根据code获取枚举对象
     */
    @JsonCreator
    public static VllmDetectTaskStatus fromCode(Integer code) {
        for (VllmDetectTaskStatus type : values()) {
            if (Objects.equals(type.getCode(), code)) {
                return type;
            }
        }
        return null;
    }

}
