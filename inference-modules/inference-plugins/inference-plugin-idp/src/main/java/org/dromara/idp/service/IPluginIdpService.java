package org.dromara.idp.service;

import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.idp.domain.bo.PluginIdpBo;
import org.dromara.idp.domain.vo.PluginIdpVo;

import java.util.List;

/**
 * IPluginIdpService接口
 *
 * @author zhanggaoxue
 * @since 2025-11-25
 */
public interface IPluginIdpService {

    /**
     * 根据摄像头ID查询围栏信息
     *
     * @param cameraId 摄像头ID
     * @return 围栏信息列表
     */
    List<PluginIdpVo> selectByCameraId(String cameraId);


    PluginIdpVo selectVoById(Long idpId);

    /**
     * 新增围栏信息
     *
     * @param bo 围栏信息
     * @return 结果
     */
    Boolean insert(PluginIdpBo bo);

    /**
     * 更新围栏信息
     *
     * @param bo 围栏信息
     * @return 结果
     */
    Boolean update(PluginIdpBo bo);

    /**
     * 删除围栏信息
     *
     * @param idpId 围栏ID
     * @return 结果
     */
    Boolean deleteById(Long idpId);

    /**
     * 分页查询围栏信息
     *
     * @param bo     围栏信息
     * @param pageQuery 分页参数
     * @return 围栏信息列表
     */
    TableDataInfo<PluginIdpVo> queryPageList(PluginIdpBo bo, PageQuery pageQuery);

    List<PluginIdpVo> selectVoList();
}
