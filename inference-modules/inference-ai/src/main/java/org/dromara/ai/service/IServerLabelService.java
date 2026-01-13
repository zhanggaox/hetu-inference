package org.dromara.ai.service;

import org.dromara.ai.domain.bo.ServerLabelBo;
import org.dromara.ai.domain.vo.ServerLabelVo;
import org.dromara.ai.enumeration.ServerType;

import java.util.List;

/**
 * 服务标签关系服务接口
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
public interface IServerLabelService {

    /**
     * 根据服务ID查询标签列表
     *
     * @param serverId 服务ID
     * @return 标签列表
     */
    List<ServerLabelVo> selectServerLabelListByServerId(Long serverId);

    /**
     * 根据服务ID查询标签列表
     *
     * @param serverId 服务ID
     * @return 标签列表
     */
    List<ServerLabelVo> selectServerLabelListByServerId(Long serverId, ServerType type);

    /**
     * 根据标签ID查询服务列表
     *
     * @param labelId 标签ID
     * @return 服务列表
     */
    List<ServerLabelVo> selectServerLabelListByLabelId(Long labelId);

    /**
     * 批量保存服务标签关系
     *
     * @param serverId 服务ID
     * @param serverLabelBoList 服务标签关系列表
     * @return 结果
     */
    boolean batchSaveServerLabel(Long serverId, List<ServerLabelBo> serverLabelBoList);

    /**
     * 删除服务标签关系
     *
     * @param serverId 服务ID
     * @return 结果
     */
    boolean deleteServerLabelByServerId(Long serverId);

    /**
     * 删除标签服务关系
     *
     * @param labelId 标签ID
     * @return 结果
     */
    boolean deleteServerLabelByLabelId(Long labelId);
}
