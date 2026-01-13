package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.VideoProcessingTask;
import org.dromara.ai.domain.vo.VideoProcessingTaskVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * VideoProcessingTaskMapper
 *
 * @author zhanggaoxue
 * @since 2025-08-28  16:04:31
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface VideoProcessingTaskMapper extends BaseMapperPlus<VideoProcessingTask, VideoProcessingTaskVo> {

}
