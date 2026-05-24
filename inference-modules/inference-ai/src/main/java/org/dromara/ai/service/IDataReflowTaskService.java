package org.dromara.ai.service;

import org.dromara.ai.domain.DataReflowTask;
import org.dromara.ai.domain.vo.DataReflowTaskVo;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;

/**
 * 数据回流任务Service接口
 *
 * @author zhanggaoxue
 * @since 2026-04-27
 */
public interface IDataReflowTaskService {

    /**
     * 创建数据回流任务
     *
     * @return 任务对象
     */
    DataReflowTask createReflowTask();

    /**
     * 执行数据回流任务
     *
     * @param taskId 任务ID
     */
    void executeReflowTask(Long taskId);

    /**
     * 分页查询
     *
     * @param bo        查询条件
     * @param pageQuery 分页参数
     * @return 分页结果
     */
    TableDataInfo<DataReflowTaskVo> queryPageList(DataReflowTaskVo bo, PageQuery pageQuery);

    /**
     * 根据ID查询
     *
     * @param id 任务ID
     * @return 任务详情
     */
    DataReflowTaskVo getById(Long id);

    /**
     * 更新处理状态
     *
     * @param id          任务ID
     * @param isProcessed 是否已处理：0-未处理 1-已处理
     */
    void updateProcessed(Long id, String isProcessed);

    /**
     * 手动创建并执行数据回流任务
     *
     * @param startTime 开始时间（格式：yyyy-MM-dd HH:mm:ss）
     * @param endTime   结束时间（格式：yyyy-MM-dd HH:mm:ss）
     * @return 任务ID
     */
    Long createAndExecuteTask(String startTime, String endTime);
}
