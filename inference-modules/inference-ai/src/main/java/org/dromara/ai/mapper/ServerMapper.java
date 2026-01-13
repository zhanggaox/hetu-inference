package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.Server;
import org.dromara.ai.domain.vo.ServerVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * 服务Mapper接口
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface ServerMapper extends BaseMapperPlus<Server, ServerVo> {

}
