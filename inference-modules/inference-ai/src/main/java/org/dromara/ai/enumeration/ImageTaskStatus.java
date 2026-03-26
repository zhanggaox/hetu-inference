package org.dromara.ai.enumeration;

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
public enum ImageTaskStatus implements BaseEnum<Integer> {

    /**
     * 等待
     */
    PENDING(0, "等待"),

    /**
     * 分析中
     */
    PROCESSING(1, "分析中"),

    /**
     * 完成
     */
    COMPLETED(2, "完成"),

    /**
     * 失败
     */
    FAILED(3, "失败"),

    /**
     * 重试
     */
    RETRY(4, "重试");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    ImageTaskStatus(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    /**
     * 根据code获取枚举对象
     */
    @JsonCreator
    public static ImageTaskStatus fromCode(Integer code) {
        for (ImageTaskStatus type : values()) {
            if (Objects.equals(type.getCode(), code)) {
                return type;
            }
        }
        return null;
    }

}
