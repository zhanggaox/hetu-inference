package org.dromara.idp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.utils.DateUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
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
@Slf4j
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

        // 先检查Redis中是否有该键
        if (RedisUtils.hasKey(key)) {
            try {
                // 获取JSON字符串形式的缓存数据
                String jsonString = RedisUtils.getCacheObject(key);
                if (jsonString != null && !jsonString.isEmpty()) {
                    // 将JSON字符串解析为PluginIdpVo列表
                    return JsonUtils.parseArray(jsonString, PluginIdpVo.class);
                }
            } catch (Exception e) {
                // 如果解析出错，记录日志并继续查询数据库
                log.error("Error parsing cached data for key: {}, error: {}", key, e.getMessage());
                // 删除有问题的缓存
                RedisUtils.deleteObject(key);
            }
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

        // 将对象列表转换为JSON字符串进行缓存
        RedisUtils.setCacheObject(key, JsonUtils.toJsonString(list), Duration.ofSeconds(60));

        return list;
    }

    @Override
    public PluginIdpVo selectVoById(Long idpId) {
        PluginIdp pluginIdp = pluginIdpMapper.selectById(idpId);
        PluginIdpVo vo = new PluginIdpVo();
        vo.setIdpId(pluginIdp.getIdpId());
        vo.setCameraId(pluginIdp.getCameraId());
        vo.setCreateTime(pluginIdp.getCreateTime());
        vo.setUpdateTime(pluginIdp.getUpdateTime());
        vo.setFenceInfo(JsonUtils.parseArray(pluginIdp.getFenceInfo(), IntrusionDetectionPlugin.FencePoint.class));
        return vo;
    }

    /**
     * 新增围栏信息
     *
     * @param bo 围栏信息
     * @return 结果
     */
    @Override
    public Boolean insert(PluginIdpBo bo) {
        // todo 围栏信息固定采样640*360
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

    @Override
    public TableDataInfo<PluginIdpVo> queryPageList(PluginIdpBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<PluginIdp> lqw = new LambdaQueryWrapper<PluginIdp>().eq(StringUtils.isNotEmpty(bo.getCameraId()), PluginIdp::getCameraId, bo.getCameraId());
        Page<PluginIdpVo> result = pluginIdpMapper.selectVoPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }

    @Override
    public List<PluginIdpVo> selectVoList() {
        List<PluginIdp> entities = pluginIdpMapper.selectList(Wrappers.<PluginIdp>lambdaQuery().orderByDesc(PluginIdp::getCreateTime));
        return entities.stream().map(this::entityToVo).collect(Collectors.toList());
    }

    private PluginIdpVo entityToVo(PluginIdp entity) {
        PluginIdpVo vo = new PluginIdpVo();
        vo.setIdpId(entity.getIdpId());
        vo.setCameraId(entity.getCameraId());
        vo.setCreateTime(entity.getCreateTime());
        vo.setUpdateTime(entity.getUpdateTime());
        vo.setFenceInfo(JsonUtils.parseArray(entity.getFenceInfo(), IntrusionDetectionPlugin.FencePoint.class));
        return vo;
    }
}
