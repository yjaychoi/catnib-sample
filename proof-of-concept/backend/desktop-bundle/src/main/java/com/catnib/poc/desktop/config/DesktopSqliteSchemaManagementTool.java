package com.catnib.poc.desktop.config;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import org.hibernate.tool.schema.extract.internal.InformationExtractorJdbcDatabaseMetaDataImpl;
import org.hibernate.tool.schema.extract.spi.ExtractionContext;
import org.hibernate.tool.schema.extract.spi.InformationExtractor;
import org.hibernate.tool.schema.internal.HibernateSchemaManagementTool;
import org.hibernate.tool.schema.spi.ExtractionTool;

/**
 * Hibernate schema-management customization that hides SQLite FTS virtual/shadow tables from schema
 * validation metadata extraction.
 */
public class DesktopSqliteSchemaManagementTool extends HibernateSchemaManagementTool {

  private final ExtractionTool extractionTool =
      new DesktopSqliteExtractionTool(super.getExtractionTool());

  @Override
  public ExtractionTool getExtractionTool() {
    return extractionTool;
  }

  static final class DesktopSqliteExtractionTool implements ExtractionTool {

    private final ExtractionTool delegate;

    DesktopSqliteExtractionTool(ExtractionTool delegate) {
      this.delegate = delegate;
    }

    @Override
    public ExtractionContext createExtractionContext(
        org.hibernate.service.ServiceRegistry serviceRegistry,
        org.hibernate.engine.jdbc.env.spi.JdbcEnvironment jdbcEnvironment,
        org.hibernate.boot.model.relational.SqlStringGenerationContext context,
        org.hibernate.resource.transaction.spi.DdlTransactionIsolator ddlTransactionIsolator,
        ExtractionContext.DatabaseObjectAccess databaseObjectAccess) {
      return delegate.createExtractionContext(
          serviceRegistry, jdbcEnvironment, context, ddlTransactionIsolator, databaseObjectAccess);
    }

    @Override
    public InformationExtractor createInformationExtractor(ExtractionContext extractionContext) {
      return new FilteringInformationExtractor(extractionContext);
    }
  }

  static class FilteringInformationExtractor extends InformationExtractorJdbcDatabaseMetaDataImpl {

    FilteringInformationExtractor(ExtractionContext extractionContext) {
      super(extractionContext);
    }

    @Override
    protected <T> T processTableResultSet(
        String catalog,
        String schemaPattern,
        String tableNamePattern,
        String[] types,
        ExtractionContext.ResultSetProcessor<T> processor)
        throws SQLException {
      try (ResultSet resultSet =
          getJdbcDatabaseMetaData().getTables(catalog, schemaPattern, tableNamePattern, types)) {
        return processor.process(filterFtsTables(resultSet));
      }
    }

    ResultSet filterFtsTables(ResultSet resultSet) {
      return (ResultSet)
          Proxy.newProxyInstance(
              ResultSet.class.getClassLoader(),
              new Class<?>[] {ResultSet.class},
              (proxy, method, args) -> {
                if ("next".equals(method.getName())) {
                  while (resultSet.next()) {
                    String tableName = resultSet.getString("TABLE_NAME");
                    if (!isFtsVirtualOrShadowTable(tableName)) {
                      return true;
                    }
                  }
                  return false;
                }
                return method.invoke(resultSet, args);
              });
    }

    static boolean isFtsVirtualOrShadowTable(String tableName) {
      return tableName != null && tableName.toLowerCase(Locale.ROOT).contains("_fts");
    }
  }
}
