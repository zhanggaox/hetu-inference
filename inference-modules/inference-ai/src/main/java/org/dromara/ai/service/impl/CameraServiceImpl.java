package org.dromara.ai.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.lang.Assert;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.Camera;
import org.dromara.ai.domain.Scene;
import org.dromara.ai.domain.bo.CameraBo;
import org.dromara.ai.domain.vo.CameraSceneVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.ModelVo;
import org.dromara.ai.enumeration.AccessType;
import org.dromara.ai.enumeration.CameraStatus;
import org.dromara.ai.enumeration.ModelType;
import org.dromara.ai.enumeration.VideoConfigMode;
import org.dromara.ai.event.CameraStreamEvent;
import org.dromara.ai.mapper.CameraMapper;
import org.dromara.ai.mapper.SceneMapper;
import org.dromara.ai.service.ICameraSceneService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IModelService;
import org.dromara.ai.service.ISceneService;
import org.dromara.ai.service.IVideoProcessingTaskService;
import org.dromara.common.core.constant.CacheNames;
import org.dromara.common.core.utils.MapstructUtils;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * CameraServiceImpl
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:04:04
 */
@Slf4j
@Service
public class CameraServiceImpl implements ICameraService {

    private final CameraMapper cameraMapper;
    private final ICameraSceneService cameraSceneService;
    private final IVideoProcessingTaskService taskService;
    private final ISceneService sceneService;
    private final IModelService modelService;
    private final SceneMapper sceneMapper;

    @Value("${algorithm.auto-enable:false}")
    private Boolean autoEnable;

    @Lazy
    public CameraServiceImpl(CameraMapper cameraMapper, ICameraSceneService cameraSceneService, IVideoProcessingTaskService taskService, ISceneService sceneService, IModelService modelService, SceneMapper sceneMapper) {
        this.cameraMapper = cameraMapper;
        this.cameraSceneService = cameraSceneService;
        this.taskService = taskService;
        this.sceneService = sceneService;
        this.modelService = modelService;
        this.sceneMapper = sceneMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = CacheNames.AI_CAMERA, key = "#cameraBo.cameraId")
    public CameraVo saveOrUpdateCamera(CameraBo cameraBo) {
        // 基本参数校验
        if (StringUtils.isBlank(cameraBo.getCameraId())) {
            throw new IllegalArgumentException("摄像头ID不能为空");
        }

        if (cameraBo.getAccessType() == null) {
            throw new IllegalArgumentException("接入类型不能为空");
        }

        if (StringUtils.isBlank(cameraBo.getCameraName())) {
            cameraBo.setCameraName(cameraBo.getCameraId());
        }

        // 根据接入类型进行特定参数校验
        validateCameraByType(cameraBo);

        Camera camera = Optional.ofNullable(cameraMapper.selectOne(Wrappers.<Camera>lambdaQuery().eq(Camera::getCameraId, cameraBo.getCameraId()))).orElse(new Camera());

        MapstructUtils.convert(cameraBo, camera);

        // 设置摄像头状态逻辑
        if (autoEnable && camera.getAccessType().equals(AccessType.VIDEO_STREAM)) {
            // 自动启用模式下，视频流摄像头默认为STOPPED状态
            camera.setCameraStatus(CameraStatus.STOPPED);
        } else {
            // 非自动启用模式下，根据enable参数设置状态
            camera.setCameraStatus(cameraBo.getEnable() ?
                (camera.getAccessType().equals(AccessType.VIDEO_STREAM) ? null : CameraStatus.RUNNING) :
                CameraStatus.STOPPED);
        }

        camera.setRetryCount(0);
        camera.setMaxRetryCount(3);

        if (Objects.isNull(camera.getImageRetentionDays())) {
            camera.setImageRetentionDays(30);
        }
        if (Objects.isNull(camera.getPatrolInterval())) {
            camera.setPatrolInterval(5);
        }

        cameraMapper.insertOrUpdate(camera);

        // 如果配置了场景，则保存场景配置
        if (cameraBo.getSceneIdList() != null) {
            // todo 如果场景存在插件，则只保留插件场景，如果有多个插件场景，则报错,只允许存在一个插件场景

            cameraSceneService.batchInsertCameraScene(cameraBo.getCameraId(), cameraBo.getSceneIdList());
        }

        // 如果是视频流类型，处理视频流检测事件
        if (camera.getAccessType().equals(AccessType.VIDEO_STREAM)) {
            // 只有在非自动启用模式下，且enable为true时才发布事件
            if (!autoEnable && cameraBo.getEnable()) {
                SpringUtils.context().publishEvent(new CameraStreamEvent(camera.getCameraId()));
            }

            // 如果摄像头状态为STOPPED，删除相关任务
            if (Objects.nonNull(camera.getCameraStatus()) && camera.getCameraStatus().equals(CameraStatus.STOPPED)) {
                taskService.deleteTasksByCameraId(camera.getCameraId(), null);
                return null;
            }
        }

        camera.setSceneIdList(cameraBo.getSceneIdList());

        return MapstructUtils.convert(camera, CameraVo.class);
    }

