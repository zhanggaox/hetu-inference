package org.dromara.visionagent.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.service.OssService;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.visionagent.domain.VllmDetectTask;
import org.dromara.visionagent.domain.VllmDetectTaskLine;
import org.dromara.visionagent.domain.bo.VllmCallbackMessage;
import org.dromara.visionagent.domain.vo.VllmCallbackVo;
import org.dromara.visionagent.enumeration.VllmDetectTaskStatus;
import org.dromara.visionagent.mapper.VllmDetectTaskLineMapper;
import org.dromara.visionagent.mapper.VllmDetectTaskMapper;
import org.dromara.visionagent.service.IVllmAsyncNotificationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * VLLM异步通知服务实现类
 *
 * @author zhanggaoxue
 * @since 2026-04-20
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VllmAsyncNotificationServiceImpl implements IVllmAsyncNotificationService {

    private final VllmDetectTaskMapper vllmDetectTaskMapper;
    private final VllmDetectTaskLineMapper vllmDetectTaskLineMapper;
    private final OssService ossService;

    @Value("${public-network.minio}")
    private String minioHost;

    /**
     * Redis MQ 队列名称
     */
    private static final String CALLBACK_QUEUE_KEY = "vllm:callback:queue";

    @Async
    @Override
    public void notifyDownstream(VllmDetectTask task) {
        VllmCallbackVo callback = new VllmCallbackVo();
        HttpResponse response = null;
        try {
            // 查询任务明细
            List<VllmDetectTaskLine> taskLines = vllmDetectTaskLineMapper.selectList(
                Wrappers.<VllmDetectTaskLine>lambdaQuery()
                    .eq(VllmDetectTaskLine::getTaskId, task.getTaskId())
            );

            // 组装回调数据
            callback.setTaskId(task.getTaskId());
            callback.setBusinessId(task.getBusinessId());
            callback.setPrompt(task.getPrompt());
            callback.setCallerId(task.getCallerId());
            callback.setTotalCount(task.getTotalCount());
            callback.setCompletedCount(task.getCompletedCount());
            callback.setErrorCount(task.getErrorCount());
            callback.setTaskStatus(task.getTaskStatus().name());
            callback.setCompleteTime(task.getCompleteTime() != null ? task.getCompleteTime().toString() : null);
            callback.setExt1(task.getExt1());
            callback.setExt2(task.getExt2());

            // 组装检测结果明细
            if (CollUtil.isNotEmpty(taskLines)) {
                List<VllmCallbackVo.DetectionDetail> details = taskLines.stream().map(line -> {
                    VllmCallbackVo.DetectionDetail detail = new VllmCallbackVo.DetectionDetail();
                    detail.setTaskLineId(line.getTaskLineId());
                    detail.setOriginalImageUrl(line.getOriginalImageUrl());

                    // 如果有处理后的图片URL，替换为minioHost
                    if (line.getProcessedImageOssId() != null) {
                        String fileUrl = ossService.selectUrlByIds(line.getProcessedImageOssId().toString());
                        // 将URL中的IP:端口部分替换为minioHost
                        if (fileUrl != null && minioHost != null && !minioHost.isEmpty()) {
                            // 匹配协议后的主机部分（包括IP和端口），例如：http://192.168.1.223:9000/ -> http://minioHost/
                            fileUrl = fileUrl.replaceFirst("(https?://)[^/]+", "$1" + minioHost);
                        }
                        detail.setProcessedImageUrl(fileUrl);
                    }

                    detail.setDetectionCount(line.getDetectionCount());
                    detail.setProcessingTime(line.getProcessingTime());
                    detail.setLineStatus(line.getLineStatus().name());
                    detail.setErrorMessage(line.getErrorMessage());
                    return detail;
                }).collect(Collectors.toList());

                callback.setDetectionDetails(details);
            }

            log.info("VLLM异步回调下游: taskId = {}, businessId = {}, callbackUrl = {}",
                task.getTaskId(), task.getBusinessId(), task.getCallbackUrl());

            // 发送回调
            if (task.getCallbackUrl() != null && !task.getCallbackUrl().isEmpty()) {
                response = HttpUtil.createPost(task.getCallbackUrl())
                    .body(JsonUtils.toJsonString(callback))
                    .timeout(30000) // 30秒超时
                    .execute();
            }

        } catch (Exception e) {
            log.error("VLLM异步回调下游失败: taskId = {}, businessId = {}",
                task.getTaskId(), task.getBusinessId(), e);
        }

        // 更新任务结果
        vllmDetectTaskMapper.update(null,
            Wrappers.<VllmDetectTask>lambdaUpdate()
                .eq(VllmDetectTask::getTaskId, task.getTaskId())
                .set(VllmDetectTask::getCallbackResult, JsonUtils.toJsonString(callback))
                .set(VllmDetectTask::getResponseResult, JsonUtils.toJsonString(response)));

        // TODO 异步回调下游，同步等待响应结果。若超时未响应，则更新任务回调状态为失败，保存失败结果，以某种形式通知用户
    }

    /**
     * 单张图片/帧检测结果回调（通过Redis MQ串行处理）
     * 将回调消息推送到Redis队列，由消费者单线程串行处理
     *
     * @param message 回调消息
     */
    @Override
    public void notifySingleResult(VllmCallbackMessage message) {
        try {
            // 设置时间戳
            if (message.getTimestamp() == null) {
                message.setTimestamp(System.currentTimeMillis());
            }

            // 将消息推送到Redis队列（左侧入队）
            String messageJson = JsonUtils.toJsonString(message);
            RedisUtils.getClient().getList(CALLBACK_QUEUE_KEY).add(0, messageJson);

            log.debug("VLLM单帧回调消息已推送到Redis队列: taskLineId={}, detectionCount={}",
                message.getTaskLineId(), message.getDetectionCount());
        } catch (Exception e) {
            log.error("VLLM单帧回调消息推送失败: taskLineId={}", message.getTaskLineId(), e);
        }
    }
}
