package com.catnib.poc.common.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "catnib.flyway")
public class FlywayContextsProperties {

    private List<Context> contexts = new ArrayList<>();

    public List<Context> getContexts() {
        return contexts;
    }

    public void setContexts(List<Context> contexts) {
        this.contexts = contexts;
    }

    public static class Context {
        private String name;
        private Datasource datasource = new Datasource();
        private FlywaySettings flyway = new FlywaySettings();

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public Datasource getDatasource() {
            return datasource;
        }

        public void setDatasource(Datasource datasource) {
            this.datasource = datasource;
        }

        public FlywaySettings getFlyway() {
            return flyway;
        }

        public void setFlyway(FlywaySettings flyway) {
            this.flyway = flyway;
        }
    }

    public static class Datasource {
        private String url;
        private String driverClassName;
        private String username;
        private String password;

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getDriverClassName() {
            return driverClassName;
        }

        public void setDriverClassName(String driverClassName) {
            this.driverClassName = driverClassName;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }
    }

    public static class FlywaySettings {
        private List<String> locations = new ArrayList<>();
        private List<String> schemas = new ArrayList<>();
        private String table;
        private boolean baselineOnMigrate;
        private List<String> ignoreMigrationPatterns = new ArrayList<>();

        public List<String> getLocations() {
            return locations;
        }

        public void setLocations(List<String> locations) {
            this.locations = locations;
        }

        public List<String> getSchemas() {
            return schemas;
        }

        public void setSchemas(List<String> schemas) {
            this.schemas = schemas;
        }

        public String getTable() {
            return table;
        }

        public void setTable(String table) {
            this.table = table;
        }

        public boolean isBaselineOnMigrate() {
            return baselineOnMigrate;
        }

        public void setBaselineOnMigrate(boolean baselineOnMigrate) {
            this.baselineOnMigrate = baselineOnMigrate;
        }

        public List<String> getIgnoreMigrationPatterns() {
            return ignoreMigrationPatterns;
        }

        public void setIgnoreMigrationPatterns(List<String> ignoreMigrationPatterns) {
            this.ignoreMigrationPatterns = ignoreMigrationPatterns;
        }
    }
}
