package org.dromara.ai.service;

import org.dromara.ai.domain.VideoTaskLog;

/**
 * 视频任务分析日志Service接口
 *
 * @author zhanggaoxue
 * @since 2025-08-28
 */
public interface IVideoTaskLogService {

    /**
     * 记录视频分析日志
     *
     * @param taskLog 视频任务日志
     * @return 是否成功
     */
    Boolean saveVideoTaskLog(VideoTaskLog taskLog);
}
