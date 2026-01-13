package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.Ability;
import org.dromara.ai.domain.vo.AbilityVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * AbilityMapper
 *
 * @author zhanggaoxue
 * @since 2025-09-02  17:28:34
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface AbilityMapper extends BaseMapperPlus<Ability, AbilityVo> {

}
