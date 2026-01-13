package org.dromara.ai.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.Channel;
import org.dromara.ai.enumeration.ChannelLiveStatus;

import java.io.Serial;
import java.io.Serializable;

/**
 * ChannelBo
 *
 * @author zhanggaoxue
 * @since 2025-10-23  09:21:30
 */
@Data
@AutoMapper(target = Channel.class, reverseConvertGenerate = false)
public class ChannelBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 通道ID
     */
    private Long channelId;

    /**
     * 通道编码
     */
    private String channelCode;

    /**
     * 通道名称
     */
    private String channelName;

    /**
     * 绑定的摄像头ID
     */
    private String cameraId;

    /**
     * 直播状态: 0-未直播,1-直播中,2-直播异常
     */
    private ChannelLiveStatus liveStatus;

    /**
     * 播放地址
     */
    private String playUrl;

    /**
     * 备注
     */
    private String remark;

}
