package org.dromara.idp.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.dromara.common.core.utils.DateUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.idp.domain.PluginIdp;
import org.dromara.idp.domain.bo.PluginIdpBo;
import org.dromara.idp.domain.vo.PluginIdpVo;
import org.dromara.idp.mapper.PluginIdpMapper;
import org.dromara.idp.plugin.impl.IntrusionDetectionPlugin;
import org.dromara.idp.service.IPluginIdpService;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

/**
 * PluginIdpServiceImpl实现类
 *
 * @author zhanggaoxue
 * @since 2025-11-25
 */
@Service
public class PluginIdpServiceImpl implements IPluginIdpService {

    private final PluginIdpMapper pluginIdpMapper;

    @Lazy
    public PluginIdpServiceImpl(PluginIdpMapper pluginIdpMapper) {
        this.pluginIdpMapper = pluginIdpMapper;
    }

    /**
     * 根据摄像头ID查询围栏信息
     *
     * @param cameraId 摄像头ID
     * @return 围栏信息列表
     */
    @Override
    public List<PluginIdpVo> selectByCameraId(String cameraId) {
        String key = String.join(":", "intrusion-detection-plugin", "selectByCameraId", cameraId);

        if (RedisUtils.hasKey(key)) {
            return RedisUtils.getCacheObject(key);
        }

        List<PluginIdpVo> list = pluginIdpMapper.selectList(Wrappers.<PluginIdp>lambdaQuery().eq(PluginIdp::getCameraId, cameraId))
            .stream()
            .map(pluginIdp -> {
                PluginIdpVo vo = new PluginIdpVo();
                vo.setIdpId(pluginIdp.getIdpId());
                vo.setCameraId(pluginIdp.getCameraId());
                vo.setCreateTime(pluginIdp.getCreateTime());
                vo.setUpdateTime(pluginIdp.getUpdateTime());
                vo.setFenceInfo(JsonUtils.parseArray(pluginIdp.getFenceInfo(), IntrusionDetectionPlugin.FencePoint.class));
                return vo;
            }).collect(Collectors.toList());

        RedisUtils.setCacheObject(key, list, Duration.ofSeconds(60));

        return list;
    }

    /**
     * 新增围栏信息
     *
     * @param bo 围栏信息
     * @return 结果
     */
    @Override
    public Boolean insert(PluginIdpBo bo) {
        PluginIdp entity = new PluginIdp();
        entity.setCameraId(bo.getCameraId());
        entity.setFenceInfo(JsonUtils.toJsonString(bo.getFenceInfo()));
        return pluginIdpMapper.insert(entity) > 0;
    }

    /**
     * 更新围栏信息
     *
     * @param bo 围栏信息
     * @return 结果
     */
    @Override
    public Boolean update(PluginIdpBo bo) {
        return pluginIdpMapper.update(null, Wrappers.<PluginIdp>lambdaUpdate()
            .eq(PluginIdp::getIdpId, bo.getIdpId())
            .set(PluginIdp::getCameraId, bo.getCameraId())
            .set(PluginIdp::getFenceInfo, JsonUtils.toJsonString(bo.getFenceInfo()))
            .set(PluginIdp::getUpdateTime, DateUtils.getNowDate())) > 0;
    }

    /**
     * 删除围栏信息
     *
     * @param idpId 围栏ID
     * @return 结果
     */
    @Override
    public Boolean deleteById(Long idpId) {
        return pluginIdpMapper.deleteById(idpId) > 0;
    }
}
