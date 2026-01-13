package org.dromara.common.m7s.service;

import org.dromara.common.m7s.dto.PlayStreamInfo;
import org.dromara.common.m7s.dto.StreamInfoResponse;
import org.dromara.common.m7s.dto.StreamListResponse;

import java.util.List;

/**
 * M7sStreamService
 *
 * @author zhanggaoxue
 * @since 2025-10-14  15:52:14
 */
public interface M7sStreamService {
    String getPushStreamUrl(String channel);

    List<PlayStreamInfo> getPlayStreamUrlList(String channel);

    StreamListResponse getStreamList();

    StreamInfoResponse getStreamInfo(String streamPath);

    boolean stopStream(String streamPath);

    boolean pauseStream(String streamPath);

    boolean resumeStream(String streamPath);

    boolean seekStream(String streamPath, long timeStamp);

    boolean setSpeed(String streamPath, double speed);

    String getLivePrefix(String type, boolean isPublic);
}
