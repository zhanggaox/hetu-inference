package org.dromara.ai.service.impl;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.http.HttpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.config.DataReflowProperties;
import org.dromara.ai.domain.DataReflowTask;
import org.dromara.ai.domain.VideoTaskLog;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.DataReflowTaskVo;
import org.dromara.ai.domain.vo.LabelVo;
import org.dromara.ai.domain.vo.ModelVersionVo;
import org.dromara.ai.mapper.DataReflowTaskMapper;
import org.dromara.ai.mapper.VideoTaskLogMapper;
import org.dromara.ai.service.IDataReflowTaskService;
import org.dromara.ai.service.ILabelService;
import org.dromara.ai.service.IModelVersionService;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * 数据回流任务Service实现类
 *
 * @author zhanggaoxue
 * @since 2026-04-27
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataReflowTaskServiceImpl implements IDataReflowTaskService {

    private final DataReflowTaskMapper dataReflowTaskMapper;
    private final VideoTaskLogMapper videoTaskLogMapper;
    private final IModelVersionService modelVersionService;
    private final DataReflowProperties reflowProperties;
    private final ILabelService labelService;
    private final org.dromara.ai.service.IModelService modelService;

    // 线程池用于并行处理
    private ExecutorService executorService;

    @jakarta.annotation.PostConstruct
    public void init() {
        this.executorService = new ThreadPoolExecutor(
            reflowProperties.getThreadPoolSize(),
            reflowProperties.getThreadPoolSize() * 2,
            60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(1000),
            new ThreadPoolExecutor.CallerRunsPolicy()
        );
        log.info("数据回流线程池初始化完成, 核心线程数: {}", reflowProperties.getThreadPoolSize());
    }

    @jakarta.annotation.PreDestroy
    public void destroy() {
        if (executorService != null && !executorService.isShutdown()) {
            executorService.shutdown();
            try {
                if (!executorService.awaitTermination(60, TimeUnit.SECONDS)) {
                    executorService.shutdownNow();
                }
            } catch (InterruptedException e) {
                executorService.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DataReflowTask createReflowTask() {
        // 计算时间范围：前一天6点到今天6点
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime endTime = now.withHour(6).withMinute(0).withSecond(0).withNano(0);
        LocalDateTime startTime = endTime.minusDays(1);

        // 如果当前时间小于6点，则调整时间范围
        if (now.getHour() < 6) {
            endTime = endTime.minusDays(1);
            startTime = endTime.minusDays(1);
        }

        DataReflowTask task = new DataReflowTask();
        task.setTaskStatus(0); // 待处理
        task.setIsProcessed("0"); // 未处理
        task.setStartTime(DateUtil.date(startTime));
        task.setEndTime(DateUtil.date(endTime));
        task.setTotalLogs(0);
        task.setProcessedLogs(0);
        task.setSuccessLogs(0);
        task.setFailedLogs(0);
        task.setRetryCount(0);

        dataReflowTaskMapper.insert(task);
        log.info("创建数据回流任务成功, taskId={}, 时间范围: {} ~ {}",
            task.getId(), startTime, endTime);

        return task;
    }

    @Override
    public Long createAndExecuteTask(String startTimeStr, String endTimeStr) {
        // 参数验证
        if (startTimeStr == null || startTimeStr.isEmpty() || endTimeStr == null || endTimeStr.isEmpty()) {
            throw new RuntimeException("开始时间和结束时间不能为空");
        }

        try {
            // 解析时间字符串
            Date startTime = DateUtil.parse(startTimeStr, "yyyy-MM-dd HH:mm:ss");
            Date endTime = DateUtil.parse(endTimeStr, "yyyy-MM-dd HH:mm:ss");

            // 验证时间范围
            if (startTime.after(endTime)) {
                throw new RuntimeException("开始时间不能晚于结束时间");
            }

            // 创建任务（在事务中）
            Long taskId = createTaskInTransaction(startTime, endTime);
            
            log.info("手动创建数据回流任务成功, taskId={}, 时间范围: {} ~ {}",
                taskId, startTimeStr, endTimeStr);

            // 异步执行任务（在事务外，确保数据已提交）
            executeTaskAsync(taskId);

            return taskId;

        } catch (Exception e) {
            log.error("创建任务失败", e);
            throw new RuntimeException("创建任务失败: " + e.getMessage());
        }
    }

    /**
     * 在事务中创建任务
     */
    @Transactional(rollbackFor = Exception.class)
    public Long createTaskInTransaction(Date startTime, Date endTime) {
        DataReflowTask task = new DataReflowTask();
        task.setTaskStatus(0); // 待处理
        task.setIsProcessed("0"); // 未处理
        task.setStartTime(startTime);
        task.setEndTime(endTime);
        task.setTotalLogs(0);
        task.setProcessedLogs(0);
        task.setSuccessLogs(0);
        task.setFailedLogs(0);
        task.setRetryCount(0);

        dataReflowTaskMapper.insert(task);
        return task.getId();
    }

    /**
     * 异步执行任务
     */
    private void executeTaskAsync(Long taskId) {
        CompletableFuture.runAsync(() -> {
            try {
                executeReflowTask(taskId);
            } catch (Exception e) {
                log.error("异步执行任务失败, taskId={}", taskId, e);
            }
        }, executorService);
    }

    @Override
    public void executeReflowTask(Long taskId) {
        DataReflowTask task = dataReflowTaskMapper.selectById(taskId);
        if (task == null) {
            log.error("数据回流任务不存在, taskId={}", taskId);
            return;
        }

        // 检查是否可以执行（避免重复执行）
        if (task.getTaskStatus() == 1) {
            log.warn("任务正在执行中, taskId={}", taskId);
            return;
        }

        long startTime = System.currentTimeMillis();

        try {
            // 更新任务状态为处理中
            task.setTaskStatus(1);
            task.setExecuteStartTime(new Date());
            task.setErrorMessage(null);
            dataReflowTaskMapper.updateById(task);

            log.info("========== 开始执行数据回流任务, taskId={} ==========", taskId);

            // 1. 查询时间范围内的日志数据
            List<VideoTaskLog> logs = queryLogsByTimeRange(task.getStartTime(), task.getEndTime());
            log.info("查询到日志数据 {} 条", logs.size());

            if (logs.isEmpty()) {
                completeTask(task, startTime, "无数据需要处理");
                return;
            }

            task.setTotalLogs(logs.size());
            dataReflowTaskMapper.updateById(task);

            // 2. 按模型分组处理
            Map<Long, List<VideoTaskLog>> logsByModel = groupLogsByModel(logs);

            // 3. 生成文件夹名称
            String folderName = DateUtil.format(task.getCreateTime(), "yyyyMMddHHmm");
            String basePath = reflowProperties.getBasePath() + File.separator + folderName;

            // 4. 并行处理每个模型的数据
            AtomicInteger processedCount = new AtomicInteger(0);
            AtomicInteger successCount = new AtomicInteger(0);
            AtomicInteger failedCount = new AtomicInteger(0);
            Set<Long> modelIds = ConcurrentHashMap.newKeySet();
            Map<Long, String> modelNameMap = new ConcurrentHashMap<>();
            Map<Long, String> modelVersionNameMap = new ConcurrentHashMap<>();

            List<CompletableFuture<Void>> futures = new ArrayList<>();

            for (Map.Entry<Long, List<VideoTaskLog>> entry : logsByModel.entrySet()) {
                Long modelId = entry.getKey();
                List<VideoTaskLog> modelLogs = entry.getValue();

                CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                    try {
                        ModelVersionVo modelVersion = modelVersionService.getByModelId(modelId);
                        String modelVersionName = modelVersion != null ? modelVersion.getVersion() : "v1";

                        // 通过modelId获取modelName
                        String modelName = "model_" + modelId;
                        if (modelVersion != null && modelVersion.getModelId() != null) {
                            var model = modelService.selectModelById(modelVersion.getModelId());
                            if (model != null) {
                                modelName = model.getName();
                            }
                        }

                        // 保存模型名称和版本名称
                        modelNameMap.put(modelId, modelName);
                        modelVersionNameMap.put(modelId, modelVersionName);

                        processModelData(modelId, modelName, modelVersionName, modelLogs, basePath,
                            processedCount, successCount, failedCount);
                        modelIds.add(modelId);

                        log.info("模型 {}({}) 数据处理完成, 日志数: {}", modelName, modelVersionName, modelLogs.size());

                    } catch (Exception e) {
                        log.error("模型 {} 数据处理失败", modelId, e);
                        failedCount.addAndGet(modelLogs.size());
                    }
                }, executorService);

                futures.add(future);
            }

            // 等待所有任务完成
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                .get(2, TimeUnit.HOURS); // 最多等待2小时

            // 5. 更新任务状态
            task.setModelIds(modelIds.stream()
                .map(String::valueOf)
                .collect(Collectors.joining(",")));

            // 设置模型名称和版本名称
            task.setModelNames(modelIds.stream()
                .map(modelNameMap::get)
                .filter(Objects::nonNull)
                .collect(Collectors.joining(",")));

            task.setModelVersionNames(modelIds.stream()
                .map(modelVersionNameMap::get)
                .filter(Objects::nonNull)
                .collect(Collectors.joining(",")));

            task.setFileSavePath(basePath);
            task.setProcessedLogs(processedCount.get());
            task.setSuccessLogs(successCount.get());
            task.setFailedLogs(failedCount.get());

            completeTask(task, startTime, null);

            log.info("========== 数据回流任务执行完成, taskId={}, 总数: {}, 成功: {}, 失败: {}, 耗时: {}ms ==========",
                taskId, processedCount.get(), successCount.get(), failedCount.get(),
                System.currentTimeMillis() - startTime);

        } catch (TimeoutException e) {
            log.error("数据回流任务执行超时, taskId={}", taskId, e);
            failTask(task, startTime, "任务执行超时");
        } catch (Exception e) {
            log.error("数据回流任务执行失败, taskId={}", taskId, e);
            failTask(task, startTime, e.getMessage());
        }
    }

    /**
     * 完成任务
     */
    private void completeTask(DataReflowTask task, long startTime, String message) {
        long duration = System.currentTimeMillis() - startTime;
        task.setTaskStatus(2); // 已完成
//        task.setIsProcessed("1");
        task.setExecuteEndTime(new Date());
        task.setDurationMs(duration);
        if (message != null) {
            task.setErrorMessage(message);
        }
        dataReflowTaskMapper.updateById(task);
    }

    /**
     * 标记任务失败
     */
    private void failTask(DataReflowTask task, long startTime, String errorMessage) {
        long duration = System.currentTimeMillis() - startTime;
        task.setTaskStatus(3); // 失败
        task.setExecuteEndTime(new Date());
        task.setDurationMs(duration);
        task.setErrorMessage(errorMessage);

        // 判断是否需要重试
        if (shouldRetry(task)) {
            scheduleRetry(task);
        } else {
            dataReflowTaskMapper.updateById(task);
        }
    }

    /**
     * 判断是否应该重试
     */
    private boolean shouldRetry(DataReflowTask task) {
        return task.getRetryCount() < reflowProperties.getMaxRetryCount();
    }

    /**
     * 调度重试
     */
    private void scheduleRetry(DataReflowTask task) {
        int retryCount = task.getRetryCount() + 1;
        task.setRetryCount(retryCount);
        task.setTaskStatus(0); // 重置为待处理
        task.setNextRetryTime(DateUtil.offsetMinute(new Date(), reflowProperties.getRetryIntervalMinutes()));
        task.setErrorMessage("将在第" + retryCount + "次重试");
        dataReflowTaskMapper.updateById(task);

        log.info("任务将重试, taskId={}, 第{}次重试, 重试时间: {}",
            task.getId(), retryCount, task.getNextRetryTime());
    }

    /**
     * 查询时间范围内的日志数据
     */
    private List<VideoTaskLog> queryLogsByTimeRange(Date startTime, Date endTime) {
        LambdaQueryWrapper<VideoTaskLog> wrapper = new LambdaQueryWrapper<>();
        wrapper.ge(VideoTaskLog::getLogTime, startTime)
            .lt(VideoTaskLog::getLogTime, endTime)
            .isNotNull(VideoTaskLog::getOriginalResult)
            .ne(VideoTaskLog::getOriginalResult, "")
            .orderByAsc(VideoTaskLog::getLogTime);

        return videoTaskLogMapper.selectList(wrapper);
    }

    /**
     * 按模型分组日志
     */
    private Map<Long, List<VideoTaskLog>> groupLogsByModel(List<VideoTaskLog> logs) {
        Map<Long, List<VideoTaskLog>> grouped = new HashMap<>();

        for (VideoTaskLog taskLog : logs) {
            try {
                AnalysisResultVo result = JsonUtils.parseObject(
                    taskLog.getOriginalResult(),
                    AnalysisResultVo.class
                );

                if (result != null && result.getBoxes() != null && !result.getBoxes().isEmpty()) {
                    // 获取第一个box的modelVersionId
                    Long modelVersionId = result.getBoxes().get(0).getModelVersionId();

                    if (modelVersionId != null) {
                        ModelVersionVo modelVersion = modelVersionService.selectModelVersionById(modelVersionId);
                        if (modelVersion != null) {
                            Long modelId = modelVersion.getModelId();
                            grouped.computeIfAbsent(modelId, k -> new ArrayList<>()).add(taskLog);
                        }
                    }
                }
            } catch (Exception e) {

                log.warn("解析日志original_result失败, logId={}", taskLog.getLogId(), e);
            }
        }

        return grouped;
    }

    /**
     * 处理单个模型的数据
     */
    private void processModelData(Long modelId, String modelName, String modelVersionName, List<VideoTaskLog> logs, String basePath,
                                  AtomicInteger processedCount, AtomicInteger successCount,
                                  AtomicInteger failedCount) throws IOException {
        // 创建目录结构: basePath/modelName/modelVersionName/{images,labels}
        String modelPath = basePath + File.separator + modelName + File.separator + modelVersionName;
        String imagesPath = modelPath + File.separator + "images";
        String labelsPath = modelPath + File.separator + "labels";

        Files.createDirectories(Paths.get(imagesPath));
        Files.createDirectories(Paths.get(labelsPath));

        // 处理每条日志
        for (VideoTaskLog logEntry : logs) {
            try {
                processSingleLog(logEntry, imagesPath, labelsPath);
                successCount.incrementAndGet();
            } catch (Exception e) {
                log.error("处理单条日志失败, logId={}", logEntry.getLogId(), e);
                failedCount.incrementAndGet();
            } finally {
                processedCount.incrementAndGet();
            }
        }
    }

    /**
     * 处理单条日志
     */
    private void processSingleLog(VideoTaskLog log, String imagesPath, String labelsPath)
        throws IOException {
        // 1. 下载并保存原图
        String imageName = saveOriginalImage(log.getOriginalImageUrl(), imagesPath, log.getLogId());

        if (imageName == null) {
            throw new IOException("原图保存失败");
        }

        // 2. 解析original_result并生成YOLO格式标注文件
        String labelFileName = imageName.substring(0, imageName.lastIndexOf(".")) + ".txt";
        String labelFilePath = labelsPath + File.separator + labelFileName;

        parseAndSaveLabels(log.getOriginalResult(), labelFilePath);
    }

    /**
     * 保存原图（带超时控制）
     */
    private String saveOriginalImage(String imageUrl, String imagesPath, Long logId) {
        if (imageUrl == null || imageUrl.isEmpty()) {
            log.warn("图片URL为空, logId={}", logId);
            return null;
        }

        try {
            String fileName = "log_" + logId + ".jpg";
            String fullPath = imagesPath + File.separator + fileName;

            // 使用HttpUtil下载图片（带超时）
            byte[] imageBytes = HttpUtil.createGet(imageUrl)
                .timeout(reflowProperties.getDownloadTimeout() * 1000)
                .execute()
                .bodyBytes();

            FileUtil.writeBytes(imageBytes, fullPath);

            log.debug("保存图片成功: {}, 大小: {}KB", fullPath, imageBytes.length / 1024);
            return fileName;

        } catch (Exception e) {
            log.error("保存原图失败, logId={}, imageUrl={}", logId, imageUrl, e);
            return null;
        }
    }

    /**
     * 解析并保存YOLO格式标注
     */
    private void parseAndSaveLabels(String originalResult, String labelFilePath)
        throws IOException {
        AnalysisResultVo result = JsonUtils.parseObject(originalResult, AnalysisResultVo.class);

        if (result == null || result.getBoxes() == null || result.getBoxes().isEmpty()) {
            return;
        }

        List<String> lines = new ArrayList<>();

        int imageWidth = result.getOriginalWidth() > 0 ? result.getOriginalWidth() : 1;
        int imageHeight = result.getOriginalHeight() > 0 ? result.getOriginalHeight() : 1;

        for (AnalysisResultVo.BBox box : result.getBoxes()) {
            if (box.getLabelId() == null) {
                continue;
            }

            // 设置classId
            LabelVo labelVo = labelService.selectLabelById(box.getLabelId());

            // 计算归一化的中心点和宽高
            float xCenter = (box.getX1() + box.getX2()) / 2.0f / imageWidth;
            float yCenter = (box.getY1() + box.getY2()) / 2.0f / imageHeight;
            float width = (box.getX2() - box.getX1()) / (float) imageWidth;
            float height = (box.getY2() - box.getY1()) / (float) imageHeight;

            // 确保坐标在[0,1]范围内
            xCenter = Math.max(0.0f, Math.min(1.0f, xCenter));
            yCenter = Math.max(0.0f, Math.min(1.0f, yCenter));
            width = Math.max(0.0f, Math.min(1.0f, width));
            height = Math.max(0.0f, Math.min(1.0f, height));

            // YOLO格式: classId x_center y_center width height
            String line = String.format("%d %.6f %.6f %.6f %.6f",
                labelVo.getClassId(), xCenter, yCenter, width, height);
            lines.add(line);
        }

        // 写入文件
        if (!lines.isEmpty()) {
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(labelFilePath))) {
                for (String line : lines) {
                    writer.write(line);
                    writer.newLine();
                }
            }
            log.debug("标注文件已保存: {}, 框数: {}", labelFilePath, lines.size());
        }
    }

    @Override
    public TableDataInfo<DataReflowTaskVo> queryPageList(DataReflowTaskVo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<DataReflowTask> wrapper = new LambdaQueryWrapper<>();

        // 添加查询条件
        if (bo.getTaskStatus() != null) {
            wrapper.eq(DataReflowTask::getTaskStatus, bo.getTaskStatus());
        }
        if (bo.getIsProcessed() != null) {
            wrapper.eq(DataReflowTask::getIsProcessed, bo.getIsProcessed());
        }

        wrapper.orderByDesc(DataReflowTask::getCreateTime);

        Page<DataReflowTaskVo> page = dataReflowTaskMapper.selectVoPage(pageQuery.build(), wrapper);
        return TableDataInfo.build(page);
    }

    @Override
    public DataReflowTaskVo getById(Long id) {
        DataReflowTaskVo vo = dataReflowTaskMapper.selectVoById(id);
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateProcessed(Long id, String isProcessed) {
        DataReflowTask task = dataReflowTaskMapper.selectById(id);
        if (task == null) {
            throw new RuntimeException("任务不存在");
        }

        // 验证参数
        if (!"0".equals(isProcessed) && !"1".equals(isProcessed)) {
            throw new RuntimeException("处理状态只能为0或1");
        }

        task.setIsProcessed(isProcessed);
        dataReflowTaskMapper.updateById(task);

        log.info("更新任务处理状态成功, taskId={}, isProcessed={}", id, isProcessed);
    }
}