    /**
     * 根据摄像头类型校验参数
     *
     * @param cameraBo 摄像头BO对象
     */
    private void validateCameraByType(CameraBo cameraBo) {
        //校验场景是否都存在
        if (CollectionUtil.isNotEmpty(cameraBo.getSceneIdList())) {
            Long sceneNum = sceneMapper.selectCount(new LambdaQueryWrapper<Scene>().in(Scene::getSceneId, cameraBo.getSceneIdList()));
            Assert.isFalse(sceneNum != cameraBo.getSceneIdList().stream().distinct().count(), "存在无效的场景");
        }
        // 模型类型不能出现 目标检测、目标分类同时出现
        Set<Long> modelIds = sceneService.getModelIdsBySceneIds(cameraBo.getSceneIdList());

        if (modelIds == null || modelIds.isEmpty()) {
            return;
        }
        HashSet<ModelType> typeSet = new HashSet<>();
        modelIds.forEach(modelId -> {
            ModelVo modelVo = modelService.selectModelById(modelId);
            if (modelVo != null) {
                typeSet.add(modelVo.getType());
            }
        });

        Assert.isFalse(typeSet.contains(ModelType.CHANGE) && typeSet.size() > 1, "模型类型不一致");

        if (cameraBo.getAccessType() == AccessType.VIDEO_STREAM) {
            // 视频流类型摄像头参数校验
            validateVideoStreamCamera(cameraBo);
        } else if (cameraBo.getAccessType() == AccessType.IMAGE) {
            // 图片类型摄像头参数校验
            validateImageCamera(cameraBo);
        }
    }

    /**
     * 校验视频流类型摄像头参数
     *
     * @param cameraBo 摄像头BO对象
     */
    private void validateVideoStreamCamera(CameraBo cameraBo) {
        if (StringUtils.isBlank(cameraBo.getStreamUrl())) {
            throw new IllegalArgumentException("视频流地址不能为空");
        }

        if (cameraBo.getConfigMode() == null) {
            throw new IllegalArgumentException("配置模式不能为空");
        }

        // 如果是轮巡模式，需要设置轮巡间隔
        if (cameraBo.getConfigMode() == VideoConfigMode.WHEEL_PATROL) {
            if (cameraBo.getPatrolInterval() == null || cameraBo.getPatrolInterval() <= 0) {
                throw new IllegalArgumentException("轮巡模式下轮巡间隔必须大于0");
            }
        }

        // 分析时间段可以为空，表示全天分析
        // 如果设置了分析时间段，需要验证格式
        if (StringUtils.isNotBlank(cameraBo.getAnalyzeTimeList())) {
            try {
                validateAnalyzeTimeList(cameraBo.getAnalyzeTimeList());
            } catch (Exception e) {
                throw new IllegalArgumentException("分析时间段格式不正确: " + e.getMessage());
            }
        }
    }

