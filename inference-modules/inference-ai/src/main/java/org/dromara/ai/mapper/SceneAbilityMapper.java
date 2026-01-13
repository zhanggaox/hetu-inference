package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.SceneAbility;
import org.dromara.ai.domain.vo.SceneAbilityVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * 场景-能力关联Mapper接口
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface SceneAbilityMapper extends BaseMapperPlus<SceneAbility, SceneAbilityVo> {

}
