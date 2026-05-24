package org.dromara.visionagent.service;

import org.dromara.visionagent.domain.VllmDetectTask;
import org.dromara.visionagent.domain.bo.VllmCallbackMessage;

/**
 * VLLM异步通知服务接口
 *
 * @author zhanggaoxue
 * @since 2026-04-20
 */
public interface IVllmAsyncNotificationService {

    /**
     * VLLM检测任务完成后，异步通知下游（旧接口，保留兼容）
     *
     * @param task 检测任务
     */
    void notifyDownstream(VllmDetectTask task);

    /**
     * 单张图片/帧检测结果回调（通过Redis MQ串行处理）
     *
     * @param message 回调消息
     */
    void notifySingleResult(VllmCallbackMessage message);
}
