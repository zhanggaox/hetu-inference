package org.dromara.ai.controller;

import cn.hutool.core.bean.BeanUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.ai.config.EngineProperties;
import org.dromara.ai.domain.bo.BatchStaticAnalysisBo;
import org.dromara.ai.domain.bo.CameraBatchConfigSceneBo;
import org.dromara.ai.domain.bo.CameraBo;
import org.dromara.ai.domain.bo.CameraConfigBo;
import org.dromara.ai.domain.bo.ChannelConfigBo;
import org.dromara.ai.domain.bo.CreateImageProcessingBo;
import org.dromara.ai.domain.bo.PushWrongImageBo;
import org.dromara.ai.domain.bo.SceneBo;
import org.dromara.ai.domain.bo.UpdateCameraVideoBo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.ChannelConfigVo;
import org.dromara.ai.domain.vo.EngineInfoVo;
import org.dromara.ai.domain.vo.QueryAllScenesVo;
import org.dromara.ai.domain.vo.QueryCameraScenesVo;
import org.dromara.ai.domain.vo.QueryChannelsVo;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.domain.vo.ScenesDataVo;
import org.dromara.ai.enumeration.SceneStatus;
import org.dromara.ai.service.IBatchStaticAnalysisService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IChannelService;
import org.dromara.ai.service.IImageProcessingTaskService;
import org.dromara.ai.service.ISceneService;
import org.dromara.ai.service.IWrongImageService;
import org.dromara.common.core.domain.R;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.Collectors;

