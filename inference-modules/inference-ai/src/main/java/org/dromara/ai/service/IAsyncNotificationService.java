package org.dromara.ai.service;


import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.VideoTaskLog;

/**
 * IAsyncNotificationService
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:20:31
 */
public interface IAsyncNotificationService {

    /**
     * 图片任务，异步通知下游
     */
    void notifyDownstream(ImageProcessingTask task);

    /**
     * 视频任务，异步通知下游
     */
    void notifyDownstream(VideoTaskLog task);

    /**
     * 批量静态分析任务，异步通知下游（统一使用图片任务回调逻辑）
     */
    void notifyDownstreamForBatchAnalysis(ImageProcessingTask task);
}
