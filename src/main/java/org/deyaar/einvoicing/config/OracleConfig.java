package org.deyaar.einvoicing.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.util.Properties;

@Configuration
@EnableConfigurationProperties(DeyaarProperties.class)
public class OracleConfig {
    @Bean
    public DataSource dataSource(DeyaarProperties properties) {
        DeyaarProperties.Oracle oracle = properties.getOracle();
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(oracle.getUrl());
        dataSource.setUsername(oracle.getUsername());
        dataSource.setPassword(oracle.getPassword());
        dataSource.setDriverClassName("oracle.jdbc.OracleDriver");
        Properties connection = new Properties();
        connection.setProperty("oracle.net.tns_admin", oracle.getTnsAdmin());
        connection.setProperty(
                "oracle.net.wallet_location",
                "(SOURCE=(METHOD=file)(METHOD_DATA=(DIRECTORY=" + oracle.getWallet() + ")))"
        );
        connection.setProperty("oracle.net.ssl_server_dn_match", "false");
        dataSource.setDataSourceProperties(connection);
        dataSource.setMaximumPoolSize(8);
        return dataSource;
    }
}
