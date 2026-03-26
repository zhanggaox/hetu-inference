package org.dromara.ai.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.lang.Assert;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.Label;
import org.dromara.ai.domain.Model;
import org.dromara.ai.domain.Server;
import org.dromara.ai.domain.ServerLabel;
import org.dromara.ai.domain.bo.ModelBo;
import org.dromara.ai.domain.vo.LabelVo;
import org.dromara.ai.domain.vo.ModelVo;
import org.dromara.ai.enumeration.ModelStatus;
import org.dromara.ai.enumeration.ServerStatus;
import org.dromara.ai.enumeration.ServerType;
import org.dromara.ai.mapper.LabelMapper;
import org.dromara.ai.mapper.ModelMapper;
import org.dromara.ai.mapper.ServerLabelMapper;
import org.dromara.ai.mapper.ServerMapper;
import org.dromara.ai.service.IModelService;
import org.dromara.ai.util.StrToListUtils;
import org.dromara.common.core.utils.MapstructUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.redis.utils.RedisUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * 模型服务实现类
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Service
@RequiredArgsConstructor
public class ModelServiceImpl implements IModelService {

    private final ModelMapper modelMapper;
    private final LabelMapper labelMapper;
    private final ServerMapper serverMapper;
    private final ServerLabelMapper serverLabelMapper;

    /**
     * 查询模型列表
     *
     * @param modelBo 模型业务对象
     * @return 模型列表
     */
    @Override
    public List<ModelVo> selectModelList(ModelBo modelBo) {
        LambdaQueryWrapper<Model> lqw = buildQueryWrapper(modelBo);
        return modelMapper.selectVoList(lqw);
    }

    /**
     * 根据ID查询模型
     *
     * @param modelId 模型ID
     * @return 模型
     */
    @Override
    public ModelVo selectModelById(Long modelId) {
        List<LabelVo> labelVos = labelMapper.selectVoList(new LambdaQueryWrapper<Label>().eq(Label::getModelId, modelId));
        List<ModelVo.PushModelLabel> pushModelLabels = BeanUtil.copyToList(labelVos, ModelVo.PushModelLabel.class);
        ModelVo modelVo = modelMapper.selectVoById(modelId);
        modelVo.setLabels(pushModelLabels);
        return modelVo;
    }

    /**
     * 根据编码查询模型
     *
     * @param code 模型编码
     * @return 模型
     */
    @Override
    public ModelVo selectModelByCode(String code) {

        String key = String.join(":", "ai_model", "selectModelByCode", code);
        if (RedisUtils.hasKey(key)) {
            return RedisUtils.getCacheObject(key);
        }

        LambdaQueryWrapper<Model> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Model::getCode, code);
        lqw.eq(Model::getStatus, ModelStatus.ENABLE);
        lqw.last("limit 1");

        ModelVo modelVo = modelMapper.selectVoOne(lqw);

        if (Objects.nonNull(modelVo)) {
            RedisUtils.setCacheObject(key, modelVo, Duration.ofSeconds(60));
        }

