package org.dromara.ai.domain.vo;

import lombok.Builder;
import lombok.Data;
import org.dromara.common.m7s.dto.PlayStreamInfo;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 设备绑定的能力集
 *
 * @author zhanggaoxue
 * @since 2025-07-11  14:17:14
 */
@Data
@Builder
public class QueryChannelsVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 通道ID
     */
    private Long channelId;

    /**
     * 是否启用
     */
    private boolean enable;

    /**
     * 通道名称
     */
    private String channelName;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 播放地址列表
     */
    private List<PlayStreamInfo> playList;
}

