package com.catnib.poc.documentio.config;

import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.SaasCondition;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
class DocumentIoJdbcConfig {

  @Bean("documentIoJdbcTemplate")
  @Conditional(SaasCondition.class)
  JdbcTemplate saasDocumentIoJdbcTemplate(DataSource dataSource) {
    return new JdbcTemplate(dataSource);
  }

  @Bean("documentIoJdbcTemplate")
  @Conditional(DesktopCondition.class)
  JdbcTemplate desktopDocumentIoJdbcTemplate(
      @Qualifier("documentioDataSource") DataSource dataSource) {
    return new JdbcTemplate(dataSource);
  }
}
