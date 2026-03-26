package org.dromara.ai.service;


import org.dromara.ai.domain.bo.CameraBo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.enumeration.AccessType;
import org.dromara.ai.enumeration.CameraStatus;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;

import java.util.List;
import java.util.Set;

/**
 * ICameraService
 *
 * @author zhanggaoxue
 * @since 2025-08-19  10:59:16
 */
public interface ICameraService {
    /**
     * 创建或更新摄像头配置
     */
    CameraVo saveOrUpdateCamera(CameraBo camera);

    /**
     * 根据ID获取摄像头
     */
    CameraVo getCameraById(String cameraId);

    /**
     * 删除摄像头
     */
    void deleteCamera(String cameraId);

    /**
     * 获取所有启用的摄像头ID
     */
    Set<String> getCameraIdsByStatusAndType(CameraStatus status, List<AccessType> accessTypeList);

    /**
     * 获取摄像头
     */
    List<CameraVo> getCameraListByType(AccessType accessType);

    /**
     * 更新摄像头状态
     */
    void updateCameraStatus(String cameraId, CameraStatus status);

    /**
     * 根据摄像头ID获取场景ID列表
     *
     * @param cameraId 摄像头ID
     * @return 场景ID列表
     */
    List<Long> getSceneIdsByCameraId(String cameraId);

    /**
     * 保存摄像头场景配置
     *
     * @param cameraId 摄像头ID
     * @param sceneIds 场景ID列表
     */
    void saveCameraScenes(String cameraId, List<Long> sceneIds);

    /**
     * 增加摄像头重试次数
     * @param cameraId 摄像头ID
     */
    void incrementRetryCount(String cameraId);

    /**
     * 重置摄像头重试次数
     * @param cameraId 摄像头ID
     */
    void resetRetryCount(String cameraId);

    /**
     * 更新摄像头启用状态
     */
    Boolean updateCameraEnable(String cameraId, Boolean enable);

    TableDataInfo<CameraVo> queryPageList(CameraBo bo, PageQuery pageQuery);
}
