package org.dromara.ai.listener;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.event.VideoTaskPushEvent;
import org.dromara.ai.service.IAlgorithmService;
import org.dromara.ai.service.IChannelService;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * VideoTaskPushEventListener
 *
 * @author zhanggaoxue
 * @since 2025-10-23  14:26:02
 */
@Component
@RequiredArgsConstructor
public class VideoTaskPushEventListener {

    private final IAlgorithmService algorithmService;
    private final IChannelService channelService;

    @Async
    @TransactionalEventListener(VideoTaskPushEvent.class)
    public void onEvent(VideoTaskPushEvent event) {
        algorithmService.changePushByTask(event.getTaskId(), event.getIsPush());

        if (event.getIsPush()) {
            channelService.startStreaming(event.getCameraId());
        } else {
            channelService.stopStreaming(event.getCameraId());
        }
    }
}
