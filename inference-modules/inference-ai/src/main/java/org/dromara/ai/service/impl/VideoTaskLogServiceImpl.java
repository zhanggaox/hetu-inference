package org.dromara.ai.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.VideoTaskLog;
import org.dromara.ai.domain.bo.VideoTaskLogBo;
import org.dromara.ai.domain.vo.VideoTaskLogVo;
import org.dromara.ai.mapper.VideoTaskLogMapper;
import org.dromara.ai.service.IVideoTaskLogService;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 视频任务分析日志Service实现类
 *
 * @author zhanggaoxue
 * @since 2025-08-28
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VideoTaskLogServiceImpl implements IVideoTaskLogService {

    private final VideoTaskLogMapper videoTaskLogMapper;

    /**
     * 记录视频分析日志
     *
     * @param taskLog 视频任务日志
     * @return 是否成功
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Boolean saveVideoTaskLog(VideoTaskLog taskLog) {
        try {
            videoTaskLogMapper.insert(taskLog);
            log.debug("成功记录视频分析日志: cameraId={}, vTaskId={}", taskLog.getCameraId(), taskLog.getVTaskId());
            return true;
        } catch (Exception e) {
            log.error("记录视频分析日志失败: cameraId={}, vTaskId={}", taskLog.getCameraId(), taskLog.getVTaskId(), e);
            return false;
        }
    }

    @Override
    public TableDataInfo<VideoTaskLogVo> queryPageList(VideoTaskLogBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<VideoTaskLog> lqw = new  LambdaQueryWrapper<>();
        lqw.eq(bo.getLogId() != null, VideoTaskLog::getLogId, bo.getLogId());
        lqw.eq(bo.getCameraId() != null, VideoTaskLog::getCameraId, bo.getCameraId());
        lqw.orderByDesc(VideoTaskLog::getLogTime);
        Page<VideoTaskLogVo> result = videoTaskLogMapper.selectVoPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }

    @Override
    public VideoTaskLog getLogInfo(Long logId) {
        return videoTaskLogMapper.selectById(logId);
    }
}
