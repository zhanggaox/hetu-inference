package org.dromara.ai.listener;

import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.config.EngineProperties;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.ResultCallBackVo;
import org.dromara.ai.event.StaticAnalysisFinishEvent;
import org.dromara.ai.service.ICameraService;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * StaticAnalysisFinishEventListener
 *
 * @author zhanggaoxue
 * @since 2026-03-24  15:01:14
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StaticAnalysisFinishEventListener {

    private final ICameraService cameraService;
    private final EngineProperties engineProperties;

    @Async
    @EventListener(StaticAnalysisFinishEvent.class)
    public void handleImageNotificationEvent(StaticAnalysisFinishEvent event) {
        String cameraId = event.getCameraId();
        Long taskId = event.getTaskId();
        CameraVo cameraVo = cameraService.getCameraById(cameraId);
        ResultCallBackVo callBack = new ResultCallBackVo();
        HttpResponse response = null;
        try {
            if (StringUtils.isNotBlank(cameraVo.getCallbackUrl())) {
                // 组装回调数据
                callBack.setEngineId(engineProperties.getId());
                callBack.setCameraId(cameraVo.getCameraId());
                callBack.setHetuStaticAnalysisFinish(true);

                log.info("批处理任务结束，异步回调下游: cameraId = {}, taskId = {}, callBackUrl = {}", cameraVo.getCameraId(), taskId, cameraVo.getCallbackUrl());

                response = HttpUtil.createPost(cameraVo.getCallbackUrl()).body(JsonUtils.toJsonString(callBack)).timeout(-1).execute();
            }

        } catch (Exception e) {
            log.error("批处理任务结束，异步回调下游失败: cameraId = {}, taskId = {}", cameraVo.getCameraId(), taskId, e);
        }

    }
}
