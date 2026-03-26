package org.dromara.ai.service;

import org.dromara.ai.domain.bo.AbilityBo;
import org.dromara.ai.domain.bo.LabelBo;
import org.dromara.ai.domain.vo.AbilityVo;
import org.dromara.ai.domain.vo.LabelImportVo;
import org.dromara.ai.domain.vo.LabelVo;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 标签服务接口
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
public interface ILabelService {

    /**
     * 查询标签列表
     *
     * @param labelBo 标签业务对象
     * @return 标签列表
     */
    List<LabelVo> selectLabelList(LabelBo labelBo);

    /**
     * 查询能力管理列表
     */
    TableDataInfo<LabelVo> queryPageList(LabelBo bo, PageQuery pageQuery);


    /**
     * 根据ID查询标签
     *
     * @param labelId 标签ID
     * @return 标签
     */
    LabelVo selectLabelById(Long labelId);

    /**
     * 根据模型ID查询标签列表
     *
     * @param modelId 模型ID
     * @return 标签列表
     */
    List<LabelVo> selectLabelListByModelId(Long modelId);

    /**
     * 根据模型ID和类别ID查询标签
     *
     * @param modelId 模型ID
     * @param classId 类别ID
     * @return 标签
     */
    LabelVo selectByModelAndClassId(Long modelId, Integer classId);

    /**
     * 新增标签
     *
     * @param labelBo 标签业务对象
     * @return 结果
     */
    LabelVo insertLabel(LabelBo labelBo);

    /**
     * 修改标签
     *
     * @param labelBo 标签业务对象
     * @return 结果
     */
    LabelVo updateLabel(LabelBo labelBo);

    /**
     * 删除标签
     *
     * @param labelId 标签ID
     * @return 结果
     */
    boolean deleteLabelById(Long labelId);

    /**
     * 批量删除标签
     *
     * @param labelIds 标签ID数组
     * @return 结果
     */
    void deleteLabelByIds(Long[] labelIds);

    /**
     * 根据模型ID获取标签列表的置信度阈值
     */
    Map<String,Float> getLabelListConfByModelId(Long modelId);

    List<LabelVo> selectLabel(String className);

    /**
     * 根据标签ids查询模型名称
     */
    List<String> selectModelNameByLabelIds(Set<Long> labelIds);

    /**
     * 导入标签数据
     *
     * @param labelImportVos 标签导入对象列表
     * @param updateSupport  是否更新已存在的标签
     * @return 导入结果
     */
    String importLabel(List<LabelImportVo> labelImportVos, Boolean updateSupport);

    /**
     * 根据场景ID获取标签ID列表
     */
    List<Long> getSceneLabelIds(Long sceneId);
}