        return modelVo;
    }

    /**
     * 新增模型
     *
     * @param modelBo 模型业务对象
     * @return 结果
     */
    @Override
    public ModelVo insertModel(ModelBo modelBo) {
        Model model = MapstructUtils.convert(modelBo, Model.class);
        validEntityBeforeInsert(model);
        model.setStatus(ModelStatus.ENABLE);
        modelMapper.insert(model);

        // 生成标签及服务
        List<Label> labelEntities = new ArrayList<>();
        List<ServerLabel> serverLabelEntities = new ArrayList<>();
        for (ModelBo.PushModelLabel pLabel : modelBo.getLabels()) {
            // 创建标签
            Label labelEntity = MapstructUtils.convert(pLabel, Label.class);
            labelEntity.setModelId(model.getModelId());
            labelEntities.add(labelEntity);
        }
        labelMapper.insertBatch(labelEntities);

        Random random = new Random();
        // 标签生成单服务
        for (Label labelEntity : labelEntities) {
            Server serverEntity = new Server();
            serverEntity.setCode(String.join("_", model.getCode(), labelEntity.getClassName(), labelEntity.getClassId().toString(), "_server"));
            serverEntity.setName(labelEntity.getClassName());
            // 随机生成颜色rgb
            String rgb = random.nextInt(256) + "," + random.nextInt(256) + "," + random.nextInt(256);
            serverEntity.setRgb(rgb);
            serverEntity.setType(ServerType.SINGLE);
            serverEntity.setStatus(ServerStatus.ENABLE);
            serverMapper.insert(serverEntity);

            // 创建服务标签关联
            ServerLabel serverLabelEntity = new ServerLabel();
            serverLabelEntity.setServerId(serverEntity.getServerId());
            serverLabelEntity.setLabelId(labelEntity.getLabelId());
            serverLabelEntities.add(serverLabelEntity);
        }
        serverLabelMapper.insertBatch(serverLabelEntities);

        return MapstructUtils.convert(model, ModelVo.class);
    }

    /**
     * 修改模型
     *
     * @param modelBo 模型业务对象
     * @return 结果
     */
    @Override
    public ModelVo updateModel(ModelBo modelBo) {
        Model model = modelMapper.selectById(modelBo.getModelId());
        Assert.notNull(model, "模型不存在");

        model.setName(modelBo.getName());
        model.setStatus(modelBo.getStatus());
//        model.setEnableMvIds(modelBo.getEnableMvIds());
        model.setDescription(modelBo.getDescription());

        modelMapper.updateById(model);

        return MapstructUtils.convert(model, ModelVo.class);
    }

    /**
     * 删除模型
     *
     * @param modelId 模型ID
     * @return 结果
     */
    @Override
    public boolean deleteModelById(Long modelId) {
        return modelMapper.deleteById(modelId) > 0;
    }

    /**
     * 批量删除模型
     *
     * @param modelIds 模型ID数组
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteModelByIds(Long[] modelIds) {
        //删除模型
        modelMapper.deleteBatchIds(List.of(modelIds));
        //查询要删除的标签
        List<Label> labelList = labelMapper.selectList(new LambdaQueryWrapper<Label>().in(Label::getModelId, List.of(modelIds)));
        List<Long> labelIds = labelList.stream().map(Label::getLabelId).toList();
        if (!labelIds.isEmpty()) {
            //删除标签
            labelMapper.deleteByIds(labelIds);
            //删除标签和服务的关系
            serverLabelMapper.delete(new LambdaQueryWrapper<ServerLabel>().in(ServerLabel::getLabelId, labelIds));
        }
        return true;
    }

    /**
     * 插入前的数据校验
     *
     * @param model 模型实体
     */
    private void validEntityBeforeInsert(Model model) {
        // 检查模型编码是否已存在
        LambdaQueryWrapper<Model> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Model::getCode, model.getCode());
        Assert.isTrue(modelMapper.selectCount(lqw) <= 0, "模型编码已存在");
    }

    /**
     * 更新前的数据校验
     *
     * @param model 模型实体
     */
    private void validEntityBeforeUpdate(Model model) {
        // 检查模型编码是否已存在（排除当前记录）
        LambdaQueryWrapper<Model> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Model::getCode, model.getCode());
        lqw.ne(Model::getModelId, model.getModelId());
        if (modelMapper.selectCount(lqw) > 0) {
            throw new RuntimeException("模型编码已存在");
        }
    }

    /**
     * 构建查询条件
     *
     * @param modelBo 模型业务对象
     * @return 查询条件
     */
    private LambdaQueryWrapper<Model> buildQueryWrapper(ModelBo modelBo) {
        LambdaQueryWrapper<Model> lqw = new LambdaQueryWrapper<>();
        lqw.like(StringUtils.isNotBlank(modelBo.getCode()), Model::getCode, modelBo.getCode());
        lqw.like(StringUtils.isNotBlank(modelBo.getName()), Model::getName, modelBo.getName());
        lqw.eq(Objects.nonNull(modelBo.getStatus()), Model::getStatus, modelBo.getStatus());
        return lqw.orderByDesc(Model::getCreateTime);
    }

    @Override
    public void addModelEnableVersion(Long modelId, Long modelVersionId) {
        Model model = modelMapper.selectById(modelId);

        List<Long> mvIds = StrToListUtils.parseStrToLongList(model.getEnableMvIds());

        if (mvIds == null) {
            mvIds = new ArrayList<>();
        }

        if (!mvIds.contains(modelVersionId)) {
            mvIds.add(modelVersionId);
        }

        String enableMvIds = StrToListUtils.parseLongListToStr(mvIds);

        model.setEnableMvIds(enableMvIds);

        modelMapper.updateById(model);
    }

    @Override
    public void removeModelEnableVersion(Long modelId, Long modelVersionId) {
        Model model = modelMapper.selectById(modelId);

        List<Long> mvIds = StrToListUtils.parseStrToLongList(model.getEnableMvIds());

        if (mvIds != null) {
            mvIds.remove(modelVersionId);
        }

        String enableMvIds = StrToListUtils.parseLongListToStr(mvIds);

        model.setEnableMvIds(enableMvIds);

        modelMapper.updateById(model);
    }

    @Override
    public TableDataInfo<ModelVo> queryPageList(ModelBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<Model> lqw = buildQueryWrapper(bo);
        Page<ModelVo> result = modelMapper.selectVoPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }
}
