package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.vo.ImageProcessingTaskVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * ImageProcessingTaskMapper
 *
 * @author zhanggaoxue
 * @since 2025-08-19  10:54:04
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface ImageProcessingTaskMapper extends BaseMapperPlus<ImageProcessingTask, ImageProcessingTaskVo> {

}
