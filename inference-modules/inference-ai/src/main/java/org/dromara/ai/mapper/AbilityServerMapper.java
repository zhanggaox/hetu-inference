package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.AbilityServer;
import org.dromara.ai.domain.vo.AbilityServerVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * 能力-服务关联Mapper接口
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface AbilityServerMapper extends BaseMapperPlus<AbilityServer, AbilityServerVo> {

}
