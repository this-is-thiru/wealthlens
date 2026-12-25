package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.net.SocketTimeoutException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import lombok.extern.log4j.Log4j2;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

@Log4j2
class PooledConnectionRecoveryIntegrationTest extends AbstractIntegrationTest {

    private static final String WAITING_QUERY = "SELECT pg_advisory_xact_lock(595)";

    @Test
    void borrow_whenTheIdleBackendWasTerminated_replacesItPromptly() throws SQLException, InterruptedException {
        // Given — leave just the terminated connection available in the shipped three-slot pool.
        try (Connection first = postgresDataSource.getConnection();
             Connection second = postgresDataSource.getConnection();
             Connection control = openControlConnection();
             Statement observer = control.createStatement()) {
            int terminatedPid;
            try (Connection idle = postgresDataSource.getConnection()) {
                terminatedPid = backendPid(idle);
            }
            try (var result = observer.executeQuery("SELECT pg_terminate_backend(" + terminatedPid + ", 5000)")) {
                assertThat(result.next() && result.getBoolean(1)).isTrue();
            }
            // Exercise Hikari's validation path once its 500 ms bypass window has elapsed.
            Thread.sleep(Duration.ofMillis(550));

            // When
            long start = System.nanoTime();
            int replacementPid;
            try (Connection replacement = postgresDataSource.getConnection()) {
                replacementPid = backendPid(replacement);
            }
            long elapsedMillis = elapsedMillis(start);

            // Then
            log.info("Terminated idle PostgreSQL backend: replacement query completed in {} ms", elapsedMillis);
            assertThat(replacementPid).isNotEqualTo(terminatedPid);
            assertThat(elapsedMillis).as("replacing a backend that sent a disconnect").isLessThan(2_000);
        }
    }

    @Test
    void query_whenTheDatabaseGoesSilentMidRequest_failsWithASocketTimeout() throws SQLException {
        long silenceWindowSeconds = shippedSocketTimeoutSeconds() + 3;
        Throwable outcome;
        // Given — the advisory lock lets PostgreSQL confirm the query is in flight before the pause.
        try (var executor = Executors.newSingleThreadExecutor();
             Connection control = openControlConnection();
             Statement observer = control.createStatement()) {
            observer.execute("SELECT pg_advisory_lock(595)");
            long start = System.nanoTime();
            var request = executor.submit(() -> {
                try (Connection connection = postgresDataSource.getConnection(); Statement statement = connection.createStatement()) {
                    return statement.execute(WAITING_QUERY);
                }
            });
            await().atMost(Duration.ofSeconds(3)).until(() -> isWaitingForLock(observer));

            // When — AbstractIntegrationTest is isolated, and the shared container is always resumed.
            var docker = POSTGRES_CONTAINER.getDockerClient();
            String containerId = POSTGRES_CONTAINER.getContainerId();
            docker.pauseContainerCmd(containerId).exec();
            try {
                outcome = catchThrowable(() -> request.get(silenceWindowSeconds, TimeUnit.SECONDS));
                log.info("Silent PostgreSQL query: {} after {} ms",
                        outcome == null ? "completed" : outcome.getClass().getSimpleName(), elapsedMillis(start));
            } finally {
                docker.unpauseContainerCmd(containerId).exec();
            }
        }

        // Then
        assertThat(outcome).isInstanceOf(ExecutionException.class).hasRootCauseInstanceOf(SocketTimeoutException.class);
        try (Connection recovered = postgresDataSource.getConnection()) {
            assertThat(backendPid(recovered)).isPositive();
        }
    }

    private static long shippedSocketTimeoutSeconds() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yaml"));
        return Long.parseLong(Objects.requireNonNull(yaml.getObject())
                .getProperty("spring.datasource.hikari.data-source-properties.socketTimeout"));
    }

    private static boolean isWaitingForLock(Statement observer) throws SQLException {
        try (var result = observer.executeQuery("SELECT EXISTS (SELECT 1 FROM pg_stat_activity"
                + " WHERE wait_event_type = 'Lock' AND wait_event = 'advisory' AND query = '" + WAITING_QUERY + "')")) {
            return result.next() && result.getBoolean(1);
        }
    }

    private static Connection openControlConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES_CONTAINER.getJdbcUrl(), POSTGRES_CONTAINER.getUsername(), POSTGRES_CONTAINER.getPassword());
    }

    private static int backendPid(Connection connection) throws SQLException {
        try (var statement = connection.createStatement(); var result = statement.executeQuery("SELECT pg_backend_pid()")) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private static long elapsedMillis(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }
}
