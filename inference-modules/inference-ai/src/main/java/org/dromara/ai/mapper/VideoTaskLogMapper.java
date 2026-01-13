package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.VideoTaskLog;
import org.dromara.ai.domain.vo.VideoTaskLogVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * 视频任务分析日志Mapper接口
 *
 * @author zhanggaoxue
 * @since 2025-08-28
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface VideoTaskLogMapper extends BaseMapperPlus<VideoTaskLog, VideoTaskLogVo> {

}
