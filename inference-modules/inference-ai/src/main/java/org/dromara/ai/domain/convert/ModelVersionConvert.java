//package org.dromara.ai.domain.convert;
//
////import org.dromara.ai.domain.ModelVersionCondition;
//import org.dromara.ai.domain.ModelVersion;
//import org.dromara.ai.domain.bo.ModelVersionBo;
//import org.dromara.ai.domain.vo.ModelVersionVo;
//import org.dromara.common.core.utils.StringUtils;
//import org.dromara.common.json.utils.JsonUtils;
//import org.mapstruct.Mapper;
//import org.mapstruct.Mapping;
//import org.mapstruct.MappingConstants;
//import org.mapstruct.ReportingPolicy;
//
///**
// * ModelVersionConvert
// *
// * @author zhanggaoxue
// * @since 2025-09-14  11:10:52
// */
//@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.IGNORE)
//public interface ModelVersionConvert {
//
//    @Mapping(target = "condition", expression = "java(convertModelVersionCondition(entity.getCondition()))")
//    ModelVersionVo toModelVersionVo(ModelVersion entity);
//
//    @Mapping(target = "condition", expression = "java(convertModelVersionConditionToJson(bo.getCondition()))")
//    ModelVersion toModelVersionEntity(ModelVersionBo bo);
//
//    default ModelVersionCondition convertModelVersionCondition(String json) {
//        try {
//            return StringUtils.isNotBlank(json) ? JsonUtils.parseObject(json, ModelVersionCondition.class) : null;
//        } catch (Exception e) {
//            throw new RuntimeException("JSON转换失败", e);
//        }
//    }
//
//    default String convertModelVersionConditionToJson(ModelVersionCondition condition) {
//        try {
//            return condition != null ? JsonUtils.toJsonString(condition) : null;
//        } catch (Exception e) {
//            throw new RuntimeException("对象转换JSON失败", e);
//        }
//    }
//}
