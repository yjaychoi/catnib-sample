package com.catnib.poc.desktop.config;

import com.catnib.poc.common.config.FlywayContextsProperties;
import com.catnib.poc.common.config.FlywayContextsProperties.Context;
import com.catnib.poc.common.config.FlywayContextsProperties.Datasource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.core.env.Environment;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.util.StringUtils;

@Configuration
@EnableConfigurationProperties(FlywayContextsProperties.class)
class DesktopPersistenceConfig {

    @Bean
    @Primary
    DataSource editorDataSource(FlywayContextsProperties properties) {
        return createDataSource(resolveContext(properties, "editor-service").getDatasource());
    }

    @Bean
    DataSource tmDataSource(FlywayContextsProperties properties) {
        return createDataSource(resolveContext(properties, "tm-service").getDatasource());
    }

    private DataSource createDataSource(Datasource datasource) {
        return DataSourceBuilder.create()
                .driverClassName(datasource.getDriverClassName())
                .url(datasource.getUrl())
                .username(StringUtils.hasText(datasource.getUsername()) ? datasource.getUsername() : "")
                .password(StringUtils.hasText(datasource.getPassword()) ? datasource.getPassword() : "")
                .build();
    }

    private Context resolveContext(FlywayContextsProperties properties, String name) {
        return properties.getContexts().stream()
                .filter(ctx -> name.equals(ctx.getName()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing flyway context named '" + name + "'"));
    }

    @Configuration
    @EnableJpaRepositories(basePackages = "com.catnib.poc.editor", entityManagerFactoryRef = "editorEntityManagerFactory", transactionManagerRef = "editorTransactionManager")
    static class EditorJpaConfig {

        @Bean
        @Primary
        LocalContainerEntityManagerFactoryBean editorEntityManagerFactory(
                @Qualifier("editorDataSource") DataSource dataSource,
                Environment environment) {
            return buildEmf("editor", dataSource, environment, List.of("com.catnib.poc.editor"));
        }

        @Bean
        @Primary
        JpaTransactionManager editorTransactionManager(
                @Qualifier("editorEntityManagerFactory") LocalContainerEntityManagerFactoryBean emf) {
            return new JpaTransactionManager(emf.getObject());
        }
    }

    @Configuration
    @EnableJpaRepositories(basePackages = "com.catnib.poc.tm", entityManagerFactoryRef = "tmEntityManagerFactory", transactionManagerRef = "tmTransactionManager")
    static class TmJpaConfig {

        @Bean
        LocalContainerEntityManagerFactoryBean tmEntityManagerFactory(
                @Qualifier("tmDataSource") DataSource dataSource,
                Environment environment) {
            return buildEmf("tm", dataSource, environment, List.of("com.catnib.poc.tm"));
        }

        @Bean
        JpaTransactionManager tmTransactionManager(
                @Qualifier("tmEntityManagerFactory") LocalContainerEntityManagerFactoryBean emf) {
            return new JpaTransactionManager(emf.getObject());
        }
    }

    private static LocalContainerEntityManagerFactoryBean buildEmf(
            String unitName,
            DataSource dataSource,
            Environment environment,
            List<String> packages) {
        HibernateJpaVendorAdapter vendorAdapter = new HibernateJpaVendorAdapter();
        LocalContainerEntityManagerFactoryBean factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setJpaVendorAdapter(vendorAdapter);
        factoryBean.setPackagesToScan(packages.toArray(new String[0]));
        factoryBean.setPersistenceUnitName(unitName);
        factoryBean.setJpaPropertyMap(determineJpaProperties(environment));
        return factoryBean;
    }

    private static Map<String, Object> determineJpaProperties(Environment environment) {
        Map<String, Object> props = new HashMap<>();
        String dialect = environment.getProperty("spring.jpa.database-platform");
        if (StringUtils.hasText(dialect)) {
            props.put("hibernate.dialect", dialect);
        }
        String ddlAuto = environment.getProperty("spring.jpa.hibernate.ddl-auto");
        if (StringUtils.hasText(ddlAuto)) {
            props.put("hibernate.hbm2ddl.auto", ddlAuto);
        }
        return props;
    }
}
