package org.dromara.ai.domain.convert;

import org.dromara.ai.domain.Camera;
import org.dromara.ai.domain.CameraCondition;
import org.dromara.ai.domain.bo.CameraBo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;

/**
 * CameraConvert
 *
 * @author zhanggaoxue
 * @since 2025-09-14  11:10:52
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface CameraConvert {

    @Mapping(target = "condition", expression = "java(convertCameraCondition(cameraEntity.getCondition()))")
    CameraVo toCameraVo(Camera cameraEntity);

    default CameraCondition convertCameraCondition(String json) {
        try {
            return StringUtils.isNotBlank(json) ? JsonUtils.parseObject(json, CameraCondition.class) : null;
        } catch (Exception e) {
            throw new RuntimeException("JSON转换失败", e);
        }
    }

    @Mapping(target = "condition", expression = "java(convertCameraConditionToJson(cameraBo.getCondition()))")
    Camera toCameraEntity(CameraBo cameraBo);

    default String convertCameraConditionToJson(CameraCondition condition) {
        try {
            return condition != null ? JsonUtils.toJsonString(condition) : null;
        } catch (Exception e) {
            throw new RuntimeException("对象转换JSON失败", e);
        }
    }
}
