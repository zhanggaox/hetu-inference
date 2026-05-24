package org.dromara.ai.service.impl;

import cn.hutool.core.lang.Assert;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.Ability;
import org.dromara.ai.domain.AbilityServer;
import org.dromara.ai.domain.Server;
import org.dromara.ai.domain.bo.AbilityBo;
import org.dromara.ai.domain.vo.*;
import org.dromara.ai.enumeration.ModelType;
import org.dromara.ai.mapper.AbilityMapper;
import org.dromara.ai.mapper.AbilityServerMapper;
import org.dromara.ai.mapper.ServerMapper;
import org.dromara.ai.service.*;
import org.dromara.common.core.utils.MapstructUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.redis.utils.RedisUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * AbilityServiceImpl
 *
 * @author zhanggaoxue
 * @since 2025-09-10 10:48:19
 */
@Service
@RequiredArgsConstructor
public class AbilityServiceImpl implements IAbilityService {

    private final AbilityMapper abilityMapper;
    private final AbilityServerMapper abilityServerMapper;
    private final IServerLabelService serverLabelService;
    private final IServerService serverService;
    private final ILabelService labelService;
    private final IModelService modelService;
    private final ServerMapper serverMapper;

    @Override
    public AbilityVo queryById(Long abilityId) {
        AbilityVo abilityVo = abilityMapper.selectVoById(abilityId);
        List<AbilityServer> abilityServers = abilityServerMapper.selectList(new LambdaQueryWrapper<AbilityServer>().eq(AbilityServer::getAbilityId, abilityId));
        List<Long> serviceIdList = abilityServers.stream().map(AbilityServer::getServerId).toList();
        abilityVo.setServerIds(serviceIdList);
        return abilityVo;
    }

    @Override
    public TableDataInfo<AbilityVo> queryPageList(AbilityBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<Ability> lqw = buildQueryWrapper(bo);
        Page<AbilityVo> result = abilityMapper.selectVoPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }

