package org.dromara.ai.service;

import org.dromara.ai.domain.VideoTaskLog;
import org.dromara.ai.domain.bo.VideoTaskLogBo;
import org.dromara.ai.domain.vo.VideoTaskLogVo;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;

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

    TableDataInfo<VideoTaskLogVo> queryPageList(VideoTaskLogBo bo, PageQuery pageQuery);

    VideoTaskLog getLogInfo(Long logId);
}
