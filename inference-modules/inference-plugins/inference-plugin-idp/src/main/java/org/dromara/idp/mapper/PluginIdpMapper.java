package org.dromara.idp.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.idp.domain.PluginIdp;
import org.dromara.idp.domain.vo.PluginIdpVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

import java.util.List;

/**
 * PluginIdpMapper
 *
 * @author zhanggaoxue
 * @since 2025-11-25
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface PluginIdpMapper extends BaseMapperPlus<PluginIdp, PluginIdpVo> {
}