package org.dromara.visionagent.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.visionagent.domain.VllmDetectTaskLine;
import org.dromara.visionagent.domain.vo.VllmDetectTaskLineVo;

/**
 * VllmDetectTaskLineMapper
 *
 * @author zhanggaoxue
 * @since 2026-02-26  16:30:07
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface VllmDetectTaskLineMapper extends BaseMapperPlus<VllmDetectTaskLine, VllmDetectTaskLineVo> {
}
