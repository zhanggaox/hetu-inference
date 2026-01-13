package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.Label;
import org.dromara.ai.domain.vo.LabelVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * 标签Mapper接口
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface LabelMapper extends BaseMapperPlus<Label, LabelVo> {

}
