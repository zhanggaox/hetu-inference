package org.dromara.ai.service.impl;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Assert;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.ModelVersion;
import org.dromara.ai.domain.ModelVersionCondition;
import org.dromara.ai.domain.bo.ModelVersionBo;
import org.dromara.ai.domain.vo.ModelVersionVo;
import org.dromara.ai.domain.vo.ModelVo;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    @Value("${algorithm.model-dir}")
    private String modelDir;
    @Value("${algorithm.onnx.enabled:true}")
    private Boolean onnxEnable;
    @Value("${algorithm.grpc-model-config-path:/home/hetu/inference/service/ai-service/configs/models.yml}")
    private String modelConfigPath;
    @Value("${algorithm.grpc-model-exec-command:/usr/bin/docker,restart,ai-service}")
    private List<String> modelExecCommand;

    @PostConstruct
    public void hotLoad() {
        if (onnxEnable) {
            List<ModelVersionVo> modelVersionVos = baseMapper.selectVoList(Wrappers.<ModelVersion>lambdaQuery().eq(ModelVersion::getEnable, ModelVersionStatus.DEPLOYED));
            log.info("开始模型热加载...");

            int successCount = 0;
            int failCount = 0;

            for (ModelVersionVo modelVersionVo : modelVersionVos) {
                try {
                    log.info("加载模型: version={}, path={}", modelVersionVo.getVersion(), modelVersionVo.getPath());
                    OnnxModelSession session = onnxInferenceEngine.loadModel(modelVersionVo.getPath(), modelVersionVo.getVersion(), modelVersionVo.getDevice());

                    // 关键：执行预热推理，确保模型真正加载到GPU显存
                    log.info("开始预热推理: version={}", modelVersionVo.getVersion());
                    long warmupStart = System.currentTimeMillis();
                    onnxInferenceEngine.warmupModel(modelVersionVo.getVersion());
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
        }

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
    public ModelVersionVo insertModelVersion(ModelVersionBo modelVersionBo, MultipartFile file) {
        ModelVersion modelVersion = MapstructUtils.convert(modelVersionBo, ModelVersion.class);
        modelVersion.setModelConfig(JsonUtils.toJsonString(modelVersionBo.getModelConfigParams()));
        modelVersion.setStreamConfig(JsonUtils.toJsonString(modelVersionBo.getStreamConfigParams()));
        validEntityBeforeInsert(modelVersion);

        Assert.isFalse(Objects.isNull(file) || file.isEmpty(), "模型文件不能为空！");

        // 保存file到modelDir
        try {
            // 确保modelDir路径存在
            File modelDirectory = new File(modelDir);
            if (!modelDirectory.exists()) {
                modelDirectory.mkdirs();
            }

            // 构建文件保存路径 - 使用模型ID和版本号来组织文件结构
            String modelIdStr = String.valueOf(modelVersion.getModelId());
            String fileName = file.getOriginalFilename();
            if (fileName == null || fileName.isEmpty()) {
                throw new RuntimeException("上传的文件名不能为空");
            }

            // 使用模型ID和版本号创建子目录
            String subDirPath = modelIdStr + "/" + modelVersion.getVersion();
            File subDir = new File(modelDirectory, subDirPath);
            if (!subDir.exists()) {
                subDir.mkdirs();
            }

            // 使用原始文件名
            File targetFile = new File(subDir, fileName);

            // 校验文件是否已存在
            if (targetFile.exists()) {
                throw new RuntimeException("模型文件已存在，请先删除或使用其他版本号");
            }

            // 保存文件
            file.transferTo(targetFile);

            // 设置模型路径到数据库记录中，这样后续可以找到模型文件
            String modelPath = new File(modelDir, subDirPath + "/" + fileName).getAbsolutePath();
            modelVersion.setPath(modelPath);

        } catch (Exception e) {
            log.error("保存模型文件失败: ", e);
            throw new RuntimeException("保存模型文件失败: " + e.getMessage());
        }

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
    public ModelVersionVo updateModelVersion(ModelVersionBo modelVersionBo, MultipartFile file) {
        ModelVersionVo modelVersionVo = baseMapper.selectVoById(modelVersionBo.getMvId()); // 修正ID获取方式
        Assert.isFalse(Objects.isNull(modelVersionVo), "模型版本不存在");
        Assert.isFalse(modelVersionVo.getEnable().equals(ModelVersionStatus.DEPLOYED), "模型版本已部署");

        ModelVersion modelVersion = MapstructUtils.convert(modelVersionBo, ModelVersion.class);
        modelVersion.setModelConfig(JsonUtils.toJsonString(modelVersionBo.getModelConfigParams()));
        modelVersion.setStreamConfig(JsonUtils.toJsonString(modelVersionBo.getStreamConfigParams()));
        validEntityBeforeUpdate(modelVersion);

        // 如果提供了新的模型文件，则更新文件
        if (file != null && !file.isEmpty()) {
            try {
                // 删除旧文件
                if (modelVersionVo.getPath() != null) {
                    FileUtil.del(modelVersionVo.getPath());
                }

                // 确保modelDir路径存在
                File modelDirectory = new File(modelDir);
                if (!modelDirectory.exists()) {
                    modelDirectory.mkdirs();
                }

                // 构建文件保存路径 - 使用模型ID和版本号来组织文件结构
                String modelIdStr = String.valueOf(modelVersion.getModelId());
                String fileName = file.getOriginalFilename();
                if (fileName == null || fileName.isEmpty()) {
                    throw new RuntimeException("上传的文件名不能为空");
                }

                // 使用模型ID和版本号创建子目录
                String subDirPath = modelIdStr + "/" + modelVersion.getVersion();
                File subDir = new File(modelDirectory, subDirPath);
                if (!subDir.exists()) {
                    subDir.mkdirs();
                }

                // 使用原始文件名
                File targetFile = new File(subDir, fileName);

                // 校验文件是否已存在（对于更新操作，如果是同名文件则跳过检查，否则提示已存在）
                if (targetFile.exists()) {
                    // 检查是否是同一个文件（即用户上传了同名文件）
                    if (modelVersionVo.getPath() != null && !modelVersionVo.getPath().equals(targetFile.getAbsolutePath())) {
                        throw new RuntimeException("模型文件已存在，请先删除或使用其他版本号");
                    }
                }

                // 保存文件
                file.transferTo(targetFile);

                // 设置模型路径到数据库记录中，这样后续可以找到模型文件
                String modelPath = new File(modelDir, subDirPath + "/" + fileName).getAbsolutePath();
                modelVersion.setPath(modelPath);

            } catch (Exception e) {
                log.error("更新模型文件失败: ", e);
                throw new RuntimeException("更新模型文件失败: " + e.getMessage());
            }
        }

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
            // 删除物理文件
            FileUtil.del(modelVersion.getPath());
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
            if (onnxEnable) {
                OnnxModelSession onnxModelSession = onnxInferenceEngine.loadModel(modelVersion.getPath(), modelVersion.getVersion(), modelVersion.getDevice());
                onnxInferenceEngine.warmupModel(onnxModelSession);
                log.info("ONNX模型热加载成功: version={}, path={}", modelVersion.getVersion(), modelVersion.getPath());
            } else {
                // grpc部署,模型自动部署,修改配置文件,重启算法服务
                updateModelConfigAndRestart(modelVersion, true);
                // 更新模型启用版本列表
                modelService.addModelEnableVersion(modelVersion.getModelId(), mvId);
            }

            modelVersion.setEnable(ModelVersionStatus.DEPLOYED);
            int rows = baseMapper.updateById(modelVersion);

            modelService.addModelEnableVersion(modelVersion.getModelId(), mvId);

            // 清除缓存，确保最新版本立即生效
            clearCache(mvId);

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
            if (onnxEnable) {
                onnxInferenceEngine.unloadModel(modelVersion.getVersion());
                log.info("ONNX模型卸载成功: version={}", modelVersion.getVersion());
            } else {
                // grpc卸载,模型自动卸载,修改配置文件,重启算法服务
                updateModelConfigAndRestart(modelVersion, false);
                // 更新模型启用版本列表
                modelService.removeModelEnableVersion(modelVersion.getModelId(), mvId);
            }

            modelVersion.setEnable(ModelVersionStatus.NOT_DEPLOYED);
            int rows = baseMapper.updateById(modelVersion);

            modelService.removeModelEnableVersion(modelVersion.getModelId(), mvId);

            // 清除缓存，确保最新版本立即生效
            clearCache(mvId);

            return rows > 0;
        } catch (Exception e) {
            log.error("ONNX模型卸载失败: version={}", modelVersion.getVersion(), e);
            throw new RuntimeException("模型卸载失败: " + e.getMessage(), e);
        }
    }

    /**
     * 清除模型版本相关缓存
     */
    private void clearCache(Long mvId) {
        // 1. 清除该版本的详情缓存
        String key = String.join(":", "model_version", "selectModelVersionById", String.valueOf(mvId));
        RedisUtils.deleteObject(key);

        // 2. 清除场景关联的模型ID列表缓存 (模糊匹配所有场景)
        // 这些缓存存储了 List<Long> modelVersionIds，若不清除，FrameAggregator 会继续使用旧的 modelVersionIds
        RedisUtils.deleteKeys("scene_ability:getModelVersionIdsBySceneIds:*");
        RedisUtils.deleteKeys("scene_ability:getModelIdsBySceneIds:*");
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

    /**
     * 更新模型配置并重启算法服务
     *
     * @param modelVersion 模型版本信息
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateModelConfigAndRestart(ModelVersion modelVersion, boolean isAdd) {
        try {
            ModelVo modelVo = modelService.selectModelById(modelVersion.getModelId());
            ModelVersionCondition condition = JsonUtils.parseObject(modelVersion.getModelConfig(), ModelVersionCondition.class);

            // 读取并解析 models.yml 文件（保持原有格式）
            String configFileContent = readConfigFileAsString(modelConfigPath);
            Yaml yaml = new Yaml();
            Map<String, Object> config = yaml.load(configFileContent);

            // 更新配置中的模型路径等信息
            Map<String, Object> models = (Map<String, Object>) config.get("models");
            if (!isAdd) {
                models.remove(modelVersion.getVersion());
            } else {
                // 构建模型配置
                Map<String, Object> modelConfig = buildModelConfig(modelVersion, modelVo, condition);
                models.put(modelVersion.getVersion(), modelConfig);
            }

            // 使用自定义格式写回配置文件
            writeConfigFileWithFormatting(modelConfigPath, config);

            // 执行重启命令
            restartAlgorithmService();

        } catch (Exception e) {
            log.error("更新模型配置或重启服务失败: {}", e.getMessage(), e);
            e.printStackTrace();
            throw new RuntimeException("模型版本操作失败", e);
        }
    }


    /**
     * 读取配置文件为字符串，保持原始格式
     */
    private String readConfigFileAsString(String filePath) throws IOException {
        StringBuilder content = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new FileReader(filePath))) {
            String line;
            while ((line = reader.readLine()) != null) {
                content.append(line).append("\n");
            }
        }
        return content.toString();
    }

    /**
     * 构建模型配置映射
     */
    private Map<String, Object> buildModelConfig(ModelVersion modelVersion, ModelVo modelVo, ModelVersionCondition condition) {
        Map<String, Object> defaultParams = new HashMap<>();
        if (modelVersion.getModelConfig() != null) {
            defaultParams = JsonUtils.parseObject(modelVersion.getModelConfig(), Map.class);
        } else {
            // 兼容旧数据
            defaultParams = Map.of(
                "imgsz", condition.getImgsz(),
                "conf", condition.getConf(),
                "iou", condition.getIou(),
                "half", condition.getHalf(),
                "use_track", condition.getUseTrack(),
                "tracker", condition.getTracker()
            );
        }

        // 解析 stream_config JSON 字段
        Map<String, Object> streamParams = new HashMap<>();
        if (modelVersion.getStreamConfig() != null) {
            streamParams = JsonUtils.parseObject(modelVersion.getStreamConfig(), Map.class);
        } else {
            // 默认流式配置
            streamParams = Map.of(
                "conf", 0.45,
                "imgsz", 640
            );
        }

        return Map.of(
            "path", modelVersion.getPath(),
            "task_type", modelVo.getType().getValue(),
            "device", modelVersion.getDevice(),
            "default_params", defaultParams,
            "stream", streamParams
        );
    }

    /**
     * 使用格式化方式写入配置文件
     */
    private void writeConfigFileWithFormatting(String filePath, Map<String, Object> config) throws IOException {
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK); // 使用块样式
        options.setIndent(2); // 设置缩进
        options.setPrettyFlow(true); // 美化输出
        options.setCanonical(false); // 不使用规范格式

        Yaml yaml = new Yaml(options);

        try (FileWriter writer = new FileWriter(filePath)) {
            yaml.dump(config, writer);
        }
    }

    /**
     * 重启算法服务
     */
    private void restartAlgorithmService() {
        try {
            // 执行重启命令
            ProcessBuilder processBuilder = new ProcessBuilder(modelExecCommand);
            Process process = processBuilder.start();

            // 等待命令执行完成
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                log.error("重启算法服务失败，退出码: {}", exitCode);
                throw new RuntimeException("服务重启失败");
            }

            log.info("算法服务重启成功");
        } catch (Exception e) {
            log.error("重启算法服务异常: {}", e.getMessage(), e);
            throw new RuntimeException("服务重启异常", e);
        }
    }

    /**
     * 根据模型ID查询模型版本（返回第一个）
     *
     * @param modelId 模型ID
     * @return 模型版本
     */
    @Override
    public ModelVersionVo getByModelId(Long modelId) {
        LambdaQueryWrapper<ModelVersion> lqw = new LambdaQueryWrapper<>();
        lqw.eq(ModelVersion::getModelId, modelId);
        lqw.last("limit 1");
        return baseMapper.selectVoOne(lqw);
    }
}