/**
 * OpenAPI
 *
 * @author zhanggaoxue
 * @since 2025-09-18  16:05:03
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/open-api")
public class OpenApiController {
    private final ICameraService cameraService;
    private final ISceneService sceneService;
    private final IChannelService channelService;
    private final EngineProperties engineProperties;
    private final IImageProcessingTaskService taskService;
    private final IWrongImageService wrongImageService;
    private final IBatchStaticAnalysisService batchStaticAnalysisService;

    /**
     * 查询一体机信息
     */
    @GetMapping("/engine-info")
    public R<EngineInfoVo> queryEngineInfo() {
        // 检测是否包含 VLLM Vision Agent 模块
        boolean supportLlm = isVllmVisionAgentAvailable();
        
        return R.ok(EngineInfoVo.builder()
            .engineId(engineProperties.getId())
            .engineName(engineProperties.getName())
            .supportLlm(supportLlm)
            .build());
    }

    /**
     * 检测 VLLM Vision Agent 模块是否可用
     * 通过检查特定类是否存在来判断
     *
     * @return true-模块存在, false-模块不存在
     */
    private boolean isVllmVisionAgentAvailable() {
        try {
            // 尝试加载 VLLM Vision Agent 模块中的特征类
            Class.forName("org.dromara.visionagent.controller.VLLMOpenApiController");
            return true;
        } catch (ClassNotFoundException e) {
            // 类不存在，说明模块未引入
            return false;
        }
    }


    /**
     * 配置摄像头
     */
    @PostMapping("/camera/config")
    public R<CameraVo> configCamera(@Validated @RequestBody CameraConfigBo bo) {
        bo.getCameraList().forEach(cameraService::saveOrUpdateCamera);
        return R.ok();
    }

    /**
     * 修改视频流地址
     */
    @PostMapping("/camera/update-stream-url")
    public R<Void> updateCameraSteamUrl(@RequestBody UpdateCameraVideoBo bo) {
        bo.getCameraList().forEach(item -> {
            CameraVo camera = cameraService.getCameraById(item.getCameraId());
            camera.setStreamUrl(item.getStreamUrl());
            CameraBo cameraBo = BeanUtil.copyProperties(camera, CameraBo.class);
            cameraBo.setEnable(true);
            cameraService.saveOrUpdateCamera(cameraBo);
        });
        return R.ok();
    }

    /**
     * 批量配置摄像头场景
     */
    @PostMapping("/camera/batch-config-scenes")
    public R<Void> batchConfigCameraScenes(@RequestBody CameraBatchConfigSceneBo bo) {
        bo.getCameraIdList().forEach(cameraId -> cameraService.saveCameraScenes(cameraId, bo.getSceneIdList()));
        return R.ok();
    }

    /**
     * 查看所有场景信息
     */
    @GetMapping("/scenes/list")
    public R<QueryAllScenesVo> scenes() {
        SceneBo bo = new SceneBo();
        bo.setStatus(SceneStatus.ENABLE);

        List<ScenesDataVo> scenes = sceneService.queryList(bo)
            .stream()
            .map(m -> ScenesDataVo.builder().sceneId(m.getSceneId()).sceneName(m.getName()).build())
            .collect(Collectors.toList());

        return R.ok(QueryAllScenesVo.builder().engineId(engineProperties.getId()).scenes(scenes).build());
    }

    /**
     * 查询设备配置的能力集
     */
    @GetMapping("/scenes/{cameraId}")
    public List<QueryCameraScenesVo> querySceneByCamera(@PathVariable String cameraId) {
        List<SceneVo> sceneVos = sceneService.getEnableScenesByCameraId(cameraId);

        if (sceneVos.isEmpty()) {
            return null;
        }

        List<ScenesDataVo> data = sceneVos.stream().map(m -> ScenesDataVo.builder().sceneId(m.getSceneId()).sceneName(m.getName()).build()).toList();

        return sceneVos.stream()
            .map(m -> QueryCameraScenesVo.builder()
                .cameraId(cameraId)
                .scenes(data)
                .build())
            .collect(Collectors.toList());
    }

    /**
     * 查询支持的通道
     */
    @GetMapping("/channel/list")
    public R<List<QueryChannelsVo>> queryChannels() {
        List<QueryChannelsVo> list = channelService.selectChannelList();
        return R.ok(list);
    }

    /**
     * 视频通道接入配置
     */
    @PostMapping("/channel/config")
    public R<ChannelConfigVo> channelConfig(@Validated @RequestBody ChannelConfigBo bo) {
        ChannelConfigVo vo = channelService.channelConfig(bo);
        return R.ok(vo);
    }

    /**
     * 视频点播取消
     */
    @PostMapping("/channel/cancel/{channelId}")
    public R<Void> channelCancel(@PathVariable Long channelId) {
        channelService.channelCancel(channelId);
        return R.ok();
    }

    /**
     * 通用图片处理(需要先配置摄像头)
     */
    @PostMapping("/images/processing")
    public R<Void> startProcessing(@RequestBody CreateImageProcessingBo request) {
        taskService.createTask(request);
        return R.ok();
    }

    /**
     * 对比图片处理(需要先配置摄像头)
     */
    @PostMapping("/images/comparison-processing")
    public R<Void> comparisonProcessing(@RequestBody CreateImageProcessingBo request) {
        taskService.createComparisonTask(request);
        return R.ok();
    }

    /**
     * 启停分析
     */
    @GetMapping("/camera/enable")
    public R<Boolean> enableCamera(@RequestParam String cameraId, @RequestParam Boolean enable) {
        return R.ok(cameraService.updateCameraEnable(cameraId, enable));
    }

    /**
     * 批量静态分析 (支持图片和视频混合)
     */
    @PostMapping("/batch/static-analysis")
    public R<Void> batchStaticAnalysis(@Validated @RequestBody BatchStaticAnalysisBo bo) {
        batchStaticAnalysisService.createBatchTask(bo);
        return R.ok();
    }

    /**
     * 推送错误图片
     */
    @PostMapping("/push-wrong-image")
    public R<Void> pushWrongImage(@RequestBody PushWrongImageBo bo) {
        wrongImageService.pushImage(bo);
        return R.ok();
    }
}
