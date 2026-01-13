package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.Channel;
import org.dromara.ai.domain.vo.ChannelVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * ChannelMapper
 *
 * @author zhanggaoxue
 * @since 2025-10-23  09:23:52
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface ChannelMapper extends BaseMapperPlus<Channel, ChannelVo> {

    /**
     * 根据摄像头ID查询通道信息
     */
    default ChannelVo selectByCameraId(String cameraId) {
        return selectVoOne(Wrappers.<Channel>lambdaQuery().eq(Channel::getCameraId, cameraId).last("limit 1"));
    }

}
