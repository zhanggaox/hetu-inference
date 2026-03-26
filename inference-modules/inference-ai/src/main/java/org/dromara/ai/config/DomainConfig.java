package org.dromara.ai.config;

import com.baomidou.dynamic.datasource.DynamicRoutingDataSource;
import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import javax.sql.DataSource;

/**
 * DomainConfig
 *
 * @author zhanggaoxue
 * @since 2025-11-20  11:51:11
 */
@EnableScheduling
@Configuration
@EnableConfigurationProperties({FlywayProperties.class, EngineProperties.class, OnnxProperties.class})
public class DomainConfig {

    @Bean(initMethod = "migrate")
    public Flyway flyway(FlywayProperties flywayProperties, DataSource dataSource) {
        // 从动态数据源中获取 master 库的连接池
        DynamicRoutingDataSource dynamicDataSource = (DynamicRoutingDataSource) dataSource;
        DataSource masterDataSource = dynamicDataSource.getDataSource("master");

        return Flyway.configure()
            .dataSource(masterDataSource)
            .locations(flywayProperties.getLocations().get(0))
            .baselineOnMigrate(flywayProperties.isBaselineOnMigrate())
            .baselineVersion(flywayProperties.getBaselineVersion())
            .placeholders(flywayProperties.getPlaceholders())
            .baselineDescription(flywayProperties.getBaselineDescription())
            .outOfOrder(flywayProperties.isOutOfOrder())
            .load();
    }
}
