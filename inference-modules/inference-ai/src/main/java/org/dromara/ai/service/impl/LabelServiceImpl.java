package org.dromara.ai.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.Label;
import org.dromara.ai.domain.bo.LabelBo;
import org.dromara.ai.domain.vo.LabelVo;
import org.dromara.ai.mapper.LabelMapper;
import org.dromara.ai.service.ILabelService;
import org.dromara.common.core.utils.MapstructUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.redis.utils.RedisUtils;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 标签服务实现类
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Service
@RequiredArgsConstructor
public class LabelServiceImpl implements ILabelService {

    private final LabelMapper labelMapper;

    /**
     * 查询标签列表
     *
     * @param labelBo 标签业务对象
     * @return 标签列表
     */
    @Override
    public List<LabelVo> selectLabelList(LabelBo labelBo) {
        LambdaQueryWrapper<Label> lqw = buildQueryWrapper(labelBo);
        return labelMapper.selectVoList(lqw);
    }

    @Override
    public TableDataInfo<LabelVo> queryPageList(LabelBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<Label> lqw = buildQueryWrapper(bo);
        Page<LabelVo> result = labelMapper.selectVoPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }

    /**
     * 根据ID查询标签
     *
     * @param labelId 标签ID
     * @return 标签
     */
    @Override
    public LabelVo selectLabelById(Long labelId) {
        String key = String.join(":", "label", "selectLabelById", labelId.toString());
        if (RedisUtils.hasKey(key)) {
            return RedisUtils.getCacheObject(key);
        }

        LabelVo labelVo = labelMapper.selectVoById(labelId);

        RedisUtils.setCacheObject(key, labelVo, Duration.ofSeconds(60));

        return labelVo;
    }

    /**
     * 根据模型ID查询标签列表
     *
     * @param modelId 模型ID
     * @return 标签列表
     */
    @Override
    public List<LabelVo> selectLabelListByModelId(Long modelId) {
        String key = getRedisKey("selectLabelListByModelId", modelId);
        if (RedisUtils.hasKey(key)) {
            return RedisUtils.getCacheObject(key);
        }

        LambdaQueryWrapper<Label> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Label::getModelId, modelId);
        List<LabelVo> labelVoList = labelMapper.selectVoList(lqw);

        RedisUtils.setCacheObject(key, labelVoList, Duration.ofSeconds(60));

        return labelVoList;
    }

    @Override
    public Map<Integer, Float> getLabelListConfByModelId(Long modelId) {
        String key = getRedisKey("getLabelListConfByModelId", modelId);
        if (RedisUtils.hasKey(key)) {
            return RedisUtils.getCacheObject(key);
        }

        LambdaQueryWrapper<Label> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Label::getModelId, modelId);
        List<LabelVo> labelVoList = labelMapper.selectVoList(lqw);
        Map<Integer, Float> confMap = labelVoList.stream().filter(f -> Objects.nonNull(f.getConf())).collect(Collectors.toMap(LabelVo::getClassId, LabelVo::getConf));

        RedisUtils.setCacheObject(key, confMap, Duration.ofSeconds(60));

        return confMap;
    }

    @Override
    public List<LabelVo> selectLabel() {
       return labelMapper.selectVoList(null);

    }

    /**
     * 根据模型ID和类别ID查询标签
     *
     * @param modelId 模型ID
     * @param classId 类别ID
     * @return 标签
     */
    @Override
    public LabelVo selectByModelAndClassId(Long modelId, Integer classId) {
        LambdaQueryWrapper<Label> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Label::getModelId, modelId);
        lqw.eq(Label::getClassId, classId);
        return labelMapper.selectVoOne(lqw);
    }

    /**
     * 新增标签
     *
     * @param labelBo 标签业务对象
     * @return 结果
     */
    @Override
    public LabelVo insertLabel(LabelBo labelBo) {
        Label label = MapstructUtils.convert(labelBo, Label.class);
        validEntityBeforeInsert(label);
        labelMapper.insert(label);

        return MapstructUtils.convert(label, LabelVo.class);
    }

    /**
     * 修改标签
     *
     * @param labelBo 标签业务对象
     * @return 结果
     */
    @Override
    public LabelVo updateLabel(LabelBo labelBo) {
        Label label = MapstructUtils.convert(labelBo, Label.class);
        validEntityBeforeUpdate(label);
        labelMapper.updateById(label);
        return MapstructUtils.convert(label, LabelVo.class);
    }

    /**
     * 删除标签
     *
     * @param labelId 标签ID
     * @return 结果
     */
    @Override
    public boolean deleteLabelById(Long labelId) {
        return labelMapper.deleteById(labelId) > 0;
    }

    /**
     * 批量删除标签
     *
     * @param labelIds 标签ID数组
     * @return 结果
     */
    @Override
    public void deleteLabelByIds(Long[] labelIds) {
        labelMapper.deleteBatchIds(List.of(labelIds));
    }

    /**
     * 插入前的数据校验
     *
     * @param label 标签实体
     */
    private void validEntityBeforeInsert(Label label) {
        // 检查同一模型下类别ID是否已存在
        LambdaQueryWrapper<Label> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Label::getModelId, label.getModelId());
        lqw.eq(Label::getClassId, label.getClassId());
        if (labelMapper.selectCount(lqw) > 0) {
            throw new RuntimeException("该模型下类别ID已存在");
        }
    }

    /**
     * 更新前的数据校验
     *
     * @param label 标签实体
     */
    private void validEntityBeforeUpdate(Label label) {
        // 检查同一模型下类别ID是否已存在（排除当前记录）
        LambdaQueryWrapper<Label> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Label::getModelId, label.getModelId());
        lqw.eq(Label::getClassId, label.getClassId());
        lqw.ne(Label::getLabelId, label.getLabelId());
        if (labelMapper.selectCount(lqw) > 0) {
            throw new RuntimeException("该模型下类别ID已存在");
        }
    }

    /**
     * 构建查询条件
     *
     * @param labelBo 标签业务对象
     * @return 查询条件
     */
    private LambdaQueryWrapper<Label> buildQueryWrapper(LabelBo labelBo) {
        LambdaQueryWrapper<Label> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Objects.nonNull(labelBo.getModelId()), Label::getModelId, labelBo.getModelId());
        lqw.eq(Objects.nonNull(labelBo.getClassId()), Label::getClassId, labelBo.getClassId());
        lqw.like(StringUtils.isNotBlank(labelBo.getClassName()), Label::getClassName, labelBo.getClassName());
        return lqw.orderByDesc(Label::getCreateTime);
    }

    private String getRedisKey(Object... args) {
        return "LabelService:" + String.join(":",
            java.util.Arrays.stream(args)
                .map(Object::toString)
                .toArray(String[]::new));
    }

}
