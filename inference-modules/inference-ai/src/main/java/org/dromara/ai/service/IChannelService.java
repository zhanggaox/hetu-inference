package org.dromara.ai.service;

import org.dromara.ai.domain.bo.ChannelConfigBo;
import org.dromara.ai.domain.vo.ChannelConfigVo;
import org.dromara.ai.domain.vo.ChannelVo;
import org.dromara.ai.domain.vo.QueryChannelsVo;

import java.util.List;

/**
 * 直播通道服务接口
 *
 * @since 2025-10-23  09:25:52
 */
public interface IChannelService {

    /**
     * 根据摄像头ID获取通道信息
     *
     * @param cameraId 摄像头ID
     * @return 通道信息
     */
    ChannelVo getChannelByCameraId(String cameraId);

    /**
     * 检查摄像头是否绑定了通道
     *
     * @param cameraId 摄像头ID
     * @return 是否绑定通道
     */
    boolean isCameraBoundToChannel(String cameraId);

    /**
     * 启动摄像头推流
     *
     * @param cameraId 摄像头ID
     * @return 推流是否成功启动
     */
    boolean startStreaming(String cameraId);

    /**
     * 停止摄像头推流
     *
     * @param cameraId 摄像头ID
     */
    void stopStreaming(String cameraId);

    /**
     * 查询所有通道信息
     */
    List<QueryChannelsVo> selectChannelList();

    /**
     * 配置通道
     */
    ChannelConfigVo channelConfig(ChannelConfigBo bo);

    /**
     * 取消通道配置
     */
    void channelCancel(Long channelId);
}
