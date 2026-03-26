package org.dromara.ai.service;


import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.bo.CreateImageProcessingBo;
import org.dromara.ai.domain.bo.ImageProcessingBo;
import org.dromara.ai.domain.bo.TaskInfoBo;
import org.dromara.ai.domain.vo.ImageProcessingTaskVo;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;

import java.util.List;

/**
 * ITaskProcessingService
 *
 * @author zhanggaoxue
 * @since 2025-08-19  10:59:24
 */
public interface IImageProcessingTaskService {
    /**
     * 创建处理任务
     */
    void createTask(CreateImageProcessingBo request);

    /**
     * 创建图片对比处理任务
     */
    void createComparisonTask(CreateImageProcessingBo request);

    /**
     * 处理任务
     */
    void processTask(Long taskId);

    /**
     * 重试失败任务
     */
    void retryFailedTasks();

    /**
     * 获取任务状态
     */
    ImageProcessingTaskVo getTask(TaskInfoBo bo);

    /**
     * 获取待处理的任务列表
     */
    List<ImageProcessingTask> findPendingTasks(List<String> enabledCameraIds, int size);

    /**
     * 根据任务ID获取任务信息
     */
    ImageProcessingTask getTaskById(Long taskId);

    TableDataInfo<ImageProcessingTask> queryPageList(ImageProcessingBo bo, PageQuery pageQuery);
}
