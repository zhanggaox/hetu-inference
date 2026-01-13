package org.dromara.ai.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.dromara.ai.domain.ServerLabel;
import org.dromara.ai.domain.bo.ServerLabelBo;
import org.dromara.ai.domain.vo.ServerLabelVo;
import org.dromara.ai.domain.vo.ServerVo;
import org.dromara.ai.enumeration.ServerType;
import org.dromara.ai.mapper.ServerLabelMapper;
import org.dromara.ai.service.IServerLabelService;
import org.dromara.ai.service.IServerService;
import org.dromara.common.core.utils.MapstructUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 服务标签关系服务实现类
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Service
public class ServerLabelServiceImpl implements IServerLabelService {

    private final ServerLabelMapper serverLabelMapper;
    private final IServerService serverService;

    @Lazy
    public ServerLabelServiceImpl(ServerLabelMapper serverLabelMapper, IServerService serverService) {
        this.serverLabelMapper = serverLabelMapper;
        this.serverService = serverService;
    }

    /**
     * 根据服务ID查询标签列表
     *
     * @param serverId 服务ID
     * @return 标签列表
     */
    @Override
    public List<ServerLabelVo> selectServerLabelListByServerId(Long serverId) {
        LambdaQueryWrapper<ServerLabel> lqw = new LambdaQueryWrapper<>();
        lqw.eq(ServerLabel::getServerId, serverId);
        return serverLabelMapper.selectVoList(lqw);
    }

    /**
     * 根据服务ID和类型查询标签列表
     * 如果是复合服务，查询所有子服务的标签；如果是单服务，直接查询
     *
     * @param serverId 服务ID
     * @param type     服务类型
     * @return 标签列表
     */
    @Override
    public List<ServerLabelVo> selectServerLabelListByServerId(Long serverId, ServerType type) {
        // 如果是复合服务，再查询子服务的标签，如果是单服务，则直接查询
        if (type != null && type.isComposite()) {
            // 查询服务信息
            ServerVo server = serverService.selectServerById(serverId);
            if (server == null) {
                return List.of();
            }
            // 获取子服务列表
            List<Long> childIds = server.getChildToList();
            if (childIds == null || childIds.isEmpty()) {
                return List.of();
            }
            // 查询所有子服务的标签
            LambdaQueryWrapper<ServerLabel> lqw = new LambdaQueryWrapper<>();
            lqw.in(ServerLabel::getServerId, childIds);
            return serverLabelMapper.selectVoList(lqw);
        }

        return selectServerLabelListByServerId(serverId);
    }

    /**
     * 根据标签ID查询服务列表
     *
     * @param labelId 标签ID
     * @return 服务列表
     */
    @Override
    public List<ServerLabelVo> selectServerLabelListByLabelId(Long labelId) {
        LambdaQueryWrapper<ServerLabel> lqw = new LambdaQueryWrapper<>();
        lqw.eq(ServerLabel::getLabelId, labelId);
        return serverLabelMapper.selectVoList(lqw);
    }

    /**
     * 批量保存服务标签关系
     *
     * @param serverId          服务ID
     * @param serverLabelBoList 服务标签关系列表
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean batchSaveServerLabel(Long serverId, List<ServerLabelBo> serverLabelBoList) {
        // 先删除原有的关系
        deleteServerLabelByServerId(serverId);

        // 批量插入新的关系
        if (serverLabelBoList != null && !serverLabelBoList.isEmpty()) {
            for (ServerLabelBo serverLabelBo : serverLabelBoList) {
                serverLabelBo.setServerId(serverId);
                ServerLabel serverLabel = MapstructUtils.convert(serverLabelBo, ServerLabel.class);
                serverLabelMapper.insert(serverLabel);
            }
        }
        return true;
    }

    /**
     * 删除服务标签关系
     *
     * @param serverId 服务ID
     * @return 结果
     */
    @Override
    public boolean deleteServerLabelByServerId(Long serverId) {
        LambdaQueryWrapper<ServerLabel> lqw = new LambdaQueryWrapper<>();
        lqw.eq(ServerLabel::getServerId, serverId);
        return serverLabelMapper.delete(lqw) > 0;
    }

    /**
     * 删除标签服务关系
     *
     * @param labelId 标签ID
     * @return 结果
     */
    @Override
    public boolean deleteServerLabelByLabelId(Long labelId) {
        LambdaQueryWrapper<ServerLabel> lqw = new LambdaQueryWrapper<>();
        lqw.eq(ServerLabel::getLabelId, labelId);
        return serverLabelMapper.delete(lqw) > 0;
    }
}
