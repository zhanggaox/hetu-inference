package org.dromara.ai.service;

import org.dromara.ai.domain.bo.SceneBo;
import org.dromara.ai.domain.bo.SceneAbilityBo;
import org.dromara.ai.domain.vo.SceneAbilityVo;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.enumeration.SceneStatus;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.mybatis.core.page.PageQuery;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * 场景服务接口
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
public interface ISceneService {

    /**
     * 查询场景管理
     */
    SceneVo queryById(Long sceneId);

    /**
     * 查询场景管理列表
     */
    TableDataInfo<SceneVo> queryPageList(SceneBo bo, PageQuery pageQuery);

    /**
     * 查询场景管理列表
     */
    List<SceneVo> queryList(SceneBo bo);

    /**
     * 新增场景管理
     */
    SceneVo insert(SceneBo bo);

    /**
     * 修改场景管理
     */
    SceneVo update(SceneBo bo);

    /**
     * 批量删除场景管理
     */
    Boolean deleteWithValidByIds(Collection<Long> ids, Boolean isValid);

    /**
     * 根据场景ID查询能力列表
     *
     * @param sceneId 场景ID
     * @return 能力列表
     */
    List<SceneAbilityVo> selectSceneAbilityListBySceneId(Long sceneId);

    /**
     * 根据能力ID查询场景列表
     *
     * @param abilityId 能力ID
     * @return 场景列表
     */
    List<SceneAbilityVo> selectSceneAbilityListByAbilityId(Long abilityId);

    /**
     * 批量保存场景能力关系
     *
     * @param sceneId 场景ID
     * @param sceneAbilityBoList 场景能力关系列表
     * @return 结果
     */
    Boolean batchSaveSceneAbility(Long sceneId, List<SceneAbilityBo> sceneAbilityBoList);

    /**
     * 删除场景能力关系
     *
     * @param sceneId 场景ID
     * @return 结果
     */
    Boolean deleteSceneAbilityBySceneId(Long sceneId);

    /**
     * 根据场景ID列表获取模型版本ID列表
     * @param sceneIdList
     * @return
     */
    Set<Long> getModelVersionIdsBySceneIds(List<Long> sceneIdList);

    /**
     * 根据场景ID列表获取模型ID列表
     * @param sceneIdList
     * @return
     */
    Set<Long> getModelIdsBySceneIds(List<Long> sceneIdList);

    /**
     * 根据摄像头ID获取启用的场景列表
     * @param cameraId
     * @return
     */
    List<SceneVo> getEnableScenesByCameraId(String cameraId);

    /**
     * 检查场景列表中是否存在插件化场景
     * @param sceneIds
     * @return
     */
    String existsPluginizedScenes(List<Long> sceneIds);

    /**
     * 更新场景状态
     * @param sceneId
     * @param sceneStatus
     */
    void updateStatus(Long sceneId, SceneStatus sceneStatus);
}
