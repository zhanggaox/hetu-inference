package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.Scene;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

import java.util.List;

/**
 * SceneMapper
 *
 * @author zhanggaoxue
 * @since 2025-09-02  17:28:34
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface SceneMapper extends BaseMapperPlus<Scene, SceneVo> {

    /**
     * 根据场景ID获取模型版本ID列表
     *
     * @param sceneId 场景ID
     * @return 模型版本ID列表
     */
    List<Long> getModelVersionIdListBySceneId(Long sceneId);
}
