package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.MinioStorage;
import org.dromara.ai.domain.vo.MinioStorageVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * MinioStorageMapper
 *
 * @author zhanggaoxue
 * @since 2025-08-19  10:54:58
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface MinioStorageMapper extends BaseMapperPlus<MinioStorage, MinioStorageVo> {

}
