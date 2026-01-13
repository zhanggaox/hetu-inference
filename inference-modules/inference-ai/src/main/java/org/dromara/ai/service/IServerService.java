package org.dromara.ai.service;

import org.dromara.ai.domain.bo.ServerBo;
import org.dromara.ai.domain.vo.ServerVo;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;

import java.util.List;

/**
 * 服务服务接口
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
public interface IServerService {

    /**
     * 查询服务列表
     *
     * @param serverBo 服务业务对象
     * @return 服务列表
     */
    List<ServerVo> selectServerList(ServerBo serverBo);

    /**
     * 根据ID查询服务
     *
     * @param serverId 服务ID
     * @return 服务
     */
    ServerVo selectServerById(Long serverId);

    /**
     * 根据ID列表查询服务列表
     *
     * @param serverIds 服务ID列表
     * @return 服务列表
     */
    List<ServerVo> selectServerListByIds(List<Long> serverIds);

    /**
     * 根据编码查询服务
     *
     * @param code 服务编码
     * @return 服务
     */
    ServerVo selectServerByCode(String code);

    /**
     * 根据标签ID查询服务
     *
     * @param labelId 标签ID
     * @return 服务
     */
    ServerVo queryByLabelId(Long labelId);

    /**
     * 新增服务
     *
     * @param serverBo 服务业务对象
     * @return 结果
     */
    ServerVo insertServer(ServerBo serverBo);

    /**
     * 修改服务
     *
     * @param serverBo 服务业务对象
     * @return 结果
     */
    ServerVo updateServer(ServerBo serverBo);

    /**
     * 删除服务
     *
     * @param serverId 服务ID
     * @return 结果
     */
    boolean deleteServerById(Long serverId);

    /**
     * 批量删除服务
     *
     * @param serverIds 服务ID数组
     * @return 结果
     */
    boolean deleteServerByIds(Long[] serverIds);

    /**
     * 启用服务
     *
     * @param serverId 服务ID
     * @return 结果
     */
    boolean enableServer(Long serverId);

    /**
     * 禁用服务
     *
     * @param serverId 服务ID
     * @return 结果
     */
    boolean disableServer(Long serverId);

    /**
     * 根据摄像头ID和分类ID查询服务
     *
     * @param cameraId 摄像头ID
     * @param classId  分类ID
     * @return 服务
     */
    ServerVo findServerByCameraAndClassId(String cameraId, int classId, String modelVersion);

    /**
     * 查询服务列表
     *
     * @param bo 服务业务对象
     * @return 服务列表
     */
    TableDataInfo<ServerVo> queryPageList(ServerBo bo, PageQuery pageQuery);
}
