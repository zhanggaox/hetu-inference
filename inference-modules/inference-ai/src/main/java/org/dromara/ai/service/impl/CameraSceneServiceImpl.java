package org.dromara.ai.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.CameraScene;
import org.dromara.ai.domain.bo.CameraSceneBo;
import org.dromara.ai.domain.vo.CameraSceneVo;
import org.dromara.ai.mapper.CameraSceneMapper;
import org.dromara.ai.service.ICameraSceneService;
import org.dromara.common.core.utils.MapstructUtils;
import org.dromara.common.core.utils.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 摄像头场景配置服务实现类
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@Service
@RequiredArgsConstructor
public class CameraSceneServiceImpl implements ICameraSceneService {

    private final CameraSceneMapper cameraSceneMapper;

    /**
     * 查询摄像头场景配置列表
     *
     * @param cameraSceneBo 摄像头场景配置业务对象
     * @return 摄像头场景配置列表
     */
    @Override
    public List<CameraSceneVo> selectCameraSceneList(CameraSceneBo cameraSceneBo) {
        LambdaQueryWrapper<CameraScene> lqw = buildQueryWrapper(cameraSceneBo);
        return cameraSceneMapper.selectVoList(lqw);
    }

    /**
     * 根据ID查询摄像头场景配置
     *
     * @param csId 摄像头场景配置ID
     * @return 摄像头场景配置
     */
    @Override
    public CameraSceneVo selectCameraSceneById(Long csId) {
        return cameraSceneMapper.selectVoById(csId);
    }

    /**
     * 根据摄像头ID查询场景列表
     *
     * @param cameraId 摄像头ID
     * @return 场景列表
     */
    @Override
    public List<CameraSceneVo> selectSceneListByCameraId(String cameraId) {
        LambdaQueryWrapper<CameraScene> lqw = new LambdaQueryWrapper<>();
        lqw.eq(CameraScene::getCameraId, cameraId);
        return cameraSceneMapper.selectVoList(lqw);
    }

    /**
     * 根据场景ID查询摄像头列表
     *
     * @param sceneId 场景ID
     * @return 摄像头列表
     */
    @Override
    public List<CameraSceneVo> selectCameraListBySceneId(Long sceneId) {
        LambdaQueryWrapper<CameraScene> lqw = new LambdaQueryWrapper<>();
        lqw.eq(CameraScene::getSceneId, sceneId);
        return cameraSceneMapper.selectVoList(lqw);
    }

    /**
     * 新增摄像头场景配置
     *
     * @param cameraSceneBo 摄像头场景配置业务对象
     * @return 结果
     */
    @Override
    public boolean insertCameraScene(CameraSceneBo cameraSceneBo) {
        CameraScene cameraScene = MapstructUtils.convert(cameraSceneBo, CameraScene.class);
        validEntityBeforeInsert(cameraScene);
        return cameraSceneMapper.insert(cameraScene) > 0;
    }

    /**
     * 批量新增摄像头场景配置
     *
     * @param cameraId 摄像头ID
     * @param sceneIds 场景ID列表
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean batchInsertCameraScene(String cameraId, List<Long> sceneIds) {
        // 先删除原有的配置
        deleteCameraSceneByCameraId(cameraId);

        // 批量插入新的配置
        if (sceneIds != null && !sceneIds.isEmpty()) {
            List<CameraScene> cameraScenes = sceneIds.stream()
                .distinct()
                .map(sceneId -> {
                    CameraScene cameraScene = new CameraScene();
                    cameraScene.setCameraId(cameraId);
                    cameraScene.setSceneId(sceneId);
                    return cameraScene;
                })
                .collect(Collectors.toList());

            return cameraSceneMapper.insertBatch(cameraScenes);
        }
        return true;
    }

    /**
     * 修改摄像头场景配置
     *
     * @param cameraSceneBo 摄像头场景配置业务对象
     * @return 结果
     */
    @Override
    public boolean updateCameraScene(CameraSceneBo cameraSceneBo) {
        CameraScene cameraScene = MapstructUtils.convert(cameraSceneBo, CameraScene.class);
        validEntityBeforeUpdate(cameraScene);
        return cameraSceneMapper.updateById(cameraScene) > 0;
    }

