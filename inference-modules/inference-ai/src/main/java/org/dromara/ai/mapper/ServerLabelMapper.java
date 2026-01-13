package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.ServerLabel;
import org.dromara.ai.domain.vo.ServerLabelVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * 服务-标签关联Mapper接口
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface ServerLabelMapper extends BaseMapperPlus<ServerLabel, ServerLabelVo> {

}
