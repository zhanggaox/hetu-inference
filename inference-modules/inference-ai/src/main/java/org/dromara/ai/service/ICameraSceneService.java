package org.dromara.ai.service;

import org.dromara.ai.domain.bo.CameraSceneBo;
import org.dromara.ai.domain.vo.CameraSceneVo;

import java.util.List;

/**
 * 摄像头场景配置服务接口
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
public interface ICameraSceneService {

    /**
     * 查询摄像头场景配置列表
     *
     * @param cameraSceneBo 摄像头场景配置业务对象
     * @return 摄像头场景配置列表
     */
    List<CameraSceneVo> selectCameraSceneList(CameraSceneBo cameraSceneBo);

    /**
     * 根据ID查询摄像头场景配置
     *
     * @param csId 摄像头场景配置ID
     * @return 摄像头场景配置
     */
    CameraSceneVo selectCameraSceneById(Long csId);

    /**
     * 根据摄像头ID查询场景列表
     *
     * @param cameraId 摄像头ID
     * @return 场景列表
     */
    List<CameraSceneVo> selectSceneListByCameraId(String cameraId);

    /**
     * 根据场景ID查询摄像头列表
     *
     * @param sceneId 场景ID
     * @return 摄像头列表
     */
    List<CameraSceneVo> selectCameraListBySceneId(Long sceneId);

    /**
     * 新增摄像头场景配置
     *
     * @param cameraSceneBo 摄像头场景配置业务对象
     * @return 结果
     */
    boolean insertCameraScene(CameraSceneBo cameraSceneBo);

    /**
     * 批量新增摄像头场景配置
     *
     * @param cameraId 摄像头ID
     * @param sceneIds 场景ID列表
     * @return 结果
     */
    boolean batchInsertCameraScene(String cameraId, List<Long> sceneIds);

    /**
     * 修改摄像头场景配置
     *
     * @param cameraSceneBo 摄像头场景配置业务对象
     * @return 结果
     */
    boolean updateCameraScene(CameraSceneBo cameraSceneBo);

    /**
     * 删除摄像头场景配置
     *
     * @param csId 摄像头场景配置ID
     * @return 结果
     */
    boolean deleteCameraSceneById(Long csId);

    /**
     * 根据摄像头ID删除场景配置
     *
     * @param cameraId 摄像头ID
     * @return 结果
     */
    boolean deleteCameraSceneByCameraId(String cameraId);

    /**
     * 根据场景ID删除摄像头配置
     *
     * @param sceneId 场景ID
     * @return 结果
     */
    boolean deleteCameraSceneBySceneId(Long sceneId);

    /**
     * 批量删除摄像头场景配置
     *
     * @param csIds 摄像头场景配置ID数组
     * @return 结果
     */
    boolean deleteCameraSceneByIds(Long[] csIds);
}
