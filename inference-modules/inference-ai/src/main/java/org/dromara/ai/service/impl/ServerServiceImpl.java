package org.dromara.ai.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.Server;
import org.dromara.ai.domain.ServerLabel;
import org.dromara.ai.domain.bo.ServerBo;
import org.dromara.ai.domain.bo.ServerLabelBo;
import org.dromara.ai.domain.vo.*;
import org.dromara.ai.enumeration.ServerStatus;
import org.dromara.ai.enumeration.ServerType;
import org.dromara.ai.mapper.ServerLabelMapper;
import org.dromara.ai.mapper.ServerMapper;
import org.dromara.ai.service.*;
import org.dromara.common.core.utils.MapstructUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.redis.utils.RedisUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 服务服务实现类
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Slf4j
@Service
public class ServerServiceImpl implements IServerService {

    private final ServerMapper serverMapper;
    private final ServerLabelMapper serverLabelMapper;
    private final IServerLabelService serverLabelService;
    private final IAbilityService abilityService;
    private final ICameraSceneService cameraSceneService;
    private final ILabelService labelService;
    private final ISceneService sceneService;
    private final IModelVersionService modelVersionService;

    @Lazy
    public ServerServiceImpl(ServerMapper serverMapper, ServerLabelMapper serverLabelMapper, IServerLabelService serverLabelService, IAbilityService abilityService, ICameraSceneService cameraSceneService, ILabelService labelService, ISceneService sceneService, IModelVersionService modelVersionService) {
        this.serverMapper = serverMapper;
        this.serverLabelMapper = serverLabelMapper;
        this.serverLabelService = serverLabelService;
        this.abilityService = abilityService;
        this.cameraSceneService = cameraSceneService;
        this.labelService = labelService;
        this.sceneService = sceneService;
        this.modelVersionService = modelVersionService;
    }

    /**
     * 查询服务列表
     *
     * @param serverBo 服务业务对象
     * @return 服务列表
     */
    @Override
    public List<ServerVo> selectServerList(ServerBo serverBo) {
        LambdaQueryWrapper<Server> lqw = buildQueryWrapper(serverBo);
        return serverMapper.selectVoList(lqw);
    }

    /**
     * 根据ID查询服务
     *
     * @param serverId 服务ID
     * @return 服务
     */
    @Override
    public ServerVo selectServerById(Long serverId) {
        ServerVo serverVo = serverMapper.selectVoById(serverId);
        ServerLabel serverLabel = serverLabelMapper.selectOne(new LambdaQueryWrapper<ServerLabel>().eq(ServerLabel::getServerId, serverId));
        serverVo.setLabelId(serverLabel.getLabelId());
        return serverVo;
    }

    @Override
    public List<ServerVo> selectServerListByIds(List<Long> serverIds) {
        return serverMapper.selectVoList(Wrappers.<Server>lambdaQuery().in(Server::getServerId, serverIds));
    }

