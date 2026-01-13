package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.Model;
import org.dromara.ai.domain.vo.ModelVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * 模型Mapper接口
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface ModelMapper extends BaseMapperPlus<Model, ModelVo> {

}
