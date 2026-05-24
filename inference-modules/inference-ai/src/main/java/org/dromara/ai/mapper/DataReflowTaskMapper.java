package org.dromara.ai.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.DataReflowTask;
import org.dromara.ai.domain.vo.DataReflowTaskVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * 数据回流任务Mapper接口
 *
 * @author zhanggaoxue
 * @since 2026-04-27
 */
@Mapper
public interface DataReflowTaskMapper extends BaseMapperPlus<DataReflowTask, DataReflowTaskVo> {
}