    /**
     * 根据编码查询服务
     *
     * @param code 服务编码
     * @return 服务
     */
    @Override
    public ServerVo selectServerByCode(String code) {
        LambdaQueryWrapper<Server> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Server::getCode, code);
        return serverMapper.selectVoOne(lqw);
    }

    /**
     * 根据标签ID查询服务
     *
     * @param labelId 标签ID
     * @return 服务
     */
    @Override
    public ServerVo queryByLabelId(Long labelId) {
        // 先通过标签ID查询服务标签关联记录
        LambdaQueryWrapper<ServerLabel> slqw = new LambdaQueryWrapper<>();
        slqw.eq(ServerLabel::getLabelId, labelId);
        ServerLabel serverLabel = serverLabelMapper.selectOne(slqw);

        if (serverLabel == null) {
            return null;
        }

        // 再通过服务ID查询服务信息
        return serverMapper.selectVoById(serverLabel.getServerId());
    }

    /**
     * 新增服务
     *
     * @param serverBo 服务业务对象
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ServerVo insertServer(ServerBo serverBo) {
        Server server = MapstructUtils.convert(serverBo, Server.class);
        validEntityBeforeInsert(server);
        Random random = new Random();
        String rgb = random.nextInt(256) + "," + random.nextInt(256) + "," + random.nextInt(256);
        server.setRgb(rgb);
        server.setType(serverBo.getType() == null ? ServerType.SINGLE : serverBo.getType());
        server.setStatus(server.getStatus() == null ? ServerStatus.ENABLE : server.getStatus());

        int result = serverMapper.insert(server);

        // 如果服务创建成功，且有标签关联信息，则保存服务标签关系
        if (result > 0) {
            // todo 目前为单服务创建关联关系，考虑复合服务是否创建，考虑是否存在冗余情况
            if (serverBo.getType().equals(ServerType.SINGLE)) {
                ServerLabelBo serverLabelBo = new ServerLabelBo();
                serverLabelBo.setServerId(server.getServerId());
                serverLabelBo.setLabelId(serverBo.getLabelId());
                serverLabelService.batchSaveServerLabel(server.getServerId(), Collections.singletonList(serverLabelBo));
            }
        }

        return MapstructUtils.convert(server, ServerVo.class);
    }

    /**
     * 修改服务
     *
     * @param serverBo 服务业务对象
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ServerVo updateServer(ServerBo serverBo) {
        Server server = MapstructUtils.convert(serverBo, Server.class);
        validEntityBeforeUpdate(server);
        int result = serverMapper.updateById(server);

        // 如果服务更新成功，且有标签关联信息，则更新服务标签关系
        if (result > 0 && serverBo.getChildList() != null) {
            ServerLabelBo serverLabelBo = new ServerLabelBo();
            serverLabelBo.setServerId(server.getServerId());
            serverLabelBo.setLabelId(serverBo.getLabelId());
            serverLabelService.batchSaveServerLabel(server.getServerId(), Collections.singletonList(serverLabelBo));
        }

        return MapstructUtils.convert(server, ServerVo.class);
    }

    /**
     * 删除服务
     *
     * @param serverId 服务ID
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteServerById(Long serverId) {
        // 先删除服务标签关联关系
        LambdaQueryWrapper<ServerLabel> slqw = new LambdaQueryWrapper<>();
        slqw.eq(ServerLabel::getServerId, serverId);
        serverLabelMapper.delete(slqw);

        // 再删除服务
        return serverMapper.deleteById(serverId) > 0;
    }

    /**
     * 批量删除服务
     *
     * @param serverIds 服务ID数组
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteServerByIds(Long[] serverIds) {
        // 先删除服务标签关联关系
        for (Long serverId : serverIds) {
            LambdaQueryWrapper<ServerLabel> slqw = new LambdaQueryWrapper<>();
            slqw.eq(ServerLabel::getServerId, serverId);
            serverLabelMapper.delete(slqw);
        }

        // 再删除服务
        return serverMapper.deleteBatchIds(List.of(serverIds)) > 0;
    }

    /**
     * 启用服务
     *
     * @param serverId 服务ID
     * @return 结果
     */
    @Override
    public boolean enableServer(Long serverId) {
        Server server = serverMapper.selectById(serverId);
        if (server == null) {
            throw new RuntimeException("服务不存在");
        }

        server.setStatus(ServerStatus.ENABLE);
        return serverMapper.updateById(server) > 0;
    }

    /**
     * 禁用服务
     *
     * @param serverId 服务ID
     * @return 结果
     */
    @Override
    public boolean disableServer(Long serverId) {
        Server server = serverMapper.selectById(serverId);
        if (server == null) {
            throw new RuntimeException("服务不存在");
        }

        server.setStatus(ServerStatus.DISABLE);
        return serverMapper.updateById(server) > 0;
    }

    /**
     * 根据摄像头ID和类别ID查找对应的服务
     *
     * @param cameraId 摄像头ID
     * @param classId  类别ID
     * @return 服务信息
     */
    public ServerVo findServerByCameraAndClassId(String cameraId, int classId, String modelVersion) {
        try {

            String key = String.join(":", "ai_server", "findServerByCameraAndClassId", cameraId, modelVersion, String.valueOf(classId));
            if (RedisUtils.hasKey(key)) {
                return RedisUtils.getCacheObject(key);
            }

            ModelVersionVo modelVersionVo = modelVersionService.selectModelVersionByVersion(modelVersion);

            // 根据摄像头ID获取配置的场景
            List<CameraSceneVo> cameraScenes = cameraSceneService.selectSceneListByCameraId(cameraId);
            if (cameraScenes.isEmpty()) {
                log.warn("摄像头 {} 未配置场景", cameraId);
                return null;
            }

            // 获取场景ID列表
            List<Long> sceneIds = cameraScenes.stream()
                .map(CameraSceneVo::getSceneId)
                .collect(Collectors.toList());

            // 根据场景ID获取能力列表
            List<Long> abilityIds = new ArrayList<>();
            for (Long sceneId : sceneIds) {
                List<SceneAbilityVo> sceneAbilityVos = sceneService.selectSceneAbilityListBySceneId(sceneId);
                abilityIds.addAll(sceneAbilityVos.stream()
                    .map(SceneAbilityVo::getAbilityId)
                    .toList());
            }

            if (abilityIds.isEmpty()) {
                log.warn("场景 {} 未配置能力", sceneIds);
                RedisUtils.setCacheObject(key, null, Duration.ofSeconds(60));
                return null;
            }

            // 根据能力ID获取服务列表
            List<Long> serverIds = new ArrayList<>();
            for (Long abilityId : abilityIds) {
                List<AbilityServerVo> abilityServerVos = abilityService.selectAbilityServerListByAbilityId(abilityId);
                serverIds.addAll(abilityServerVos.stream()
                    .map(AbilityServerVo::getServerId)
                    .toList());
            }

            if (serverIds.isEmpty()) {
                log.warn("能力 {} 未配置服务", abilityIds);
                RedisUtils.setCacheObject(key, null, Duration.ofSeconds(60));
                return null;
            }

            // 根据服务ID和服务标签关联找到匹配的服务
            for (Long serverId : serverIds) {
                ServerVo serverVo = selectServerById(serverId);
                if (serverVo == null) {
                    continue;
                }

                // 获取服务关联的标签
                List<ServerLabelVo> serverLabels = serverLabelService.selectServerLabelListByServerId(serverId, serverVo.getType());
                for (ServerLabelVo serverLabel : serverLabels) {
                    // 通过标签ID获取标签
                    LabelVo labelVo = labelService.selectLabelById(serverLabel.getLabelId());
                    if (labelVo.getClassId() == classId && labelVo.getModelId().equals(modelVersionVo.getModelId())) {
                        RedisUtils.setCacheObject(key, serverVo, Duration.ofSeconds(60));
                        return serverVo;
                    }
                }
            }
        } catch (Exception e) {
            log.error("查找服务失败: cameraId={}, classId={}, modelVersion={}", cameraId, classId, modelVersion, e);
        }
        return null;
    }

    @Override
    public TableDataInfo<ServerVo> queryPageList(ServerBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<Server> lqw = buildQueryWrapper(bo);
        Page<ServerVo> result = serverMapper.selectVoPage(pageQuery.build(), lqw);
        for (ServerVo record : result.getRecords()) {
            Set<Long> labelIds = new HashSet<>();
            setChildLabelIds(record.getServerId(), labelIds);

            record.setModelNameList(labelService.selectModelNameByLabelIds(labelIds));
        }
        return TableDataInfo.build(result);
    }

    private void setChildLabelIds(Long serverId, Set<Long> labelIds) {
        ServerVo child = selectServerById(serverId);
        if (child.getType().equals(ServerType.SINGLE)) {
            labelIds.add(child.getLabelId());
        } else {
            List<Long> serverChildIdList = child.getChildToList();
            for (Long childId : serverChildIdList) {
                setChildLabelIds(childId, labelIds);
            }
        }
    }

    /**
     * 查找父服务（复合服务）
     *
     * @param serverId 子服务ID
     * @return 父服务信息
     */
    private ServerVo findParentServer(Long serverId) {
        String key = String.join(":", "server", "findParentServer", String.valueOf(serverId));
        if (RedisUtils.hasKey(key)) {
            return RedisUtils.getCacheObject(key);
        }

        // 查找包含该子服务的复合服务
        ServerVo serverVo = null;
        List<ServerVo> allServers = selectServerList(new ServerBo());
        for (ServerVo server : allServers) {
            if (server.getType().isComposite() && server.getChildToList() != null) {
                List<Long> childIds = server.getChildToList();
                if (childIds != null && childIds.contains(serverId)) {
                    serverVo = server;
                    break;
                }
            }
        }

        RedisUtils.setCacheObject(key, serverVo, Duration.ofSeconds(60));

        return serverVo;
    }

    /**
     * 插入前的数据校验
     *
     * @param server 服务实体
     */
    private void validEntityBeforeInsert(Server server) {
        // 检查服务编码是否已存在
        LambdaQueryWrapper<Server> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Server::getCode, server.getCode());
        if (serverMapper.selectCount(lqw) > 0) {
            throw new RuntimeException("服务编码已存在");
        }

        // 如果是复合服务，检查子服务列表是否为空
        if (server.getType() != null && server.getType().isComposite() &&
            (server.getChildList() == null || server.getChildList().isEmpty())) {
            throw new RuntimeException("复合服务必须指定子服务列表");
        }
    }

    /**
     * 更新前的数据校验
     *
     * @param server 服务实体
     */
    private void validEntityBeforeUpdate(Server server) {
        // 检查服务编码是否已存在（排除当前记录）
        LambdaQueryWrapper<Server> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Server::getCode, server.getCode());
        lqw.ne(Server::getServerId, server.getServerId());
        if (serverMapper.selectCount(lqw) > 0) {
            throw new RuntimeException("服务编码已存在");
        }

        // 如果是复合服务，检查子服务列表是否为空
        if (server.getType() != null && server.getType().isComposite() &&
            (server.getChildList() == null || server.getChildList().isEmpty())) {
            throw new RuntimeException("复合服务必须指定子服务列表");
        }
    }

    /**
     * 构建查询条件
     *
     * @param serverBo 服务业务对象
     * @return 查询条件
     */
    private LambdaQueryWrapper<Server> buildQueryWrapper(ServerBo serverBo) {
        LambdaQueryWrapper<Server> lqw = new LambdaQueryWrapper<>();
        lqw.like(StringUtils.isNotBlank(serverBo.getCode()), Server::getCode, serverBo.getCode());
        lqw.like(StringUtils.isNotBlank(serverBo.getName()), Server::getName, serverBo.getName());
        lqw.eq(Objects.nonNull(serverBo.getType()), Server::getType, serverBo.getType());
        lqw.eq(Objects.nonNull(serverBo.getStatus()), Server::getStatus, serverBo.getStatus());
        return lqw.orderByDesc(Server::getCreateTime);
    }
}
