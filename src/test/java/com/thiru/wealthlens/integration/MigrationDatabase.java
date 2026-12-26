package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.integration.AbstractIntegrationTest.POSTGRES_CONTAINER;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** A separate Testcontainers database for fixtures that need a schema older than the running app's. */
public record MigrationDatabase(DriverManagerDataSource dataSource, JdbcTemplate jdbc) {

    public static MigrationDatabase atVersion(String name, String target) throws SQLException {
        try (Connection admin = DriverManager.getConnection(POSTGRES_CONTAINER.getJdbcUrl(), POSTGRES_CONTAINER.getUsername(),
                POSTGRES_CONTAINER.getPassword()); Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + name);
            statement.execute("CREATE DATABASE " + name);
        }
        String url = POSTGRES_CONTAINER.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + name + "$1");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, POSTGRES_CONTAINER.getUsername(),
                POSTGRES_CONTAINER.getPassword());
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE SCHEMA wealthlens");
        MigrationDatabase database = new MigrationDatabase(dataSource, jdbc);
        database.migrateTo(target);
        return database;
    }

    public void migrateTo(String target) {
        Flyway.configure().dataSource(dataSource).defaultSchema("wealthlens").createSchemas(false)
                .locations("classpath:db/migration").target(target).load().migrate();
    }
}
