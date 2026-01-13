//package org.dromara.ai.domain.convert;
//
//import com.fasterxml.jackson.core.type.TypeReference;
//import com.fasterxml.jackson.databind.ObjectMapper;
//import org.dromara.ai.domain.Server;
//import org.dromara.ai.domain.bo.ServerBo;
//import org.dromara.ai.domain.vo.ServerVo;
//import org.dromara.common.core.utils.StringUtils;
//import org.dromara.common.json.utils.JsonUtils;
//import org.mapstruct.*;
//import org.mapstruct.factory.Mappers;
//
//import java.util.List;
//
///**
// * ServerConvert
// *
// * @author zhanggaoxue
// * @since 2025-09-11  10:16:56
// */
//@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.IGNORE)
//public interface ServerConvert {
//
//    @Mapping(target = "childList", expression = "java(convertChildList(entity.getChildList()))")
//    ServerVo toVo(Server entity);
//
//    @Mapping(target = "childList", expression = "java(convertChildListToJson(vo.getChildList()))")
//    Server toEntity(ServerBo vo);
//
//    default List<Long> convertChildList(String json) {
//        try {
//            return StringUtils.isNotBlank(json) ? new ObjectMapper().readValue(json, new TypeReference<List<Long>>() {
//            }) : null;
//        } catch (Exception e) {
//            throw new RuntimeException("JSON转换失败", e);
//        }
//    }
//
//    default String convertChildListToJson(List<Long> list) {
//        try {
//            return list != null && !list.isEmpty() ? new ObjectMapper().writeValueAsString(list) : null;
//        } catch (Exception e) {
//            throw new RuntimeException("对象转换JSON失败", e);
//        }
//    }
//}
