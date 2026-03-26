package org.dromara.ai.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollectionUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.Scene;
import org.dromara.ai.domain.SceneAbility;
import org.dromara.ai.domain.bo.SceneAbilityBo;
import org.dromara.ai.domain.bo.SceneBo;
import org.dromara.ai.domain.vo.*;
import org.dromara.ai.enumeration.SceneStatus;
import org.dromara.ai.enumeration.SceneType;
import org.dromara.ai.enumeration.ModelType;
import org.dromara.ai.mapper.AbilityMapper;
import org.dromara.ai.mapper.SceneAbilityMapper;
import org.dromara.ai.mapper.SceneMapper;
import org.dromara.ai.plugin.PluginManager;
import org.dromara.ai.service.*;
import org.dromara.common.core.utils.MapstructUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.redis.utils.RedisUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 场景服务实现类
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SceneServiceImpl implements ISceneService {

    private final SceneMapper sceneMapper;
    private final SceneAbilityMapper sceneAbilityMapper;
    private final IAbilityService abilityService;
    private final IServerService serverService;
    private final IServerLabelService serverLabelService;
    private final ILabelService labelService;
    private final IModelService modelService;
    private final ICameraSceneService cameraSceneService;
    private final PluginManager pluginManager;
    private final AbilityMapper abilityMapper;

    @Override
    public SceneVo queryById(Long sceneId) {
        String key = String.join("::", "scene", "queryById", sceneId.toString());
        if (RedisUtils.hasKey(key)) {
            return RedisUtils.getCacheObject(key);
        }

        SceneVo sceneVo = sceneMapper.selectVoById(sceneId);
        List<SceneAbility> sceneAbilities = sceneAbilityMapper.selectList(new LambdaQueryWrapper<SceneAbility>().eq(SceneAbility::getSceneId, sceneId));
        List<Long> abilityIds = sceneAbilities.stream().map(SceneAbility::getAbilityId).toList();
        sceneVo.setAbilityIds(abilityIds);
        RedisUtils.setCacheObject(key, sceneVo, Duration.ofSeconds(60));

        return sceneVo;
    }

    @Override
    public TableDataInfo<SceneVo> queryPageList(SceneBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<Scene> lqw = buildQueryWrapper(bo);
        Page<SceneVo> result = sceneMapper.selectVoPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }

    @Override
    public List<SceneVo> queryList(SceneBo bo) {
        LambdaQueryWrapper<Scene> lqw = buildQueryWrapper(bo);
        return sceneMapper.selectVoList(lqw);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SceneVo insert(SceneBo bo) {
        doBeforeCreate(bo);
        Scene scene = MapstructUtils.convert(bo, Scene.class);
        sceneMapper.insert(scene);

        if (bo.getAbilityIds() != null && !bo.getAbilityIds().isEmpty()) {
            ArrayList<SceneAbility> sceneAbilities = new ArrayList<>();
            for (Long abilityId : bo.getAbilityIds()) {
                SceneAbility sceneAbility = new SceneAbility();
                sceneAbility.setSceneId(scene.getSceneId());
                sceneAbility.setAbilityId(abilityId);
                sceneAbilities.add(sceneAbility);
            }
            sceneAbilityMapper.insertBatch(sceneAbilities);
        }
        String key = String.join("::", "scene", "queryById", scene.getSceneId().toString());
        SceneVo sceneVo = MapstructUtils.convert(scene, SceneVo.class);
        sceneVo.setAbilityIds(bo.getAbilityIds());
        RedisUtils.setCacheObject(key, sceneVo, Duration.ofSeconds(60));
        return sceneVo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SceneVo update(SceneBo bo) {
        doBeforeUpdate(bo);
        Scene scene = MapstructUtils.convert(bo, Scene.class);
        sceneMapper.updateById(scene);
        sceneAbilityMapper.delete(new LambdaQueryWrapper<SceneAbility>().eq(SceneAbility::getSceneId, bo.getSceneId()));
        ArrayList<SceneAbility> sceneAbilities = new ArrayList<>();
        List<Long> abilityIds = bo.getAbilityIds();
        for (Long abilityId : abilityIds) {
            SceneAbility sceneAbility = new SceneAbility();
            sceneAbility.setSceneId(bo.getSceneId());
            sceneAbility.setAbilityId(abilityId);
            sceneAbilities.add(sceneAbility);
        }
        if (!sceneAbilities.isEmpty()) {
            sceneAbilityMapper.insertBatch(sceneAbilities);
        }
        String key = String.join("::", "scene", "queryById", bo.getSceneId().toString());
        SceneVo sceneVo = MapstructUtils.convert(scene, SceneVo.class);
        sceneVo.setAbilityIds(bo.getAbilityIds());
        RedisUtils.setCacheObject(key, sceneVo, Duration.ofSeconds(60));
        return sceneVo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Boolean deleteWithValidByIds(Collection<Long> ids, Boolean isValid) {
        if (isValid) {
            // 删除前可以添加校验逻辑
        }

        // 先删除场景能力关联关系
        LambdaQueryWrapper<SceneAbility> saqw = Wrappers.lambdaQuery();
        saqw.in(SceneAbility::getSceneId, ids);
        sceneAbilityMapper.delete(saqw);

        // 再删除场景
        return sceneMapper.deleteBatchIds(ids) > 0;
    }

    @Override
    public List<SceneAbilityVo> selectSceneAbilityListBySceneId(Long sceneId) {
        // todo 频率较高使用缓存
//        String key = String.join(":", "scene_ability", "selectSceneAbilityListBySceneId", String.valueOf(sceneId));

//        RedisUtils.hasKey()


        LambdaQueryWrapper<SceneAbility> lqw = Wrappers.lambdaQuery();
        lqw.eq(SceneAbility::getSceneId, sceneId);
        return sceneAbilityMapper.selectVoList(lqw);
    }

    @Override
    public List<SceneAbilityVo> selectSceneAbilityListByAbilityId(Long abilityId) {
        LambdaQueryWrapper<SceneAbility> lqw = Wrappers.lambdaQuery();
        lqw.eq(SceneAbility::getAbilityId, abilityId);
        return sceneAbilityMapper.selectVoList(lqw);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Boolean batchSaveSceneAbility(Long sceneId, List<SceneAbilityBo> sceneAbilityBoList) {
        // 先删除原有的关系
        LambdaQueryWrapper<SceneAbility> deleteWrapper = Wrappers.lambdaQuery();
        deleteWrapper.eq(SceneAbility::getSceneId, sceneId);
        sceneAbilityMapper.delete(deleteWrapper);

        // 批量插入新的关系
        if (sceneAbilityBoList != null && !sceneAbilityBoList.isEmpty()) {
            List<SceneAbility> sceneAbilities = sceneAbilityBoList.stream()
                .map(sceneAbilityBo -> BeanUtil.copyProperties(sceneAbilityBo, SceneAbility.class))
                .collect(Collectors.toList());

            sceneAbilityMapper.insertBatch(sceneAbilities);
        }

        return true;
    }

    @Override
    public Boolean deleteSceneAbilityBySceneId(Long sceneId) {
        LambdaQueryWrapper<SceneAbility> lqw = Wrappers.lambdaQuery();
        lqw.eq(SceneAbility::getSceneId, sceneId);
        return sceneAbilityMapper.delete(lqw) > 0;
    }

    @Override
    public Set<Long> getModelVersionIdsBySceneIds(List<Long> sceneIdList) {

        if (sceneIdList == null || sceneIdList.isEmpty()) {
            return null;
        }

        String key = String.join(":", "scene_ability", "getModelVersionIdsBySceneIds", sceneIdList.toString());
        if (RedisUtils.hasKey(key)) {
            return RedisUtils.getCacheObject(key);
        }

        // 存储需要处理的模型ID集合
        Set<Long> modelVersionIds = new HashSet<>();

        // 遍历场景，获取场景关联的能力
        for (Long sceneId : sceneIdList) {

            try {
                // 获取场景关联的能力列表
                List<SceneAbilityVo> sceneAbilities = selectSceneAbilityListBySceneId(sceneId);
                log.debug("场景关联的能力数量: sceneId={}, abilityCount={}", sceneId, sceneAbilities.size());

                // 遍历能力，通过能力->服务->标签->模型的路径获取模型ID
                for (SceneAbilityVo sceneAbility : sceneAbilities) {
                    Long abilityId = sceneAbility.getAbilityId();

                    // 通过能力ID获取服务列表
                    List<AbilityServerVo> abilityServers = abilityService.selectAbilityServerListByAbilityId(abilityId);
                    log.debug("能力关联的服务数量: abilityId={}, serverCount={}", abilityId, abilityServers.size());
                    // 遍历服务，获取标签
                    for (AbilityServerVo abilityServer : abilityServers) {
                        Long serverId = abilityServer.getServerId();

                        ServerVo serverVo = serverService.selectServerById(serverId);
                        if (serverVo == null) {
                            continue;
                        }

                        // 通过服务ID获取标签列表
                        List<ServerLabelVo> serverLabels = serverLabelService.selectServerLabelListByServerId(serverId, serverVo.getType());
                        log.debug("服务关联的标签数量: serverId={}, labelCount={}", serverId, serverLabels.size());

                        // 遍历标签，获取模型ID
                        for (ServerLabelVo serverLabel : serverLabels) {
                            LabelVo labelVo = labelService.selectLabelById(serverLabel.getLabelId());
                            ModelVo modelVo = modelService.selectModelById(labelVo.getModelId());
                            List<Long> mvIdList = modelVo.getEnableMvIdList();
                            modelVersionIds.addAll(mvIdList);
                        }
                        log.debug("找到模型版本ID列表:{} ", modelVersionIds);
                    }
                }

            } catch (Exception e) {
                log.error("获取场景关联能力失败: sceneId={}", sceneId, e);
            }
        }

        if (!modelVersionIds.isEmpty()) {
            RedisUtils.setCacheObject(key, modelVersionIds, Duration.ofSeconds(60));
        }

        return modelVersionIds;
    }

    @Override
    public Set<Long> getModelIdsBySceneIds(List<Long> sceneIdList) {
        if (sceneIdList == null || sceneIdList.isEmpty()) {
            return null;
        }

        String key = String.join(":", "scene_ability", "getModelIdsBySceneIds", sceneIdList.toString());
        if (RedisUtils.hasKey(key)) {
            return RedisUtils.getCacheObject(key);
        }

        // 存储需要处理的模型ID集合
        Set<Long> modelIds = new HashSet<>();

        // 遍历场景，获取场景关联的能力
        for (Long sceneId : sceneIdList) {

            try {
                // 获取场景关联的能力列表
                List<SceneAbilityVo> sceneAbilities = selectSceneAbilityListBySceneId(sceneId);
                log.debug("场景关联的能力数量: sceneId={}, abilityCount={}", sceneId, sceneAbilities.size());

                // 遍历能力，通过能力->服务->标签->模型的路径获取模型ID
                for (SceneAbilityVo sceneAbility : sceneAbilities) {
                    Long abilityId = sceneAbility.getAbilityId();

                    // 通过能力ID获取服务列表
                    List<AbilityServerVo> abilityServers = abilityService.selectAbilityServerListByAbilityId(abilityId);
                    log.debug("能力关联的服务数量: abilityId={}, serverCount={}", abilityId, abilityServers.size());
                    // 遍历服务，获取标签
                    for (AbilityServerVo abilityServer : abilityServers) {
                        Long serverId = abilityServer.getServerId();

                        ServerVo serverVo = serverService.selectServerById(serverId);
                        if (serverVo == null) {
                            continue;
                        }

                        // 通过服务ID获取标签列表
                        List<ServerLabelVo> serverLabels = serverLabelService.selectServerLabelListByServerId(serverId, serverVo.getType());
                        log.debug("服务关联的标签数量: serverId={}, labelCount={}", serverId, serverLabels.size());

                        // 遍历标签，获取模型ID
                        for (ServerLabelVo serverLabel : serverLabels) {
                            LabelVo labelVo = labelService.selectLabelById(serverLabel.getLabelId());
                            ModelVo modelVo = modelService.selectModelById(labelVo.getModelId());
                            modelIds.add(modelVo.getModelId());
                        }
                        log.debug("找到模型ID列表:{} ", modelIds);
                    }
                }

            } catch (Exception e) {
                log.error("获取场景关联能力失败: sceneId={}", sceneId, e);
            }
        }

        if (!modelIds.isEmpty()) {
            RedisUtils.setCacheObject(key, modelIds, Duration.ofSeconds(60));
        }

        return modelIds;
    }

    @Override
    public List<SceneVo> getEnableScenesByCameraId(String cameraId) {
        List<Long> sceneIds = cameraSceneService.selectSceneListByCameraId(cameraId).stream().map(CameraSceneVo::getSceneId).toList();
        return sceneMapper.selectVoList(Wrappers.<Scene>lambdaQuery().eq(Scene::getStatus, SceneStatus.ENABLE).in(Scene::getSceneId, sceneIds));
    }

    @Override
    public String existsPluginizedScenes(List<Long> sceneIds) {
        if (sceneIds == null || sceneIds.isEmpty()) {
            return null;
        }

        String key = String.join(":", "scene", "existsPluginizedScenes", sceneIds.toString());

        if (RedisUtils.hasKey(key)) {
            return RedisUtils.getCacheObject(key);
        }

        List<Scene> scenes = sceneMapper.selectList(Wrappers.<Scene>lambdaQuery().in(Scene::getSceneId, sceneIds));

        Optional<Scene> optional = scenes.stream().filter(scene -> scene.getPluginCode() != null && !scene.getPluginCode().isEmpty()).findFirst();

        if (optional.isPresent()){
            RedisUtils.setCacheObject(key, optional.get().getPluginCode(), Duration.ofSeconds(60));
            return optional.get().getPluginCode();
        }

        return null;
    }

    @Override
    public void updateStatus(Long sceneId, SceneStatus sceneStatus) {
        sceneMapper.update(null, Wrappers.lambdaUpdate(Scene.class)
            .eq(Scene::getSceneId, sceneId)
            .set(Scene::getStatus, sceneStatus));
    }

    /**
     * 构建查询条件
     */
    private LambdaQueryWrapper<Scene> buildQueryWrapper(SceneBo bo) {
        LambdaQueryWrapper<Scene> lqw = Wrappers.lambdaQuery();
        lqw.like(org.dromara.common.core.utils.StringUtils.isNotBlank(bo.getCode()), Scene::getCode, bo.getCode());
        lqw.like(org.dromara.common.core.utils.StringUtils.isNotBlank(bo.getName()), Scene::getName, bo.getName());
//        lqw.eq(bo.getAnalyzeType() != null, Scene::getAnalyzeType, bo.getAnalyzeType());
        lqw.like(org.dromara.common.core.utils.StringUtils.isNotBlank(bo.getDescription()), Scene::getDescription, bo.getDescription());
        lqw.eq(bo.getBindCameraCount() != null, Scene::getBindCameraCount, bo.getBindCameraCount());
        lqw.eq(bo.getStatus() != null, Scene::getStatus, bo.getStatus());
        lqw.orderByDesc(Scene::getCreateTime);
        return lqw;
    }

    /**
     * 插入前的数据校验
     */
    private void doBeforeCreate(SceneBo bo) {
        doCheck(bo);
    }

    /**
     * 更新前的数据校验
     */
    private void doBeforeUpdate(SceneBo bo) {
        doCheck(bo);
    }

    private void doCheck(SceneBo bo) {
        if (CollectionUtil.isNotEmpty(bo.getAbilityIds())){

        }
        // 如果是服务创建类型（非插件创建），校验场景配置的能力列表中模型类型必须相同
        if (bo.getSceneType() == null || bo.getSceneType() == SceneType.SERVICE) {
            List<Long> abilityIds = bo.getAbilityIds();
            if (abilityIds != null && !abilityIds.isEmpty()) {
                HashSet<ModelType> typeSet = new HashSet<>();
                for (Long abilityId : abilityIds) {
                    // 通过能力ID获取服务列表
                    List<AbilityServerVo> abilityServers = abilityService.selectAbilityServerListByAbilityId(abilityId);

                    // 遍历服务，获取标签
                    for (AbilityServerVo abilityServer : abilityServers) {
                        Long serverId = abilityServer.getServerId();
                        ServerVo serverVo = serverService.selectServerById(serverId);
                        if (serverVo == null) {
                            continue;
                        }

                        // 通过服务ID获取标签列表
                        List<ServerLabelVo> serverLabels = serverLabelService.selectServerLabelListByServerId(serverId, serverVo.getType());

                        // 遍历标签，获取模型
                        for (ServerLabelVo serverLabel : serverLabels) {
                            LabelVo labelVo = labelService.selectLabelById(serverLabel.getLabelId());
                            ModelVo modelVo = modelService.selectModelById(labelVo.getModelId());
                            if (modelVo != null) {
                                typeSet.add(modelVo.getType());
                            }
                        }
                    }
                }

                // 校验模型类型一致性
                if (typeSet.size() > 1) {
                    throw new RuntimeException("场景配置的能力列表中所使用到的模型类型必须相同");
                }
            }
        }
    }
}
