package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import org.dromara.ai.enumeration.ChannelLiveStatus;

import java.io.Serial;
import java.io.Serializable;

/**
 * Channel
 *
 * @author zhanggaoxue
 * @since 2025-10-23  09:20:10
 */
@Data
@TableName("ai_channel")
public class Channel implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 通道ID
     */
    @TableId(value = "channel_id", type = IdType.ASSIGN_ID)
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