    /**
     * 删除摄像头场景配置
     *
     * @param csId 摄像头场景配置ID
     * @return 结果
     */
    @Override
    public boolean deleteCameraSceneById(Long csId) {
        return cameraSceneMapper.deleteById(csId) > 0;
    }

    /**
     * 根据摄像头ID删除场景配置
     *
     * @param cameraId 摄像头ID
     * @return 结果
     */
    @Override
    public boolean deleteCameraSceneByCameraId(String cameraId) {
        LambdaQueryWrapper<CameraScene> lqw = new LambdaQueryWrapper<>();
        lqw.eq(CameraScene::getCameraId, cameraId);
        return cameraSceneMapper.delete(lqw) > 0;
    }

    /**
     * 根据场景ID删除摄像头配置
     *
     * @param sceneId 场景ID
     * @return 结果
     */
    @Override
    public boolean deleteCameraSceneBySceneId(Long sceneId) {
        LambdaQueryWrapper<CameraScene> lqw = new LambdaQueryWrapper<>();
        lqw.eq(CameraScene::getSceneId, sceneId);
        return cameraSceneMapper.delete(lqw) > 0;
    }

    /**
     * 批量删除摄像头场景配置
     *
     * @param csIds 摄像头场景配置ID数组
     * @return 结果
     */
    @Override
    public boolean deleteCameraSceneByIds(Long[] csIds) {
        return cameraSceneMapper.deleteBatchIds(List.of(csIds)) > 0;
    }

    /**
     * 插入前的数据校验
     *
     * @param cameraScene 摄像头场景配置实体
     */
    private void validEntityBeforeInsert(CameraScene cameraScene) {
        // 检查摄像头场景配置是否已存在
        LambdaQueryWrapper<CameraScene> lqw = new LambdaQueryWrapper<>();
        lqw.eq(CameraScene::getCameraId, cameraScene.getCameraId());
        lqw.eq(CameraScene::getSceneId, cameraScene.getSceneId());
        if (cameraSceneMapper.selectCount(lqw) > 0) {
            throw new RuntimeException("摄像头场景配置已存在");
        }
    }

    /**
     * 更新前的数据校验
     *
     * @param cameraScene 摄像头场景配置实体
     */
    private void validEntityBeforeUpdate(CameraScene cameraScene) {
        // 检查摄像头场景配置是否已存在（排除当前记录）
        LambdaQueryWrapper<CameraScene> lqw = new LambdaQueryWrapper<>();
        lqw.eq(CameraScene::getCameraId, cameraScene.getCameraId());
        lqw.eq(CameraScene::getSceneId, cameraScene.getSceneId());
        lqw.ne(CameraScene::getCsId, cameraScene.getCsId());
        if (cameraSceneMapper.selectCount(lqw) > 0) {
            throw new RuntimeException("摄像头场景配置已存在");
        }
    }

    /**
     * 构建查询条件
     *
     * @param cameraSceneBo 摄像头场景配置业务对象
     * @return 查询条件
     */
    private LambdaQueryWrapper<CameraScene> buildQueryWrapper(CameraSceneBo cameraSceneBo) {
        LambdaQueryWrapper<CameraScene> lqw = new LambdaQueryWrapper<>();
        lqw.eq(StringUtils.isNotBlank(cameraSceneBo.getCameraId()), CameraScene::getCameraId, cameraSceneBo.getCameraId());
        lqw.eq(Objects.nonNull(cameraSceneBo.getSceneId()), CameraScene::getSceneId, cameraSceneBo.getSceneId());
        return lqw.orderByDesc(CameraScene::getCreateTime);
    }
}
