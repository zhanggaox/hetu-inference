package org.dromara.ai.service;

import org.dromara.ai.domain.bo.BatchStaticAnalysisBo;
import org.dromara.ai.domain.bo.BatchStaticTaskBo;
import org.dromara.ai.domain.vo.BatchStaticAnalysisVo;
import org.dromara.ai.domain.vo.BatchStaticTaskItemVo;
import org.dromara.ai.domain.vo.BatchStaticTaskVo;
import org.dromara.ai.enumeration.BatchTaskStatus;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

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

    void createBatchTask(MultipartFile zipFile, BatchStaticAnalysisBo bo);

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

    /**
     * 查询批量任务列表
     *
     * @param bo        查询条件
     * @param pageQuery 分页参数
     * @return 任务列表
     */
    TableDataInfo<BatchStaticTaskVo> queryPageList(BatchStaticTaskBo bo, PageQuery pageQuery);

    /**
     * 查询批量任务详情
     *
     * @param batchTaskId 任务ID
     * @return 任务详情
     */
    BatchStaticTaskVo queryById(Long batchTaskId);

    /**
     * 查询任务子项列表
     *
     * @param batchTaskId 任务ID
     * @return 子项列表
     */
    List<BatchStaticTaskItemVo> queryItemList(Long batchTaskId);

    /**
     * 删除批量任务
     *
     * @param batchTaskId 任务ID
     * @return 是否成功
     */
    Boolean deleteById(Long batchTaskId);
}
