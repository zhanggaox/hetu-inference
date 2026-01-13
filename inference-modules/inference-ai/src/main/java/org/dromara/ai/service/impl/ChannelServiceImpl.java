package org.dromara.ai.service.impl;

import cn.hutool.core.lang.Assert;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.Channel;
import org.dromara.ai.domain.VideoProcessingTask;
import org.dromara.ai.domain.bo.ChannelConfigBo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.ChannelConfigVo;
import org.dromara.ai.domain.vo.ChannelVo;
import org.dromara.ai.domain.vo.QueryChannelsVo;
import org.dromara.ai.enumeration.CameraStatus;
import org.dromara.ai.enumeration.ChannelLiveStatus;
import org.dromara.ai.event.VideoTaskPushEvent;
import org.dromara.ai.mapper.ChannelMapper;
import org.dromara.ai.service.IAlgorithmService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IChannelService;
import org.dromara.ai.service.IVideoProcessingTaskService;
import org.dromara.ai.util.StrToListUtils;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.m7s.dto.PlayStreamInfo;
import org.dromara.common.m7s.service.M7sStreamService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 直播通道服务实现类
 *
 * @author zhanggaoxue
 * @since 2025-10-23  09:29:12
 */
@Service
@RequiredArgsConstructor
public class ChannelServiceImpl implements IChannelService {

    private final ChannelMapper baseMapper;
    private final M7sStreamService m7sStreamService;
    private final ICameraService cameraService;
    private final IVideoProcessingTaskService videoProcessingTaskService;
    private final ApplicationEventPublisher publisher;

    @Override
    public ChannelVo getChannelByCameraId(String cameraId) {
        return baseMapper.selectByCameraId(cameraId);
    }

    @Override
    public boolean isCameraBoundToChannel(String cameraId) {
        ChannelVo channel = getChannelByCameraId(cameraId);
        return channel != null;
    }

    @Override
    public boolean startStreaming(String cameraId) {
        ChannelVo channel = getChannelByCameraId(cameraId);
        if (channel == null) {
            return false; // 摄像头未绑定通道，不启用推流
        }

        List<PlayStreamInfo> playStreamUrlList = m7sStreamService.getPlayStreamUrlList("video/" + cameraId);

        // 更新通道状态为推流中
        int rows = baseMapper.update(null,
            Wrappers.<Channel>lambdaUpdate()
                .eq(Channel::getCameraId, cameraId)
                .set(Channel::getLiveStatus, ChannelLiveStatus.ENABLE)
                .set(!playStreamUrlList.isEmpty(), Channel::getPlayUrl, JsonUtils.toJsonString(playStreamUrlList)));

        return rows > 0;
    }

    @Override
    public void stopStreaming(String cameraId) {
        ChannelVo channel = getChannelByCameraId(cameraId);
        if (channel != null) {
            // 更新通道状态为未推流
            baseMapper.update(null,
                Wrappers.<Channel>lambdaUpdate()
                    .eq(Channel::getCameraId, cameraId)
                    .set(Channel::getLiveStatus, ChannelLiveStatus.DISABLE)
                    .set(Channel::getPlayUrl, null));
        }
    }

    @Override
    public List<QueryChannelsVo> selectChannelList() {
        return baseMapper.selectVoList().stream().map(channel -> QueryChannelsVo.builder()
            .channelId(channel.getChannelId())
            .channelName(channel.getChannelName())
            .cameraId(channel.getCameraId() == null ? "" : channel.getCameraId())
            .enable(channel.getLiveStatus().equals(ChannelLiveStatus.ENABLE))
            .playList(channel.getPlayUrl() != null ? JsonUtils.parseArray(channel.getPlayUrl(), PlayStreamInfo.class) : new ArrayList<>())
            .build()).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ChannelConfigVo channelConfig(ChannelConfigBo bo) {

        Channel entity = baseMapper.selectById(bo.getChannelId());
        Assert.notNull(entity, "通道不存在");

        CameraVo camera = cameraService.getCameraById(bo.getCameraId());
        Assert.notNull(camera, "摄像头不存在");

        // 根据通道id及摄像头id查找是否存在绑定，存在则解除
        ChannelVo channelVo = baseMapper.selectByCameraId(bo.getCameraId());
        if (channelVo != null) {
            channelCancel(channelVo.getChannelId());
        }

        entity.setCameraId(bo.getCameraId());
        List<PlayStreamInfo> playStreamUrlList = m7sStreamService.getPlayStreamUrlList("video/" + bo.getCameraId());
        if (!playStreamUrlList.isEmpty()) {
            entity.setPlayUrl(JsonUtils.toJsonString(playStreamUrlList));
        }

        if (camera.getCameraStatus().equals(CameraStatus.RUNNING)) {
            entity.setLiveStatus(ChannelLiveStatus.ENABLE);
            // 获取摄像头正在执行的任务
            VideoProcessingTask vTask = videoProcessingTaskService.getTaskByCameraId(camera.getCameraId());
            // 事务事件，开启摄像头推流
            if (Objects.nonNull(vTask)) {
                SpringUtils.context().publishEvent(new VideoTaskPushEvent(true, vTask.getVTaskId(), camera.getCameraId()));
            }
        }

        baseMapper.updateById(entity);

        return ChannelConfigVo.builder()
            .channelId(entity.getChannelId())
            .playList(playStreamUrlList)
            .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void channelCancel(Long channelId) {
        ChannelVo channelVo = baseMapper.selectVoById(channelId);
        Assert.notNull(channelVo, "通道不存在");
        CameraVo camera = cameraService.getCameraById(channelVo.getCameraId());
        if (Objects.nonNull(camera) && camera.getCameraStatus().equals(CameraStatus.RUNNING)) {
            // 获取摄像头正在执行任务
            VideoProcessingTask vTask = videoProcessingTaskService.getTaskByCameraId(camera.getCameraId());
            // 停止摄像头推流
            if (Objects.nonNull(vTask)) {
                SpringUtils.context().publishEvent(new VideoTaskPushEvent(false, vTask.getVTaskId(), camera.getCameraId()));
            }
        }

        baseMapper.update(null,
            Wrappers.<Channel>lambdaUpdate()
                .set(Channel::getCameraId, null)
                .set(Channel::getLiveStatus, ChannelLiveStatus.DISABLE)
                .set(Channel::getPlayUrl, null)
                .eq(Channel::getChannelId, channelId));
    }
}
