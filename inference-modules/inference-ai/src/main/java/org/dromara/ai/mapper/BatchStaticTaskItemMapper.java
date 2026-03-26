package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.BatchStaticTaskItem;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

import java.util.List;

/**
 * 批量任务子项 Mapper
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface BatchStaticTaskItemMapper extends BaseMapperPlus<BatchStaticTaskItem, BatchStaticTaskItem> {

    default BatchStaticTaskItem selectByItemId(Long itemId) {
        return selectOne(Wrappers.<BatchStaticTaskItem>lambdaQuery().eq(BatchStaticTaskItem::getItemId, itemId));
    }

    default int insertBatch(List<BatchStaticTaskItem> items) {
        int count = 0;
        for (BatchStaticTaskItem item : items) {
            count += insert(item);
        }
        return count;
    }
}
