package org.dromara.ai.service.impl;

import cn.hutool.core.lang.Assert;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.ModelVersion;
import org.dromara.ai.domain.bo.ModelVersionBo;
import org.dromara.ai.domain.vo.ModelVersionVo;
import org.dromara.ai.enumeration.ModelVersionStatus;
import org.dromara.ai.mapper.ModelVersionMapper;
import org.dromara.ai.onnx.OnnxInferenceEngine;
import org.dromara.ai.onnx.OnnxModelSession;
import org.dromara.ai.onnx.postprocess.NmsUtil;
import org.dromara.ai.service.IModelService;
import org.dromara.ai.service.IModelVersionService;
import org.dromara.ai.util.FontUtils;
import org.dromara.common.core.utils.MapstructUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.redis.utils.RedisUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * 模型版本服务实现类
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ModelVersionServiceImpl implements IModelVersionService {

    private final ModelVersionMapper baseMapper;
    private final IModelService modelService;
    private final OnnxInferenceEngine onnxInferenceEngine;


    @PostConstruct
    public void hotLoad() {
        List<ModelVersionVo> modelVersionVos = baseMapper.selectVoList(Wrappers.<ModelVersion>lambdaQuery().eq(ModelVersion::getEnable, ModelVersionStatus.DEPLOYED));
        log.info("开始模型热加载...");

        int successCount = 0;
        int failCount = 0;

        NmsUtil.printNmsBoxesSignatures();

        for (ModelVersionVo modelVersionVo : modelVersionVos) {
            try {
                log.info("加载模型: version={}, path={}", modelVersionVo.getVersion(), modelVersionVo.getPath());
                OnnxModelSession session = onnxInferenceEngine.loadModel(modelVersionVo.getPath(), modelVersionVo.getVersion());

                // 关键：执行预热推理，确保模型真正加载到GPU显存
                log.info("开始预热推理: version={}", modelVersionVo.getVersion());
                long warmupStart = System.currentTimeMillis();
                onnxInferenceEngine.warmupModel(session);
                long warmupTime = System.currentTimeMillis() - warmupStart;
                log.info("预热推理完成: version={}, 耗时={}ms", modelVersionVo.getVersion(), warmupTime);

                successCount++;
            } catch (Exception e) {
                failCount++;
                log.error("模型加载失败: version={}, path={}, msg={}",
                    modelVersionVo.getVersion(), modelVersionVo.getPath(), e.getMessage());
            }
        }

        log.info("模型热加载结束: 成功={}, 失败={}, 总数={}",
            successCount, failCount, modelVersionVos.size());

        // 预热字体加载
        FontUtils.getChineseFont(20);
    }

    /**
     * 查询模型版本列表
     *
     * @param modelVersionBo 模型版本业务对象
     * @return 模型版本列表
     */
    @Override
    public List<ModelVersionVo> selectModelVersionList(ModelVersionBo modelVersionBo) {
        LambdaQueryWrapper<ModelVersion> lqw = buildQueryWrapper(modelVersionBo);
        return baseMapper.selectVoList(lqw);
    }

    /**
     * 根据ID查询模型版本
     *
     * @param mvId 模型版本ID
     * @return 模型版本
     */
    @Override
    public ModelVersionVo selectModelVersionById(Long mvId) {
        String key = String.join(":", "model_version", "selectModelVersionById", String.valueOf(mvId));
        if (RedisUtils.hasKey(key)) {
            return RedisUtils.getCacheObject(key);
        }

        ModelVersionVo modelVersionVo = baseMapper.selectVoById(mvId);

        RedisUtils.setCacheObject(key, modelVersionVo, Duration.ofSeconds(60));

        return modelVersionVo;
    }

    /**
     * 根据模型ID查询版本列表
     *
     * @param modelId 模型ID
     * @return 模型版本列表
     */
    @Override
    public List<ModelVersionVo> selectModelVersionListByModelId(Long modelId) {
        LambdaQueryWrapper<ModelVersion> lqw = new LambdaQueryWrapper<>();
        lqw.eq(ModelVersion::getModelId, modelId);
        return baseMapper.selectVoList(lqw);
    }

    /**
     * 根据模型ID和版本号查询模型版本
     *
     * @param modelId 模型ID
     * @param version 版本号
     * @return 模型版本
     */
    @Override
    public ModelVersionVo selectModelVersionByVersion(Long modelId, String version) {
        LambdaQueryWrapper<ModelVersion> lqw = new LambdaQueryWrapper<>();
        lqw.eq(ModelVersion::getModelId, modelId);
        lqw.eq(ModelVersion::getVersion, version);
        return baseMapper.selectVoOne(lqw);
    }

    @Override
    public ModelVersionVo selectModelVersionByVersion(String version) {
        LambdaQueryWrapper<ModelVersion> lqw = new LambdaQueryWrapper<>();
        lqw.eq(ModelVersion::getVersion, version);
        lqw.last("limit 1");
        return baseMapper.selectVoOne(lqw);
    }

    /**
     * 新增模型版本
     *
     * @param modelVersionBo 模型版本业务对象
     * @return 结果
     */
    @Override
    public ModelVersionVo insertModelVersion(ModelVersionBo modelVersionBo) {
        ModelVersion modelVersion = MapstructUtils.convert(modelVersionBo, ModelVersion.class);
        modelVersion.setModelConfig(JsonUtils.toJsonString(modelVersionBo.getModelConfigParams()));
        modelVersion.setStreamConfig(JsonUtils.toJsonString(modelVersionBo.getStreamConfigParams()));
        validEntityBeforeInsert(modelVersion);

//        ModelVersionCondition condition = modelVersionBo.getCondition();
//        if (condition != null && condition.getUseTrack() == null) {
//            condition.setUseTrack(false);
//        }
//
//        modelVersion.setCondition(JsonUtils.toJsonString(condition));
        modelVersion.setEnable(ModelVersionStatus.NOT_DEPLOYED);

        baseMapper.insert(modelVersion);

        return MapstructUtils.convert(modelVersion, ModelVersionVo.class);
    }

    /**
     * 修改模型版本
     *
     * @param modelVersionBo 模型版本业务对象
     * @return 结果
     */
    @Override
    public ModelVersionVo updateModelVersion(ModelVersionBo modelVersionBo) {
        ModelVersion modelVersion = MapstructUtils.convert(modelVersionBo, ModelVersion.class);
        modelVersion.setModelConfig(JsonUtils.toJsonString(modelVersionBo.getModelConfigParams()));
        modelVersion.setStreamConfig(JsonUtils.toJsonString(modelVersionBo.getStreamConfigParams()));
        validEntityBeforeUpdate(modelVersion);
        baseMapper.updateById(modelVersion);
        return MapstructUtils.convert(modelVersion, ModelVersionVo.class);
    }

    /**
     * 删除模型版本
     *
     * @param mvId 模型版本ID
     * @return 结果
     */
    @Override
    public boolean deleteModelVersionById(Long mvId) {
        return baseMapper.deleteById(mvId) > 0;
    }

    /**
     * 批量删除模型版本
     *
     * @param mvIds 模型版本ID数组
     * @return 结果
     */
    @Override
    public boolean deleteModelVersionByIds(Long[] mvIds) {
        for (Long mvId : mvIds) {
            ModelVersion modelVersion = baseMapper.selectById(mvId);
            baseMapper.deleteById(modelVersion);
            modelService.removeModelEnableVersion(modelVersion.getModelId(), mvId);
        }
        return true;
    }

    /**
     * 部署模型版本 - 使用ONNX热加载
     *
     * @param mvId 模型版本ID
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deployModelVersion(Long mvId) {
        ModelVersion modelVersion = baseMapper.selectById(mvId);

        Assert.notNull(modelVersion, "模型版本不存在");
        Assert.isFalse(modelVersion.getEnable().equals(ModelVersionStatus.DEPLOYED), "模型版本已部署");

        try {
            onnxInferenceEngine.loadModel(modelVersion.getPath(), modelVersion.getVersion());
            log.info("ONNX模型热加载成功: version={}, path={}", modelVersion.getVersion(), modelVersion.getPath());

            modelVersion.setEnable(ModelVersionStatus.DEPLOYED);
            int rows = baseMapper.updateById(modelVersion);

            modelService.addModelEnableVersion(modelVersion.getModelId(), mvId);

            return rows > 0;
        } catch (Exception e) {
            log.error("ONNX模型加载失败: version={}, path={}", modelVersion.getVersion(), modelVersion.getPath(), e);
            throw new RuntimeException("模型部署失败: " + e.getMessage(), e);
        }
    }

    /**
     * 取消部署模型版本 - 使用ONNX卸载
     *
     * @param mvId 模型版本ID
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean undeployModelVersion(Long mvId) {
        ModelVersion modelVersion = baseMapper.selectById(mvId);

        Assert.notNull(modelVersion, "模型版本不存在");
        Assert.isFalse(modelVersion.getEnable().equals(ModelVersionStatus.NOT_DEPLOYED), "模型版本未部署");

        try {
            onnxInferenceEngine.unloadModel(modelVersion.getVersion());
            log.info("ONNX模型卸载成功: version={}", modelVersion.getVersion());

            modelVersion.setEnable(ModelVersionStatus.NOT_DEPLOYED);
            int rows = baseMapper.updateById(modelVersion);

            modelService.removeModelEnableVersion(modelVersion.getModelId(), mvId);

            return rows > 0;
        } catch (Exception e) {
            log.error("ONNX模型卸载失败: version={}", modelVersion.getVersion(), e);
            throw new RuntimeException("模型卸载失败: " + e.getMessage(), e);
        }
    }

    @Override
    public TableDataInfo<ModelVersionVo> queryPageList(ModelVersionBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<ModelVersion> lqw = buildQueryWrapper(bo);
        Page<ModelVersionVo> result = baseMapper.selectVoPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }

    /**
     * 插入前的数据校验
     *
     * @param modelVersion 模型版本实体
     */
    private void validEntityBeforeInsert(ModelVersion modelVersion) {
        // 检查同一模型下版本号是否已存在
        LambdaQueryWrapper<ModelVersion> lqw = new LambdaQueryWrapper<>();
        lqw.eq(ModelVersion::getModelId, modelVersion.getModelId());
        lqw.eq(ModelVersion::getVersion, modelVersion.getVersion());
        if (baseMapper.selectCount(lqw) > 0) {
            throw new RuntimeException("该模型下版本号已存在");
        }
    }

    /**
     * 更新前的数据校验
     *
     * @param modelVersion 模型版本实体
     */
    private void validEntityBeforeUpdate(ModelVersion modelVersion) {
        // 检查同一模型下版本号是否已存在（排除当前记录）
        LambdaQueryWrapper<ModelVersion> lqw = new LambdaQueryWrapper<>();
        lqw.eq(ModelVersion::getModelId, modelVersion.getModelId());
        lqw.eq(ModelVersion::getVersion, modelVersion.getVersion());
        lqw.ne(ModelVersion::getMvId, modelVersion.getMvId());
        if (baseMapper.selectCount(lqw) > 0) {
            throw new RuntimeException("该模型下版本号已存在");
        }
    }

    /**
     * 构建查询条件
     *
     * @param modelVersionBo 模型版本业务对象
     * @return 查询条件
     */
    private LambdaQueryWrapper<ModelVersion> buildQueryWrapper(ModelVersionBo modelVersionBo) {
        LambdaQueryWrapper<ModelVersion> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Objects.nonNull(modelVersionBo.getModelId()), ModelVersion::getModelId, modelVersionBo.getModelId());
        lqw.eq(StringUtils.isNotBlank(modelVersionBo.getVersion()), ModelVersion::getVersion, modelVersionBo.getVersion());
        lqw.eq(Objects.nonNull(modelVersionBo.getEnable()), ModelVersion::getEnable, modelVersionBo.getEnable());
        return lqw.orderByDesc(ModelVersion::getCreateTime);
    }
}
