package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.hibernate.community.dialect.SQLiteDialect;
import org.hibernate.engine.config.spi.ConfigurationService;
import org.hibernate.engine.jdbc.env.spi.JdbcEnvironment;
import org.hibernate.service.ServiceRegistry;
import org.hibernate.tool.schema.extract.spi.ExtractionContext;
import org.hibernate.tool.schema.extract.spi.InformationExtractor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("NullAway.Init")
class DesktopSqliteSchemaManagementToolTest {

  @Mock private DatabaseMetaData databaseMetaData;
  @Mock private ResultSet resultSet;
  @Mock private ServiceRegistry serviceRegistry;
  @Mock private JdbcEnvironment jdbcEnvironment;

  @BeforeEach
  void setUp() {
    when(serviceRegistry.requireService(ConfigurationService.class))
        .thenReturn(new StubConfigurationService());
    when(jdbcEnvironment.getDialect()).thenReturn(new SQLiteDialect());
  }

  @Test
  void extractionToolCreatesFilteringInformationExtractor() {
    DesktopSqliteSchemaManagementTool tool = new DesktopSqliteSchemaManagementTool();
    InformationExtractor extractor =
        tool.getExtractionTool()
            .createInformationExtractor(
                new MetadataOnlyExtractionContext(
                    serviceRegistry, jdbcEnvironment, databaseMetaData));

    assertThat(extractor)
        .isInstanceOf(DesktopSqliteSchemaManagementTool.FilteringInformationExtractor.class);
  }

  @Test
  void filteringExtractor_excludesFtsVirtualAndShadowTables() throws Exception {
    List<String> tableNames =
        List.of("projects", "translation_units_fts", "translation_units_fts_data", "documents");
    AtomicInteger index = new AtomicInteger(-1);

    when(databaseMetaData.getTables("", "", "%", new String[] {"TABLE"})).thenReturn(resultSet);
    when(resultSet.next()).thenAnswer(invocation -> index.incrementAndGet() < tableNames.size());
    when(resultSet.getString("TABLE_NAME")).thenAnswer(invocation -> tableNames.get(index.get()));

    TestableFilteringInformationExtractor extractor =
        new TestableFilteringInformationExtractor(
            new MetadataOnlyExtractionContext(serviceRegistry, jdbcEnvironment, databaseMetaData));

    assertThat(extractor.readTableNames()).containsExactly("projects", "documents");
  }

  private static final class TestableFilteringInformationExtractor
      extends DesktopSqliteSchemaManagementTool.FilteringInformationExtractor {

    private TestableFilteringInformationExtractor(ExtractionContext extractionContext) {
      super(extractionContext);
    }

    private List<String> readTableNames() throws SQLException {
      return processTableResultSet(
          "",
          "",
          "%",
          new String[] {"TABLE"},
          rs -> {
            List<String> names = new ArrayList<>();
            while (rs.next()) {
              names.add(rs.getString("TABLE_NAME"));
            }
            return names;
          });
    }
  }

  private static final class MetadataOnlyExtractionContext
      extends ExtractionContext.EmptyExtractionContext {

    private final ServiceRegistry serviceRegistry;
    private final JdbcEnvironment jdbcEnvironment;
    private final DatabaseMetaData databaseMetaData;

    private MetadataOnlyExtractionContext(
        ServiceRegistry serviceRegistry,
        JdbcEnvironment jdbcEnvironment,
        DatabaseMetaData databaseMetaData) {
      this.serviceRegistry = serviceRegistry;
      this.jdbcEnvironment = jdbcEnvironment;
      this.databaseMetaData = databaseMetaData;
    }

    @Override
    public ServiceRegistry getServiceRegistry() {
      return serviceRegistry;
    }

    @Override
    public JdbcEnvironment getJdbcEnvironment() {
      return jdbcEnvironment;
    }

    @Override
    public DatabaseMetaData getJdbcDatabaseMetaData() {
      return databaseMetaData;
    }
  }

  private static final class StubConfigurationService implements ConfigurationService {

    @Override
    public Map<String, Object> getSettings() {
      return Map.of();
    }

    @Override
    public <T> T getSetting(String name, Converter<T> converter) {
      throw new UnsupportedOperationException("Not used in this test");
    }

    @Override
    public <T> T getSetting(String name, Converter<T> converter, T defaultValue) {
      return defaultValue;
    }

    @Override
    public <T> T getSetting(String name, Class<T> expected, T defaultValue) {
      return defaultValue;
    }
  }
}
