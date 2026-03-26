package org.dromara.ai.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.VideoProcessingTask;
import org.dromara.ai.domain.bo.CreateVideoFileProcessingBo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.VideoProcessingTaskVo;
import org.dromara.ai.mapper.VideoProcessingTaskMapper;
import org.dromara.ai.service.IAlgorithmService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IVideoProcessingTaskService;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * 视频处理任务服务实现类
 *
 * @author zhanggaoxue
 * @since 2025-08-28  17:05:56
 */
@Slf4j
@Service
public class VideoProcessingTaskServiceImpl implements IVideoProcessingTaskService {

    private final VideoProcessingTaskMapper baseMapper;
    private final IAlgorithmService algorithmService;
    private final ICameraService cameraService;

    @Lazy
    public VideoProcessingTaskServiceImpl(VideoProcessingTaskMapper baseMapper, IAlgorithmService algorithmService, ICameraService cameraService) {
        this.baseMapper = baseMapper;
        this.algorithmService = algorithmService;
        this.cameraService = cameraService;
    }

    /**
     * 创建视频处理任务
     *
     * @param cameraId 摄像头ID
     * @param modelId  模型ID
     * @return 视频处理任务
     */
    @Override
    public VideoProcessingTask createVideoProcessingTask(String cameraId, Long modelId) {

        VideoProcessingTask task = new VideoProcessingTask();
        task.setCameraId(cameraId);
        baseMapper.insert(task);
        log.info("成功创建视频处理任务: cameraId={}, modelId={}, taskId={}",
            cameraId, modelId, task.getVTaskId());
        return task;
    }

    /**
     * 根据摄像头ID和模型名称获取视频处理任务
     *
     * @param cameraId 摄像头ID
     * @return 视频处理任务
     */
    @Override
    public VideoProcessingTask getTaskByCameraId(String cameraId) {
        return baseMapper.selectOne(
            Wrappers.<VideoProcessingTask>lambdaQuery()
                .eq(VideoProcessingTask::getCameraId, cameraId)
                .last("limit 1")
        );
    }

    /**
     * 处理视频任务
     *
     * @param taskId 任务ID
     */
    @Override
    public void processTask(Long taskId) {
        VideoProcessingTask task = baseMapper.selectById(taskId);
        if (task != null) {
            CameraVo camera = cameraService.getCameraById(task.getCameraId());

            try {
                algorithmService.processVideoStream(task.getVTaskId(), task.getCameraId(), camera.getStreamUrl());
            } catch (Exception e) {
                log.error("处理视频流分析任务时发生异常: taskId={}", taskId, e);
                throw e;
            }
        } else {
            log.warn("视频任务不存在: taskId={}", taskId);
        }
    }

    /**
     * 根据摄像头ID获取所有任务
     *
     * @param cameraId 摄像头ID
     * @return 任务列表
     */
    @Override
    public VideoProcessingTask getTasksByCameraId(String cameraId) {
        return baseMapper.selectOne(
            Wrappers.<VideoProcessingTask>lambdaQuery()
                .eq(VideoProcessingTask::getCameraId, cameraId)
                .orderByDesc(VideoProcessingTask::getCreateTime)
                .last("limit 1")
        );
    }

    @Override
    public VideoProcessingTaskVo getTaskById(Long taskId) {
        return baseMapper.selectVoById(taskId);
    }

    @Override
    public void deleteTasksByCameraId(String cameraId, Long taskId) {
        baseMapper.selectList(Wrappers.<VideoProcessingTask>lambdaQuery().ne(Objects.nonNull(taskId), VideoProcessingTask::getVTaskId, taskId).eq(VideoProcessingTask::getCameraId, cameraId)).forEach(task -> {
            algorithmService.stopProcessVideo(task.getVTaskId());
            baseMapper.deleteById(task);
        });
    }

    @Override
    public void deleteTasksById(Long taskId) {
        baseMapper.deleteById(taskId);
    }

    @Override
    public VideoProcessingTask createVideoFileProcessingTask(CreateVideoFileProcessingBo bo) {

        VideoProcessingTask task = new VideoProcessingTask();
        task.setCameraId(bo.getCameraId());
        task.setFileUrl(bo.getFileUrl());
        task.setBatchTaskItemId(bo.getBatchTaskItemId());
        baseMapper.insert(task);


        algorithmService.processVideoFile(task.getVTaskId(), task.getCameraId(), task.getFileUrl(), bo.getBatchTaskItemId());

        return task;
    }
}
