package org.dromara.ai.domain.vo;

import lombok.Builder;
import lombok.Data;
import org.dromara.common.m7s.dto.PlayStreamInfo;

import java.util.List;

/**
 * ChannelConfigVo
 *
 * @author zhanggaoxue
 * @since 2025-10-23  11:14:22
 */
@Data
@Builder
public class ChannelConfigVo {

    private Long channelId;

    private List<PlayStreamInfo> playList;
}
