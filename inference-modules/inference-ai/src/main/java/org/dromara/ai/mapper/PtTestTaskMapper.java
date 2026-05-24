package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.PtTestTask;
import org.dromara.ai.domain.vo.PtTestTaskVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * PT测试任务Mapper接口
 *
 * @author zhanggaoxue
 * @since 2026-04-13
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface PtTestTaskMapper extends BaseMapperPlus<PtTestTask, PtTestTaskVo> {

}