    @Override
    public List<AbilityVo> queryList(AbilityBo bo) {
        LambdaQueryWrapper<Ability> lqw = buildQueryWrapper(bo);
        return abilityMapper.selectVoList(lqw);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AbilityVo insert(AbilityBo bo) {
        doBeforeCreated(bo);
        Ability ability = MapstructUtils.convert(bo, Ability.class);
        int result = abilityMapper.insert(ability);

        // 如果能力创建成功，且有关联的服务，则保存能力服务关系
        if (result > 0 && bo.getServerIds() != null && !bo.getServerIds().isEmpty()) {
            saveAbilityServerRelation(ability.getAbilityId(), bo.getServerIds());
        }

        return MapstructUtils.convert(ability, AbilityVo.class);

    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AbilityVo update(AbilityBo bo) {
        doBeforeUpdate(bo);
        Ability ability = MapstructUtils.convert(bo, Ability.class);
        int result = abilityMapper.updateById(ability);

        // 如果能力更新成功，且有关联的服务，则更新能力服务关系
        if (result > 0 && bo.getServerIds() != null) {
            saveAbilityServerRelation(ability.getAbilityId(), bo.getServerIds());
        }

        return MapstructUtils.convert(ability, AbilityVo.class);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Boolean deleteWithValidByIds(Collection<Long> ids, Boolean isValid) {
        if (isValid) {
            // 删除前可以添加校验逻辑
        }

        // 先删除能力服务关联关系
        LambdaQueryWrapper<AbilityServer> asqw = Wrappers.lambdaQuery();
        asqw.in(AbilityServer::getAbilityId, ids);
        abilityServerMapper.delete(asqw);

        // 再删除能力
        return abilityMapper.deleteBatchIds(ids) > 0;
    }

    @Override
    public List<Long> selectServerIdsByAbilityId(Long abilityId) {
        LambdaQueryWrapper<AbilityServer> lqw = Wrappers.lambdaQuery();
        lqw.eq(AbilityServer::getAbilityId, abilityId);
        List<AbilityServer> abilityServers = abilityServerMapper.selectList(lqw);
        return abilityServers.stream()
            .map(AbilityServer::getServerId)
            .collect(Collectors.toList());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Boolean saveAbilityServerRelation(Long abilityId, List<Long> serverIds) {
        // 先删除原有的关系
        LambdaQueryWrapper<AbilityServer> deleteWrapper = Wrappers.lambdaQuery();
        deleteWrapper.eq(AbilityServer::getAbilityId, abilityId);
        abilityServerMapper.delete(deleteWrapper);

        // 批量插入新的关系
        if (serverIds != null && !serverIds.isEmpty()) {
            List<AbilityServer> abilityServers = serverIds.stream()
                .map(serverId -> {
                    AbilityServer abilityServer = new AbilityServer();
                    abilityServer.setAbilityId(abilityId);
                    abilityServer.setServerId(serverId);
                    return abilityServer;
                })
                .collect(Collectors.toList());

            abilityServerMapper.insertBatch(abilityServers);
        }

        return true;
    }

    @Override
    public List<AbilityServerVo> selectAbilityServerListByAbilityId(Long abilityId) {
        // 频率较高，使用缓存
        String key = String.join(":", "ability_server", "selectAbilityServerListByAbilityId", abilityId.toString());
        if (RedisUtils.hasKey(key)) {
            return RedisUtils.getCacheObject(key);
        }


        LambdaQueryWrapper<AbilityServer> lqw = Wrappers.lambdaQuery();
        lqw.eq(AbilityServer::getAbilityId, abilityId);
        List<AbilityServerVo> serverVos = abilityServerMapper.selectVoList(lqw);

        RedisUtils.setCacheObject(key, serverVos, Duration.ofSeconds(60));

        return serverVos;
    }

    /**
     * 构建查询条件
     */
    private LambdaQueryWrapper<Ability> buildQueryWrapper(AbilityBo abilityBo) {
        LambdaQueryWrapper<Ability> lqw = new LambdaQueryWrapper<>();
        lqw.like(StringUtils.isNotBlank(abilityBo.getCode()), Ability::getCode, abilityBo.getCode());
        lqw.like(StringUtils.isNotBlank(abilityBo.getName()), Ability::getName, abilityBo.getName());
        lqw.eq(Objects.nonNull(abilityBo.getStatus()), Ability::getStatus, abilityBo.getStatus());
        lqw.like(StringUtils.isNotBlank(abilityBo.getDescription()), Ability::getDescription, abilityBo.getDescription());
        return lqw.orderByDesc(Ability::getCreateTime);
    }

    /**
     * 插入前的数据校验
     */
    private void doBeforeCreated(AbilityBo bo) {
        doCheck(bo);

    }

    /**
     * 更新前的数据校验
     */
    private void doBeforeUpdate(AbilityBo bo) {
        doCheck(bo);
    }

    private void doCheck(AbilityBo bo) {
        //校验服务是否都存在
        Long serverCount = serverMapper.selectCount(new LambdaQueryWrapper<Server>().in(Server::getServerId, bo.getServerIds()));
        Assert.isFalse(serverCount != bo.getServerIds().size(), "存在无效的服务");
        List<Long> serverIds = bo.getServerIds();
        if (serverIds != null && !serverIds.isEmpty()) {
            HashSet<ModelType> typeSet = new HashSet<>();
            for (ServerVo serverVo : serverService.selectServerListByIds(serverIds)) {
                // 通过服务ID获取标签列表
                List<ServerLabelVo> serverLabels = serverLabelService.selectServerLabelListByServerId(serverVo.getServerId(), serverVo.getType());

                // 遍历标签，获取模型ID
                for (ServerLabelVo serverLabel : serverLabels) {
                    LabelVo labelVo = labelService.selectLabelById(serverLabel.getLabelId());
                    ModelVo modelVo = modelService.selectModelById(labelVo.getModelId());
                    // 模型类型一致性校验
                    typeSet.add(modelVo.getType());
                }
            }
            Assert.isFalse(typeSet.size() > 1, "模型类型不一致");
        }
    }
}
