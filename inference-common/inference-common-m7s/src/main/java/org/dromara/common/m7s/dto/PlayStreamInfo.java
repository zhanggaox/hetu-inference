package org.dromara.common.m7s.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * PlayStreamInfo
 *
 * @author zhanggaoxue
 * @since 2025-10-23  11:03:10
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PlayStreamInfo {

    /**
     * 播放协议名称
     */
    private String protocolName;

    /**
     * 播放地址
     */
    private String playUrl;
}
