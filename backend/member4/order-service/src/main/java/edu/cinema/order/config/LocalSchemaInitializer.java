package edu.cinema.order.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import javax.sql.DataSource;
import java.sql.Connection;

/** local / scheduledemo profile：在 master 与 replica 数据源上执行 schema-h2.sql（幂等）。 */
@Configuration
@Profile({"local", "scheduledemo"})
public class LocalSchemaInitializer {

    private static final Logger log = LoggerFactory.getLogger(LocalSchemaInitializer.class);

    @Bean
    public Object initLocalSchema(@Qualifier("masterDataSource") DataSource master,
                                  @Qualifier("replicaDataSource") DataSource replica) {
        apply(master, "master");
        apply(replica, "replica");
        return new Object();
    }

    private static void apply(DataSource ds, String name) {
        try (Connection connection = ds.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("schema-h2.sql"));
            log.info("local_schema applied on {} datasource", name);
        } catch (Exception e) {
            throw new IllegalStateException("schema init failed on " + name, e);
        }
    }
}
