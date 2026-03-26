package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.BatchStaticTask;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * 批量静态分析任务 Mapper
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface BatchStaticTaskMapper extends BaseMapperPlus<BatchStaticTask, BatchStaticTask> {

    default BatchStaticTask selectByBatchTaskId(Long batchTaskId) {
        return selectOne(Wrappers.<BatchStaticTask>lambdaQuery().eq(BatchStaticTask::getBatchTaskId, batchTaskId));
    }
}
