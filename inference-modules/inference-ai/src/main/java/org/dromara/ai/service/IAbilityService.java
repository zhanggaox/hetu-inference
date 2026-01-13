package org.dromara.ai.service;

import org.dromara.ai.domain.bo.AbilityBo;
import org.dromara.ai.domain.vo.AbilityServerVo;
import org.dromara.ai.domain.vo.AbilityVo;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.mybatis.core.page.PageQuery;

import java.util.Collection;
import java.util.List;

/**
 * IAbilityService
 *
 * @author zhanggaoxue
 * @since 2025-09-10  10:47:27
 */
public interface IAbilityService {
    /**
     * 查询能力管理
     */
    AbilityVo queryById(Long abilityId);

    /**
     * 查询能力管理列表
     */
    TableDataInfo<AbilityVo> queryPageList(AbilityBo bo, PageQuery pageQuery);

    /**
     * 查询能力管理列表
     */
    List<AbilityVo> queryList(AbilityBo bo);

    /**
     * 新增能力管理
     */
    AbilityVo insert(AbilityBo bo);

    /**
     * 修改能力管理
     */
    AbilityVo update(AbilityBo bo);

    /**
     * 批量删除能力管理
     */
    Boolean deleteWithValidByIds(Collection<Long> ids, Boolean isValid);

    /**
     * 根据能力ID查询服务ID列表
     *
     * @param abilityId 能力ID
     * @return 服务ID列表
     */
    List<Long> selectServerIdsByAbilityId(Long abilityId);

    /**
     * 保存能力服务关系
     *
     * @param abilityId 能力ID
     * @param serverIds 服务ID列表
     * @return 结果
     */
    Boolean saveAbilityServerRelation(Long abilityId, List<Long> serverIds);

    /**
     * 根据能力ID查询服务列表
     *
     * @param abilityId 能力ID
     * @return 服务列表
     */
    List<AbilityServerVo> selectAbilityServerListByAbilityId(Long abilityId);
}
