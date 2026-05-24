package org.dromara.ai.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.dromara.ai.domain.SceneNotifyDedupConfig;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

/**
 * 场景告警去重配置Mapper
 *
 * @author zhanggaoxue
 * @since 2026-04-24
 */
@Mapper
public interface SceneNotifyDedupConfigMapper extends BaseMapperPlus<SceneNotifyDedupConfig, SceneNotifyDedupConfig> {
}
