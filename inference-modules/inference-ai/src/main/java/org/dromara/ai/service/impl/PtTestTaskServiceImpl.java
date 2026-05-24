package org.dromara.ai.service.impl;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.PtTestFileResult;
import org.dromara.ai.domain.PtTestTask;
import org.dromara.ai.domain.bo.PtTestTaskBo;
import org.dromara.ai.domain.vo.PtFileDirVo;
import org.dromara.ai.domain.vo.PtOutputFileVo;
import org.dromara.ai.domain.vo.PtTestFileResultVo;
import org.dromara.ai.domain.vo.PtTestTaskVo;
import org.dromara.ai.enumeration.PtTestTaskStatusEnum;
import org.dromara.ai.mapper.PtTestFileResultMapper;
import org.dromara.ai.mapper.PtTestTaskMapper;
import org.dromara.ai.service.IPtTestTaskService;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * PT测试任务Service实现
 *
 * @author zhanggaoxue
 * @since 2026-04-13
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PtTestTaskServiceImpl implements IPtTestTaskService {

    private final PtTestTaskMapper ptTestTaskMapper;
    private final PtTestFileResultMapper ptTestFileResultMapper;

    @Value("${pt-test.default-model-dir:/ai/3_archive/models}")
    private String defaultModelDir;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createTestTask(PtTestTaskBo bo) {
        // 参数校验
        validateTaskRequest(bo);

        // 设置默认值
        if (bo.getImgsz() == null) bo.setImgsz(1280);
        if (bo.getConf() == null) bo.setConf(0.5f);
        if (bo.getIou() == null) bo.setIou(0.2f);
        if (bo.getMaxDet() == null) bo.setMaxDet(10);
        if (bo.getSaveResult() == null) bo.setSaveResult(1);
        if (bo.getSaveTxt() == null) bo.setSaveTxt(0);
        if (bo.getStreamMode() == null) bo.setStreamMode(0);
        if (bo.getVerbose() == null) bo.setVerbose(0);
        if (bo.getVideoResizeWidth() == null || bo.getVideoResizeWidth() == 0) bo.setVideoResizeWidth(-1);

        // 创建任务记录（状态为PENDING，由定时任务扫描处理）
        PtTestTask task = new PtTestTask();
        BeanUtils.copyProperties(bo, task);
        task.setStatus(PtTestTaskStatusEnum.PENDING.getCode());
        task.setProgress(0);
        task.setTotalFiles(0);
        task.setProcessedFiles(0);
        task.setSuccessFiles(0);
        task.setFailedFiles(0);

        ptTestTaskMapper.insert(task);
        Long taskId = task.getTaskId();

        log.info("创建PT测试任务成功: taskId={}, modelPath={}, mediaPath={}, 等待定时任务调度",
            taskId, bo.getModelPath(), bo.getMediaSourcePath());

        return taskId;
    }

    @Override
    public TableDataInfo<PtTestTaskVo> queryPageList(PtTestTaskBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<PtTestTask> lqw = buildQueryWrapper(bo);

        Page<PtTestTaskVo> result = ptTestTaskMapper.selectVoPage(pageQuery.build(), lqw);

        // 填充状态描述
        result.getRecords().forEach(vo -> {
            vo.setStatusDesc(PtTestTaskStatusEnum.getNameByCode(vo.getStatus()));
        });

        return TableDataInfo.build(result);
    }

    @Override
    public PtTestTaskVo queryById(Long taskId) {
        PtTestTaskVo vo = ptTestTaskMapper.selectVoById(taskId);
        if (vo != null) {
            vo.setStatusDesc(PtTestTaskStatusEnum.getNameByCode(vo.getStatus()));
            // 查询文件级结果
            List<PtTestFileResultVo> fileResults = ptTestFileResultMapper.selectByTaskId(taskId);
            vo.setFileResults(fileResults);
        }
        return vo;
    }

    @Override
    public List<PtFileDirVo> getDirectoryStructure(String fileType, String modelDir) {
        if (StrUtil.isBlank(modelDir)) {
            modelDir = defaultModelDir; // 默认模型目录
        }

        log.info("查询目录结构: modelDir={}, defaultModelDir={}, fileType={}",
            modelDir, defaultModelDir, fileType);

        File dir = new File(modelDir);
        if (!dir.exists() || !dir.isDirectory()) {
            log.warn("目录不存在或不是目录: {}, exists={}, isDirectory={}",
                modelDir, dir.exists(), dir.isDirectory());
            return Collections.emptyList();
        }

        // 如果fileType为空,默认为folder
        if (StrUtil.isBlank(fileType)) {
            fileType = "folder";
        }

        return scanDirectory(dir, fileType);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean cancelTask(Long taskId) {
        PtTestTask task = ptTestTaskMapper.selectById(taskId);
        if (task == null) {
            throw new ServiceException("任务不存在");
        }

        if (!PtTestTaskStatusEnum.PENDING.getCode().equals(task.getStatus()) &&
            !PtTestTaskStatusEnum.PROCESSING.getCode().equals(task.getStatus())) {
            throw new ServiceException("当前状态不允许取消");
        }

        PtTestTask updateTask = new PtTestTask();
        updateTask.setTaskId(taskId);
        updateTask.setStatus(PtTestTaskStatusEnum.CANCELLED.getCode());
        updateTask.setEndTime(new Date());

        return ptTestTaskMapper.updateById(updateTask) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteTask(Long taskId) {
        return ptTestTaskMapper.deleteById(taskId) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void onFileCompleted(String taskId, String filePath, String status,
                                Integer gpuId, Integer totalDetections,
                                Float elapsedSeconds, String errorMessage,
                                Integer totalFiles, Integer processedFiles,
                                String detectionJson) {
        Long tid = Long.parseLong(taskId);

        // 更新任务进度
        PtTestTask updateTask = new PtTestTask();
        updateTask.setTaskId(tid);
        updateTask.setProcessedFiles(processedFiles);
        updateTask.setTotalFiles(totalFiles);
        if (totalFiles > 0) {
            updateTask.setProgress((int) ((processedFiles * 100.0) / totalFiles));
        }
        ptTestTaskMapper.updateById(updateTask);

        // 保存文件结果
        PtTestFileResult fileResult = new PtTestFileResult();
        fileResult.setTaskId(tid);
        fileResult.setFilePath(filePath);
        fileResult.setFileName(FileUtil.getName(filePath));

        fileResult.setStatus(status);
        fileResult.setGpuId(gpuId);
        fileResult.setTotalDetections(totalDetections);
        fileResult.setElapsedSeconds(elapsedSeconds);
        fileResult.setErrorMessage(errorMessage);
        fileResult.setDetectionJson(detectionJson);
        fileResult.setProcessTime(new Date());
        ptTestFileResultMapper.insert(fileResult);

        // 更新成功/失败计数
        if ("ok".equals(status)) {
            incrementSuccessFiles(tid);
        } else {
            incrementFailedFiles(tid);
        }

        log.info("收到文件完成回调: taskId={}, filePath={}, status={}", taskId, filePath, status);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void onTaskCompleted(String taskId, String outputDir, String summaryJson,
                                Float elapsedSeconds, Integer totalFiles,
                                Integer successFiles, Integer failedFiles) {
        Long tid = Long.parseLong(taskId);

        PtTestTask updateTask = new PtTestTask();
        updateTask.setTaskId(tid);
        updateTask.setStatus(PtTestTaskStatusEnum.COMPLETED.getCode());
        updateTask.setProgress(100);
        updateTask.setOutputDir(outputDir);
        updateTask.setSummaryJson(summaryJson);
        updateTask.setElapsedSeconds(elapsedSeconds);
        updateTask.setTotalFiles(totalFiles);
        updateTask.setSuccessFiles(successFiles);
        updateTask.setFailedFiles(failedFiles);
        updateTask.setEndTime(new Date());

        ptTestTaskMapper.updateById(updateTask);
        log.info("收到任务完成回调: taskId={}", taskId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void onTaskFailed(String taskId, String errorMessage, String errorDetail) {
        Long tid = Long.parseLong(taskId);
        String fullError = errorMessage;
        if (StrUtil.isNotBlank(errorDetail)) {
            fullError += "\n" + errorDetail;
        }
        updateTaskStatus(tid, PtTestTaskStatusEnum.FAILED, fullError);
        log.error("收到任务失败回调: taskId={}, error={}", taskId, errorMessage);
    }

    @Override
    public List<PtOutputFileVo> getOutputFiles(String outputDir) {
        if (StrUtil.isBlank(outputDir)) {
            log.warn("输出目录路径为空");
            return Collections.emptyList();
        }

        File dir = new File(outputDir + "/results");
        if (!dir.exists() || !dir.isDirectory()) {
            log.warn("输出目录不存在或不是目录: {}", outputDir);
            return Collections.emptyList();
        }

        log.info("扫描输出目录: {}", outputDir);
        return scanOutputDirectory(dir);
    }

// ==================== 私有方法 ====================

    private void validateTaskRequest(PtTestTaskBo bo) {
        if (StrUtil.isBlank(bo.getModelPath())) {
            throw new ServiceException("模型路径不能为空");
        }
        if (StrUtil.isBlank(bo.getMediaSourcePath())) {
            throw new ServiceException("媒体源路径不能为空");
        }
        if (!new File(bo.getModelPath()).exists()) {
            throw new ServiceException("模型文件不存在 " + bo.getModelPath());
        }
        if (!new File(bo.getMediaSourcePath()).exists()) {
            throw new ServiceException("媒体源路径不存在: " + bo.getMediaSourcePath());
        }
    }

    private void updateTaskStatus(Long taskId, PtTestTaskStatusEnum status, String errorMessage) {
        PtTestTask updateTask = new PtTestTask();
        updateTask.setTaskId(taskId);
        updateTask.setStatus(status.getCode());
        updateTask.setErrorMessage(errorMessage);
        updateTask.setEndTime(new Date());
        ptTestTaskMapper.updateById(updateTask);
    }

    private void incrementSuccessFiles(Long taskId) {
        ptTestTaskMapper.update(null,
            Wrappers.<PtTestTask>lambdaUpdate()
                .eq(PtTestTask::getTaskId, taskId)
                .setSql("success_files = success_files + 1"));
    }

    private void incrementFailedFiles(Long taskId) {
        ptTestTaskMapper.update(null,
            Wrappers.<PtTestTask>lambdaUpdate()
                .eq(PtTestTask::getTaskId, taskId)
                .setSql("failed_files = failed_files + 1"));
    }

    private LambdaQueryWrapper<PtTestTask> buildQueryWrapper(PtTestTaskBo bo) {
        LambdaQueryWrapper<PtTestTask> lqw = new LambdaQueryWrapper<>();
        lqw.eq(StrUtil.isNotBlank(bo.getTaskName()), PtTestTask::getTaskName, bo.getTaskName())
            .eq(bo.getStatus() != null, PtTestTask::getStatus, bo.getStatus())
            .like(StrUtil.isNotBlank(bo.getModelPath()), PtTestTask::getModelPath, bo.getModelPath())
            .orderByDesc(PtTestTask::getCreateTime);
        return lqw;
    }

    /**
     * 扫描目录结构
     *
     * @param dir      目录
     * @param fileType 文件类型: folder-仅返回文件夹, pt-返回文件夹及.pt文件
     * @return 目录结构列表
     */
    private List<PtFileDirVo> scanDirectory(File dir, String fileType) {
        List<PtFileDirVo> result = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return result;
        }

        // 按名称排序
        Arrays.sort(files, (f1, f2) -> f1.getName().compareToIgnoreCase(f2.getName()));

        for (File file : files) {
            // 跳过隐藏文件
            if (file.isHidden()) {
                continue;
            }

            if (file.isDirectory()) {
                // 处理文件夹
                PtFileDirVo folderVo = new PtFileDirVo();
                folderVo.setName(file.getName());
                folderVo.setPath(file.getAbsolutePath());
                folderVo.setType("folder");

                // 如果fileType为pt，需要递归扫描子目录中的.pt文件
                if ("pt".equals(fileType)) {
                    List<PtFileDirVo> children = scanDirectoryForPtFiles(file);
                    folderVo.setChildren(children);
                }

                result.add(folderVo);
            } else if ("pt".equals(fileType) && file.getName().toLowerCase().endsWith(".pt")) {
                // 如果fileType为pt，且当前目录下有.pt文件，也返回
                PtFileDirVo fileVo = new PtFileDirVo();
                fileVo.setName(file.getName());
                fileVo.setPath(file.getAbsolutePath());
                fileVo.setType("file");
                result.add(fileVo);
            }
        }

        return result;
    }

    /**
     * 扫描目录及其子目录中的.pt文件
     *
     * @param dir 目录
     * @return .pt文件列表
     */
    private List<PtFileDirVo> scanDirectoryForPtFiles(File dir) {
        List<PtFileDirVo> result = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return result;
        }

        // 按名称排序，文件夹在前
        Arrays.sort(files, (f1, f2) -> {
            if (f1.isDirectory() && !f2.isDirectory()) return -1;
            if (!f1.isDirectory() && f2.isDirectory()) return 1;
            return f1.getName().compareToIgnoreCase(f2.getName());
        });

        for (File file : files) {
            // 跳过隐藏文件
            if (file.isHidden()) {
                continue;
            }

            if (file.isDirectory()) {
                // 递归扫描子目录
                PtFileDirVo folderVo = new PtFileDirVo();
                folderVo.setName(file.getName());
                folderVo.setPath(file.getAbsolutePath());
                folderVo.setType("folder");

                List<PtFileDirVo> children = scanDirectoryForPtFiles(file);
                if (!children.isEmpty()) {
                    folderVo.setChildren(children);
                    result.add(folderVo);
                }
            } else if (file.getName().toLowerCase().endsWith(".pt")) {
                // 添加.pt文件
                PtFileDirVo fileVo = new PtFileDirVo();
                fileVo.setName(file.getName());
                fileVo.setPath(file.getAbsolutePath());
                fileVo.setType("file");
                result.add(fileVo);
            }
        }

        return result;
    }

    /**
     * 扫描输出目录中的图片和视频文件
     *
     * @param dir 输出目录
     * @return 文件列表
     */
    private List<PtOutputFileVo> scanOutputDirectory(File dir) {
        List<PtOutputFileVo> result = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return result;
        }

        // 定义图片文件扩展名
        List<String> imageExtensions = Arrays.asList("jpg", "jpeg", "png", "bmp", "gif", "webp");
        // 定义视频文件扩展名
        List<String> videoExtensions = Arrays.asList("mp4", "avi", "mov", "mkv", "flv", "wmv", "webm");

        // 按名称排序
        Arrays.sort(files, (f1, f2) -> f1.getName().compareToIgnoreCase(f2.getName()));

        for (File file : files) {
            // 跳过隐藏文件和文件夹
            if (file.isHidden() || file.isDirectory()) {
                continue;
            }

            String fileName = file.getName().toLowerCase();
            String fileType = null;

            // 判断文件类型
            for (String ext : imageExtensions) {
                if (fileName.endsWith("." + ext)) {
                    fileType = "image";
                    break;
                }
            }

            if (fileType == null) {
                for (String ext : videoExtensions) {
                    if (fileName.endsWith("." + ext)) {
                        fileType = "video";
                        break;
                    }
                }
            }

            // 只添加图片和视频文件
            if (fileType != null) {
                PtOutputFileVo vo = new PtOutputFileVo();
                vo.setFileName(file.getName());
                vo.setFilePath(file.getAbsolutePath());
                vo.setFileType(fileType);
                vo.setFileSize(file.length());
                vo.setCreateTime(new Date(file.lastModified()).toString());
                result.add(vo);
            }
        }

        return result;
    }
}
