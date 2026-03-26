package org.dromara.ai.service;

import org.dromara.ai.domain.bo.BatchStaticAnalysisBo;
import org.dromara.ai.domain.vo.BatchStaticAnalysisVo;
import org.dromara.ai.enumeration.BatchTaskStatus;

/**
 * 批量静态分析服务
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
public interface IBatchStaticAnalysisService {

    /**
     * 创建批量任务
     */
    void createBatchTask(BatchStaticAnalysisBo bo);

    /**
     * 处理批量任务
     */
    void processBatchTask(Long batchTaskId);

    /**
     * 处理单个文件项
     */
    void processBatchItem(Long batchItemId);

    /**
     * 重试失败的任务
     */
    void retryFailedBatchTasks();

    /**
     * 更新任务明细状态
     */
    void updateBatchItemStatus(Long batchItemId, BatchTaskStatus status);

    /**
     * 校验并更新批量任务状态
     */
    void checkAndUpdateBatchTaskStatus(Long batchTaskId);
}
