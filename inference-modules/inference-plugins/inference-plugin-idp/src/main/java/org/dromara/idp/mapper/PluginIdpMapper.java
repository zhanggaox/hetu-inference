package org.dromara.idp.mapper;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.idp.domain.PluginIdp;
import org.dromara.idp.domain.vo.PluginIdpVo;
import org.dromara.idp.plugin.impl.IntrusionDetectionPlugin;

import java.util.List;
import java.util.stream.Collectors;

/**
 * PluginIdpMapper
 *
 * @author zhanggaoxue
 * @since 2025-11-25
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface PluginIdpMapper extends BaseMapperPlus<PluginIdp, PluginIdpVo> {

    @Override
    default <C, P extends IPage<C>> P selectVoPage(IPage<PluginIdp> page, Wrapper<PluginIdp> wrapper, Class<C> voClass) {
        // 根据条件分页查询实体对象列表
        List<PluginIdp> list = this.selectList(page, wrapper);
        // 创建一个新的VO对象分页列表，并设置分页信息
        IPage<PluginIdpVo> voPage = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        if (CollUtil.isEmpty(list)) {
            return (P) voPage;
        }
        voPage.setRecords(list.stream().map(m -> {
            PluginIdpVo vo = new PluginIdpVo();
            vo.setIdpId(m.getIdpId());
            vo.setCameraId(m.getCameraId());
            vo.setFenceInfo(JSONUtil.toList(m.getFenceInfo(), IntrusionDetectionPlugin.FencePoint.class));
            vo.setCreateTime(m.getCreateTime());
            vo.setUpdateTime(m.getUpdateTime());
            return vo;
        }).collect(Collectors.toList()));
        return (P) voPage;
    }
}
