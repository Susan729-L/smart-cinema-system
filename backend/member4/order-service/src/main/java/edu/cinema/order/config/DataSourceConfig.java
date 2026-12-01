package edu.cinema.order.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;

import javax.sql.DataSource;
import java.util.Map;

/**
 * MySQL 主从读写分离数据源（P3）。
 *
 * <p>写操作与强一致读取走 master；{@link DataSourceRoute#replica} 包裹的
 * 只读查询走 replica。local profile 下 replica 默认复用 H2 同一地址，
 * middleware profile 下指向真实只读副本（3307）。</p>
 */
@Configuration
public class DataSourceConfig {

    @Bean
    @ConfigurationProperties(prefix = "cinema.datasource.master")
    public DataSourceProperties masterProperties() {
        return new DataSourceProperties();
    }

    @Bean
    @ConfigurationProperties(prefix = "cinema.datasource.replica")
    public DataSourceProperties replicaProperties() {
        return new DataSourceProperties();
    }

    @Bean
    @ConfigurationProperties(prefix = "cinema.datasource.master.hikari")
    public HikariDataSource masterDataSource(
            @Qualifier("masterProperties") DataSourceProperties props) {
        return props.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    }

    @Bean
    @ConfigurationProperties(prefix = "cinema.datasource.replica.hikari")
    public HikariDataSource replicaDataSource(
            @Qualifier("replicaProperties") DataSourceProperties props) {
        return props.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    }

    @Bean
    @Primary
    public DataSource routingDataSource(
            @Qualifier("masterDataSource") DataSource master,
            @Qualifier("replicaDataSource") DataSource replica) {
        AbstractRoutingDataSource routing = new AbstractRoutingDataSource() {
            @Override
            protected Object determineCurrentLookupKey() {
                return DataSourceRoute.get();
            }
        };
        routing.setTargetDataSources(Map.of(
                DataSourceRoute.MASTER, master,
                DataSourceRoute.REPLICA, replica));
        routing.setDefaultTargetDataSource(master);
        routing.afterPropertiesSet();
        return routing;
    }

    /** 业务代码统一使用该 JdbcTemplate：路由由 DataSourceRoute 决定。 */
    @Bean
    @Primary
    public JdbcTemplate jdbcTemplate(@Qualifier("routingDataSource") DataSource routing) {
        return new JdbcTemplate(routing);
    }
}
