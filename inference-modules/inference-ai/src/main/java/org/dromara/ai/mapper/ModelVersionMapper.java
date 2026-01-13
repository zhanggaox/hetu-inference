package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.ModelVersion;
import org.dromara.ai.domain.vo.ModelVersionVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * 模型版本Mapper接口
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface ModelVersionMapper extends BaseMapperPlus<ModelVersion, ModelVersionVo> {

}
