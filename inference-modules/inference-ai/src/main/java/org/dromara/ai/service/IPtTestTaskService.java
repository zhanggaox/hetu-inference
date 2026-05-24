package org.dromara.ai.service;

import org.dromara.ai.domain.bo.PtTestTaskBo;
import org.dromara.ai.domain.vo.PtFileDirVo;
import org.dromara.ai.domain.vo.PtOutputFileVo;
import org.dromara.ai.domain.vo.PtTestTaskVo;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;

import java.util.List;

/**
 * PT测试任务Service接口
 *
 * @author zhanggaoxue
 * @since 2026-04-13
 */
public interface IPtTestTaskService {

    /**
     * 创建PT测试任务
     */
    Long createTestTask(PtTestTaskBo bo);

    /**
     * 查询任务列表
     */
    TableDataInfo<PtTestTaskVo> queryPageList(PtTestTaskBo bo, PageQuery pageQuery);

    /**
     * 查询任务详情
     */
    PtTestTaskVo queryById(Long taskId);

    /**
     * 获取可用模型目录结构
     *
     * @param fileType 文件类型: folder-仅返回文件夹, pt-返回文件夹及.pt文件
     * @param modelDir 模型目录(可选,不传则使用默认目录)
     * @return 目录结构列表
     */
    List<PtFileDirVo> getDirectoryStructure(String fileType, String modelDir);

    /**
     * 取消任务
     */
    boolean cancelTask(Long taskId);

    /**
     * 删除任务
     */
    boolean deleteTask(Long taskId);

    /**
     * 处理文件完成回调
     */
    void onFileCompleted(String taskId, String filePath, String status,
                         Integer gpuId, Integer totalDetections,
                         Float elapsedSeconds, String errorMessage,
                         Integer totalFiles, Integer processedFiles,
                         String detectionJson);

    /**
     * 处理任务完成回调
     */
    void onTaskCompleted(String taskId, String outputDir, String summaryJson,
                         Float elapsedSeconds, Integer totalFiles,
                         Integer successFiles, Integer failedFiles);

    /**
     * 处理任务失败回调
     */
    void onTaskFailed(String taskId, String errorMessage, String errorDetail);

    /**
     * 获取输出目录下的文件列表
     *
     * @param outputDir 输出目录路径
     * @return 文件列表
     */
    List<PtOutputFileVo> getOutputFiles(String outputDir);
}
