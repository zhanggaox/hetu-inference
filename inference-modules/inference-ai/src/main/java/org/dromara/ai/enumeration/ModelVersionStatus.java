package org.dromara.ai.enumeration;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import org.dromara.common.core.enums.BaseEnum;

import java.util.Objects;

/**
 * 模型版本状态枚举
 */
@Getter
public enum ModelVersionStatus implements BaseEnum<Integer> {
    /**
     * 未部署
     */
    NOT_DEPLOYED(0, "未部署"),

    /**
     * 已部署
     */
    DEPLOYED(1, "已部署");

    @EnumValue
    @JsonValue
    private final Integer code;
    private final String name;

    ModelVersionStatus(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    public static ModelVersionStatus valueOf(Integer code) {
        for (ModelVersionStatus status : values()) {
            if (Objects.equals(status.getCode(), code)) {
                return status;
            }
        }
        throw new IllegalArgumentException("无效的状态码: " + code);
    }

    public boolean isDeployed() {
        return this == DEPLOYED;
    }
}
