package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.Camera;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * CameraMapper
 *
 * @author zhanggaoxue
 * @since 2025-08-18  15:54:06
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface CameraMapper extends BaseMapperPlus<Camera, CameraVo> {

    default Camera selectByCameraId(String cameraId) {
        return selectOne(Wrappers.<Camera>lambdaQuery().eq(Camera::getCameraId, cameraId));
    }
}
