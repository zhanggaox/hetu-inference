package org.dromara.ai.service;

import org.dromara.ai.domain.SceneNotifyDedupConfig;
import org.dromara.ai.runtime.DedupSceneConfig;

import java.util.List;

/**
 * 场景告警去重配置Service
 *
 * @author zhanggaoxue
 * @since 2026-04-24
 */
public interface ISceneNotifyDedupConfigService {

    /**
     * 查询场景的去重配置
     *
     * @param sceneId 场景ID
     * @return 去重配置，未配置返回null
     */
    SceneNotifyDedupConfig getBySceneId(Long sceneId);

    /**
     * 保存或更新场景去重配置
     *
     * @param config 配置对象
     * @return 是否成功
     */
    boolean saveOrUpdateConfig(SceneNotifyDedupConfig config);

    /**
     * 删除场景去重配置
     *
     * @param sceneId 场景ID
     * @return 是否成功
     */
    boolean deleteBySceneId(Long sceneId);

    /**
     * 查询所有启用的去重配置
     *
     * @return 配置列表
     */
    List<SceneNotifyDedupConfig> listEnabledConfigs();

    /**
     * 转换为运行时配置对象
     *
     * @param dbConfig 数据库配置
     * @return 运行时配置
     */
    DedupSceneConfig convertToRuntimeConfig(SceneNotifyDedupConfig dbConfig);

    /**
     * 刷新缓存（配置变更后调用）
     */
    void refreshCache();

    /**
     * 获取运行时配置（带缓存，供VideoPipelineOrchestrator调用）
     *
     * @param sceneId 场景ID
     * @return 运行时配置，未配置返回null
     */
    DedupSceneConfig getRuntimeConfig(Long sceneId);
}
