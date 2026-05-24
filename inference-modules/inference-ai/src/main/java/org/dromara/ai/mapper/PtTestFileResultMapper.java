package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.dromara.ai.domain.PtTestFileResult;
import org.dromara.ai.domain.vo.PtTestFileResultVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

import java.util.List;

/**
 * PT测试文件结果Mapper接口
 *
 * @author zhanggaoxue
 * @since 2026-04-13
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface PtTestFileResultMapper extends BaseMapperPlus<PtTestFileResult, PtTestFileResultVo> {

    /**
     * 根据任务ID查询文件结果列表
     */
    @Select("SELECT * FROM ai_pt_test_file_result WHERE task_id = #{taskId} ORDER BY create_time ASC")
    List<PtTestFileResultVo> selectByTaskId(Long taskId);
}
