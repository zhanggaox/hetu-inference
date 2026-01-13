package org.dromara.ai.service;

import org.dromara.ai.domain.bo.ModelBo;
import org.dromara.ai.domain.vo.ModelVo;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;

import java.util.List;

/**
 * 模型服务接口
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
public interface IModelService {

    /**
     * 查询模型列表
     *
     * @param modelBo 模型业务对象
     * @return 模型列表
     */
    List<ModelVo> selectModelList(ModelBo modelBo);

    /**
     * 根据ID查询模型
     *
     * @param modelId 模型ID
     * @return 模型
     */
    ModelVo selectModelById(Long modelId);

    /**
     * 根据编码查询模型
     *
     * @param code 模型编码
     * @return 模型
     */
    ModelVo selectModelByCode(String code);

    /**
     * 新增模型
     *
     * @param modelBo 模型业务对象
     * @return 结果
     */
    ModelVo insertModel(ModelBo modelBo);

    /**
     * 修改模型
     *
     * @param modelBo 模型业务对象
     * @return 结果
     */
    ModelVo updateModel(ModelBo modelBo);

    /**
     * 删除模型
     *
     * @param modelId 模型ID
     * @return 结果
     */
    boolean deleteModelById(Long modelId);

    /**
     * 批量删除模型
     *
     * @param modelIds 模型ID数组
     * @return 结果
     */
    boolean deleteModelByIds(Long[] modelIds);

    /**
     * 增加模型启用版本
     */
    void addModelEnableVersion(Long modelId, Long modelVersionId);

    /**
     * 删减模型启用版本
     */
    void removeModelEnableVersion(Long modelId, Long modelVersionId);

    /**
     * 分页查询模型列表
     *
     * @param bo 模型业务对象
     * @return 模型列表
     */
    TableDataInfo<ModelVo> queryPageList(ModelBo bo, PageQuery pageQuery);
}
