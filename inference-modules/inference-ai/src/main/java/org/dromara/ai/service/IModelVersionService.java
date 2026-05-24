package org.dromara.ai.service;

import org.dromara.ai.domain.bo.ModelVersionBo;
import org.dromara.ai.domain.vo.ModelVersionVo;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 模型版本服务接口
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
public interface IModelVersionService {

    /**
     * 查询模型版本列表
     *
     * @param modelVersionBo 模型版本业务对象
     * @return 模型版本列表
     */
    List<ModelVersionVo> selectModelVersionList(ModelVersionBo modelVersionBo);

    /**
     * 根据ID查询模型版本
     *
     * @param mvId 模型版本ID
     * @return 模型版本
     */
    ModelVersionVo selectModelVersionById(Long mvId);

    /**
     * 根据模型ID查询版本列表
     *
     * @param modelId 模型ID
     * @return 模型版本列表
     */
    List<ModelVersionVo> selectModelVersionListByModelId(Long modelId);

    /**
     * 根据模型ID和版本号查询模型版本
     *
     * @param modelId 模型ID
     * @param version 版本号
     * @return 模型版本
     */
    ModelVersionVo selectModelVersionByVersion(Long modelId, String version);

    /**
     * 根据版本号查询模型版本
     *
     * @param version 模型版本
     * @return 模型版本
     */
    ModelVersionVo selectModelVersionByVersion(String version);

    /**
     * 新增模型版本
     *
     * @param modelVersionBo 模型版本业务对象
     * @return 结果
     */
    ModelVersionVo insertModelVersion(ModelVersionBo modelVersionBo, MultipartFile file);

    /**
     * 修改模型版本
     *
     * @param modelVersionBo 模型版本业务对象
     * @return 结果
     */
    ModelVersionVo updateModelVersion(ModelVersionBo modelVersionBo, MultipartFile file);
    /**
     * 删除模型版本
     *
     * @param mvId 模型版本ID
     * @return 结果
     */
    boolean deleteModelVersionById(Long mvId);

    /**
     * 批量删除模型版本
     *
     * @param mvIds 模型版本ID数组
     * @return 结果
     */
    boolean deleteModelVersionByIds(Long[] mvIds);

    /**
     * 部署模型版本
     *
     * @param mvId 模型版本ID
     * @return 结果
     */
    boolean deployModelVersion(Long mvId);

    /**
     * 取消部署模型版本
     *
     * @param mvId 模型版本ID
     * @return 结果
     */
    boolean undeployModelVersion(Long mvId);

    /**
     * 分页查询模型版本列表
     *
     * @param bo 模型版本业务对象
     * @return 模型版本列表
     */
    TableDataInfo<ModelVersionVo> queryPageList(ModelVersionBo bo, PageQuery pageQuery);

    /**
     * 根据模型ID查询模型版本（返回第一个）
     *
     * @param modelId 模型ID
     * @return 模型版本
     */
    ModelVersionVo getByModelId(Long modelId);
}
