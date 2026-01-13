package org.dromara.idp.config;

import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * PluginIdpMapperConfig
 *
 * @author zhanggaoxue
 * @since 2025-11-25  18:48:41
 */
@Configuration
@MapperScan(
    basePackages = "org.dromara.idp.mapper",
    annotationClass = Mapper.class
)
public class PluginIdpMapperConfig {
}
