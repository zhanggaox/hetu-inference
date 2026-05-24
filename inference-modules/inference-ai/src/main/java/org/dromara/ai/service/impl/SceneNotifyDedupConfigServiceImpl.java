package org.dromara.ai.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.SceneNotifyDedupConfig;
import org.dromara.ai.mapper.SceneNotifyDedupConfigMapper;
import org.dromara.ai.runtime.DedupSceneConfig;
import org.dromara.ai.service.ISceneNotifyDedupConfigService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 场景告警去重配置Service实现
 *
 * @author zhanggaoxue
 * @since 2026-04-24
 */
@Slf4j
@RequiredArgsConstructor
@Service
public class SceneNotifyDedupConfigServiceImpl implements ISceneNotifyDedupConfigService {

    private final SceneNotifyDedupConfigMapper configMapper;

    /**
     * 运行时配置缓存: sceneId -> DedupSceneConfig
     */
    private final ConcurrentHashMap<Long, DedupSceneConfig> runtimeConfigCache = new ConcurrentHashMap<>();

    @Override
    public SceneNotifyDedupConfig getBySceneId(Long sceneId) {
        if (sceneId == null) {
            return null;
        }
        LambdaQueryWrapper<SceneNotifyDedupConfig> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(SceneNotifyDedupConfig::getSceneId, sceneId);
        return configMapper.selectOne(wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean saveOrUpdateConfig(SceneNotifyDedupConfig config) {
        if (config == null || config.getSceneId() == null) {
            return false;
        }

        // 参数校验和范围修正
        validateAndClamp(config);

        SceneNotifyDedupConfig existing = getBySceneId(config.getSceneId());
        boolean result;
        
        if (existing != null) {
            config.setId(existing.getId());
            result = configMapper.updateById(config) > 0;
        } else {
            result = configMapper.insert(config) > 0;
        }

        if (result) {
            // 更新缓存
            refreshSingleConfig(config.getSceneId());
            log.info("场景去重配置保存成功: sceneId={}, enabled={}", 
                config.getSceneId(), config.getEnabled());
        }

        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteBySceneId(Long sceneId) {
        if (sceneId == null) {
            return false;
        }

        LambdaQueryWrapper<SceneNotifyDedupConfig> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(SceneNotifyDedupConfig::getSceneId, sceneId);
        int deleted = configMapper.delete(wrapper);

        if (deleted > 0) {
            // 清除缓存
            runtimeConfigCache.remove(sceneId);
            log.info("场景去重配置删除成功: sceneId={}", sceneId);
        }

        return deleted > 0;
    }

    @Override
    public List<SceneNotifyDedupConfig> listEnabledConfigs() {
        LambdaQueryWrapper<SceneNotifyDedupConfig> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(SceneNotifyDedupConfig::getEnabled, true);
        return configMapper.selectList(wrapper);
    }

    @Override
    public DedupSceneConfig convertToRuntimeConfig(SceneNotifyDedupConfig dbConfig) {
        if (dbConfig == null) {
            return null;
        }

        DedupSceneConfig runtime = new DedupSceneConfig();
        runtime.setEnabled(dbConfig.getEnabled() != null ? dbConfig.getEnabled() : true);
        runtime.setExpireMs(dbConfig.getExpireMs() != null ? dbConfig.getExpireMs() : 1800000L);
        runtime.setPendingExpireMs(dbConfig.getPendingExpireMs() != null ? dbConfig.getPendingExpireMs() : 5000L);
        runtime.setMaxEntries(dbConfig.getMaxEntries() != null ? dbConfig.getMaxEntries() : 5000);
        runtime.setTrackerType(dbConfig.getTrackerType() != null ? dbConfig.getTrackerType() : "bytetrack");
        runtime.setTrackerIouThreshold(dbConfig.getTrackerIouThreshold() != null ? dbConfig.getTrackerIouThreshold() : 0.30);
        runtime.setTrackerMaxLostFrames(dbConfig.getTrackerMaxLostFrames() != null ? dbConfig.getTrackerMaxLostFrames() : 60);
        runtime.setTrackerHighConf(dbConfig.getTrackerHighConf() != null ? dbConfig.getTrackerHighConf() : 0.50);
        runtime.setTrackerLowConf(dbConfig.getTrackerLowConf() != null ? dbConfig.getTrackerLowConf() : 0.10);

        runtime.validateAndClamp();
        return runtime;
    }

    @Override
    public void refreshCache() {
        log.info("开始刷新场景去重配置缓存...");
        
        // 清空旧缓存
        runtimeConfigCache.clear();

        // 加载所有配置
        List<SceneNotifyDedupConfig> allConfigs = configMapper.selectList(null);
        for (SceneNotifyDedupConfig dbConfig : allConfigs) {
            DedupSceneConfig runtime = convertToRuntimeConfig(dbConfig);
            if (runtime != null) {
                runtimeConfigCache.put(dbConfig.getSceneId(), runtime);
            }
        }

        log.info("场景去重配置缓存刷新完成: total={}", runtimeConfigCache.size());
    }

    @Override
    public DedupSceneConfig getRuntimeConfig(Long sceneId) {
        if (sceneId == null) {
            return null;
        }
        return runtimeConfigCache.get(sceneId);
    }

    /**
     * 刷新单个场景的配置缓存
     */
    private void refreshSingleConfig(Long sceneId) {
        SceneNotifyDedupConfig dbConfig = getBySceneId(sceneId);
        if (dbConfig != null) {
            DedupSceneConfig runtime = convertToRuntimeConfig(dbConfig);
            runtimeConfigCache.put(sceneId, runtime);
        } else {
            runtimeConfigCache.remove(sceneId);
        }
    }

    /**
     * 参数校验和范围修正
     */
    private void validateAndClamp(SceneNotifyDedupConfig config) {
        if (config.getExpireMs() == null || config.getExpireMs() < 0) {
            config.setExpireMs(1800000L);
        }
        if (config.getPendingExpireMs() == null || config.getPendingExpireMs() < 0) {
            config.setPendingExpireMs(5000L);
        }
        if (config.getMaxEntries() == null || config.getMaxEntries() < 100) {
            config.setMaxEntries(5000);
        }
        if (config.getTrackerIouThreshold() == null) {
            config.setTrackerIouThreshold(0.30);
        }
        if (config.getTrackerIouThreshold() < 0.01) {
            config.setTrackerIouThreshold(0.01);
        }
        if (config.getTrackerIouThreshold() > 0.95) {
            config.setTrackerIouThreshold(0.95);
        }
        if (config.getTrackerMaxLostFrames() == null || config.getTrackerMaxLostFrames() < 1) {
            config.setTrackerMaxLostFrames(60);
        }
        if (config.getTrackerHighConf() == null) {
            config.setTrackerHighConf(0.50);
        }
        if (config.getTrackerHighConf() < 0.0) {
            config.setTrackerHighConf(0.0);
        }
        if (config.getTrackerHighConf() > 1.0) {
            config.setTrackerHighConf(1.0);
        }
        if (config.getTrackerLowConf() == null) {
            config.setTrackerLowConf(0.10);
        }
        if (config.getTrackerLowConf() < 0.0) {
            config.setTrackerLowConf(0.0);
        }
        if (config.getTrackerLowConf() > 1.0) {
            config.setTrackerLowConf(1.0);
        }
        if (config.getTrackerType() == null || config.getTrackerType().trim().isEmpty()) {
            config.setTrackerType("bytetrack");
        }
    }
}
