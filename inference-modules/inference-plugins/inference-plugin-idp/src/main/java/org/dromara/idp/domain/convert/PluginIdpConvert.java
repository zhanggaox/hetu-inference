//package org.dromara.idp.domain.convert;
//
//import org.dromara.common.json.utils.JsonUtils;
//import org.dromara.idp.domain.PluginIdp;
//import org.dromara.idp.domain.bo.PluginIdpBo;
//import org.dromara.idp.domain.vo.PluginIdpVo;
//import org.dromara.idp.plugin.impl.IntrusionDetectionPlugin;
//import org.mapstruct.Mapper;
//import org.mapstruct.Mapping;
//import org.mapstruct.MappingConstants;
//import org.mapstruct.ReportingPolicy;
//
//import java.util.List;
//
///**
// * PluginIdp转换类
// *
// * @author zhanggaoxue
// * @since 2025-11-25
// */
//@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.IGNORE)
//public interface PluginIdpConvert {
//
//    /**
//     * 将PluginIdp实体转换为PluginIdpVo
//     *
//     * @param pluginIdp PluginIdp实体
//     * @return PluginIdpVo对象
//     */
//    @Mapping(target = "fenceInfo", expression = "java(jsonToFencePointList(pluginIdp.getFenceInfo()))")
//    PluginIdpVo convertToVo(PluginIdp pluginIdp);
//
//    /**
//     * 将PluginIdpBo转换为PluginIdp实体
//     *
//     * @param bo PluginIdpBo对象
//     * @return PluginIdp实体
//     */
//    @Mapping(target = "fenceInfo", expression = "java(fencePointListToJson(bo.getFenceInfo()))")
//    PluginIdp convertToEntity(PluginIdpBo bo);
//
//
//    /**
//     * 将JSON字符串转换为FencePoint列表
//     *
//     * @param fenceInfo JSON格式的围栏信息
//     * @return FencePoint列表
//     */
//    default List<IntrusionDetectionPlugin.FencePoint> jsonToFencePointList(String fenceInfo) {
//        if (fenceInfo == null) {
//            return null;
//        }
//        return JsonUtils.parseArray(fenceInfo, IntrusionDetectionPlugin.FencePoint.class);
//    }
//
//    /**
//     * 将FencePoint列表转换为JSON字符串
//     *
//     * @param fenceInfo FencePoint列表
//     * @return JSON格式的围栏信息
//     */
//    default String fencePointListToJson(List<IntrusionDetectionPlugin.FencePoint> fenceInfo) {
//        if (fenceInfo == null) {
//            return null;
//        }
//        return JsonUtils.toJsonString(fenceInfo);
//    }
//}
