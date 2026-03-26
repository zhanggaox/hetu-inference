package org.dromara.visionagent.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.visionagent.domain.VllmDetectTask;
import org.dromara.visionagent.domain.vo.VllmDetectTaskVo;

/**
 * VllmDetectTaskMapper
 *
 * @author zhanggaoxue
 * @since 2026-02-26  16:29:58
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface VllmDetectTaskMapper extends BaseMapperPlus<VllmDetectTask, VllmDetectTaskVo> {
}
