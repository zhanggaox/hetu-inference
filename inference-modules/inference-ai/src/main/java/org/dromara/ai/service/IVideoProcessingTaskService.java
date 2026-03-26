package org.dromara.ai.service;

import cn.hutool.crypto.digest.MD5;
import org.dromara.ai.domain.VideoProcessingTask;
import org.dromara.ai.domain.bo.CreateVideoFileProcessingBo;
import org.dromara.ai.domain.vo.VideoProcessingTaskVo;

import java.util.List;

/**
 * IVideoProcessingTaskService
 *
 * @author zhanggaoxue
 * @since 2025-08-28  17:05:56
 */
public interface IVideoProcessingTaskService {

    /**
     * 创建视频处理任务
     *
     * @param cameraId 摄像头ID
     * @param modelId  模型ID
     * @return 视频处理任务
     */
    VideoProcessingTask createVideoProcessingTask(String cameraId, Long modelId);

    /**
     * 根据摄像头ID和模型ID获取视频处理任务
     *
     * @param cameraId 摄像头ID
     * @return 视频处理任务
     */
    VideoProcessingTask getTaskByCameraId(String cameraId);

    /**
     * 处理视频任务
     *
     * @param taskId  任务ID
     */
    void processTask(Long taskId);

    /**
     * 根据摄像头ID获取所有任务
     *
     * @param cameraId 摄像头ID
     * @return 任务列表
     */
    VideoProcessingTask getTasksByCameraId(String cameraId);

    /**
     * 根据任务ID，获取任务
     */
    VideoProcessingTaskVo getTaskById(Long taskId);

    /**
     * 根据摄像头ID，删除所有任务
     */
    void deleteTasksByCameraId(String cameraId, Long taskId);

    /**
     * 根据ID，删除任务
     */
    void deleteTasksById(Long taskId);


    /**
     * 创建视频文件处理任务
     *
     * @param bo 视频处理任务参数
     * @return 视频处理任务
     */
    VideoProcessingTask createVideoFileProcessingTask(CreateVideoFileProcessingBo bo);

}