    /**
     * 验证分析时间段列表格式
     *
     * @param analyzeTimeList 分析时间段列表JSON字符串
     * @throws IllegalArgumentException 格式不正确时抛出异常
     */
    private void validateAnalyzeTimeList(String analyzeTimeList) throws IllegalArgumentException {
        try {
            // 解析JSON数组
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            java.util.List<java.util.Map<String, String>> timeList = mapper.readValue(
                analyzeTimeList,
                new com.fasterxml.jackson.core.type.TypeReference<java.util.List<java.util.Map<String, String>>>() {
                }
            );

            if (timeList.isEmpty()) {
                throw new IllegalArgumentException("分析时间段列表不能为空");
            }

            // 验证每个时间段的格式
            for (java.util.Map<String, String> timeSlot : timeList) {
                String startTime = timeSlot.get("startTime");
                String endTime = timeSlot.get("endTime");

                if (StringUtils.isBlank(startTime) || StringUtils.isBlank(endTime)) {
                    throw new IllegalArgumentException("时间段必须包含开始时间和结束时间");
                }

                // 验证时间格式 (HH:mm)
                validateTimeFormat(startTime, "开始时间");
                validateTimeFormat(endTime, "结束时间");

                // 验证时间范围有效性
                java.time.LocalTime start = java.time.LocalTime.parse(startTime);
                java.time.LocalTime end = java.time.LocalTime.parse(endTime);

                // 如果开始时间等于结束时间，视为无效时间段
                if (start.equals(end)) {
                    throw new IllegalArgumentException("开始时间不能等于结束时间: " + startTime);
                }
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException("分析时间段JSON格式不正确: " + e.getMessage());
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("时间格式不正确: " + e.getMessage());
        } catch (Exception e) {
            throw new IllegalArgumentException("分析时间段格式验证失败: " + e.getMessage());
        }
    }

    /**
     * 验证时间格式是否为HH:mm
     *
     * @param timeStr   时间字符串
     * @param fieldName 字段名称（用于错误提示）
     * @throws java.time.format.DateTimeParseException 时间格式不正确时抛出异常
     */
    private void validateTimeFormat(String timeStr, String fieldName) throws java.time.format.DateTimeParseException {
        try {
            java.time.LocalTime.parse(timeStr, java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
        } catch (java.time.format.DateTimeParseException e) {
            throw new java.time.format.DateTimeParseException(
                fieldName + "格式不正确，应为HH:mm格式: " + timeStr,
                e.getParsedString(),
                e.getErrorIndex()
            );
        }
    }

    /**
     * 校验图片类型摄像头参数
     *
     * @param cameraBo 摄像头BO对象
     */
    private void validateImageCamera(CameraBo cameraBo) {
        if (cameraBo.getImageRetentionDays() == null || cameraBo.getImageRetentionDays() <= 0) {
            cameraBo.setImageRetentionDays(30); // 默认30天
        }
    }

    @Override
    @Cacheable(cacheNames = CacheNames.AI_CAMERA, key = "#cameraId")
    public CameraVo getCameraById(String cameraId) {
        CameraVo cameraVo = cameraMapper.selectVoOne(Wrappers.<Camera>lambdaQuery().eq(Camera::getCameraId, cameraId));

        cameraVo.setSceneIdList(cameraSceneService.selectSceneListByCameraId(cameraId).stream().map(CameraSceneVo::getSceneId).toList());

        return cameraVo;
    }

    @Override
    @CacheEvict(cacheNames = CacheNames.AI_CAMERA, key = "#cameraId")
    @Transactional(rollbackFor = Exception.class)
    public void deleteCamera(String cameraId) {
        CameraVo camera = cameraMapper.selectVoOne(Wrappers.<Camera>lambdaQuery().eq(Camera::getCameraId, cameraId));
        if (camera != null) {
            cameraMapper.deleteById(camera);
            // 同时删除摄像头场景配置
            cameraSceneService.deleteCameraSceneByCameraId(cameraId);
        }
    }

    @Override
    public Set<String> getCameraIdsByStatusAndType(CameraStatus status, List<AccessType> accessTypeList) {
        List<CameraVo> enableCameras = cameraMapper.selectVoList(Wrappers.<Camera>lambdaQuery()
            .eq(Camera::getCameraStatus, status)
            .in(Camera::getAccessType, accessTypeList));
        return enableCameras.stream().map(CameraVo::getCameraId).collect(Collectors.toSet());
    }

    @Override
    public List<CameraVo> getCameraListByType(AccessType accessType) {
        return cameraMapper.selectVoList(Wrappers.<Camera>lambdaQuery()
            .eq(Camera::getAccessType, accessType));
    }

    @Override
    @CacheEvict(cacheNames = CacheNames.AI_CAMERA, key = "#cameraId")
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public void updateCameraStatus(String cameraId, CameraStatus status) {
        Camera camera = cameraMapper.selectByCameraId(cameraId);
        camera.setCameraStatus(status);
        cameraMapper.updateById(camera);
    }

    @Override
    public List<Long> getSceneIdsByCameraId(String cameraId) {
        return cameraSceneService.selectSceneListByCameraId(cameraId)
            .stream()
            .map(CameraSceneVo::getSceneId)
            .collect(Collectors.toList());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveCameraScenes(String cameraId, List<Long> sceneIds) {
        //校验场景是否都存在
        if (CollectionUtil.isNotEmpty(sceneIds)) {
            Long sceneNum = sceneMapper.selectCount(new LambdaQueryWrapper<Scene>().in(Scene::getSceneId, sceneIds));
            Assert.isFalse(sceneNum != sceneIds.stream().distinct().count(), "存在无效的场景");
        }
        // 模型类型不能出现 目标检测、目标分类同时出现
        Set<Long> modelIds = sceneService.getModelIdsBySceneIds(sceneIds);

        if (modelIds == null || modelIds.isEmpty()) {
            return;
        }

        HashSet<ModelType> typeSet = new HashSet<>();
        modelIds.forEach(modelId -> {
            ModelVo modelVo = modelService.selectModelById(modelId);
            if (modelVo != null) {
                typeSet.add(modelVo.getType());
            }
        });

        Assert.isFalse(typeSet.contains(ModelType.CHANGE) && typeSet.size() > 1, "模型类型不一致");

        // todo 如果场景存在插件，则只保留插件场景，如果有多个插件场景，则报错，只允许存在一个插件场景

        cameraSceneService.batchInsertCameraScene(cameraId, sceneIds);
    }

    @Override
    public void resetRetryCount(String cameraId) {
        Camera camera = cameraMapper.selectByCameraId(cameraId);

        if (camera != null) {
            camera.setRetryCount(0);
            cameraMapper.updateById(camera);
        }
    }

    @Override
    public void incrementRetryCount(String cameraId) {
        Camera camera = cameraMapper.selectByCameraId(cameraId);

        if (camera != null) {
            camera.setRetryCount(camera.getRetryCount() + 1);
            cameraMapper.updateById(camera);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Boolean updateCameraEnable(String cameraId, Boolean enable) {
        Camera camera = cameraMapper.selectByCameraId(cameraId);
        Assert.notNull(camera, "摄像头不存在: " + cameraId);

//        if (enable ? camera.getCameraStatus().getCode() <= 1 : camera.getCameraStatus().equals(CameraStatus.STOPPED)) {
//            return camera.getCameraStatus().getCode() >= 2;
//        }

        taskService.deleteTasksByCameraId(cameraId, null);

        if (enable) {
            camera.setCameraStatus(CameraStatus.RUNNING);
            SpringUtils.context().publishEvent(new CameraStreamEvent(cameraId));
        } else {
            camera.setCameraStatus(CameraStatus.STOPPED);
        }
        cameraMapper.updateById(camera);

        return enable;
    }

    @Override
    public TableDataInfo<CameraVo> queryPageList(CameraBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<Camera> lqw = new LambdaQueryWrapper<Camera>()
            .eq(StringUtils.isNotEmpty(bo.getCameraId()), Camera::getCameraId, bo.getCameraId())
            .orderByDesc(Camera::getCreateTime);

        Page<CameraVo> result = cameraMapper.selectVoPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }


}
