package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Every SQL statement the deploy runbook gives the owner runs on the schema Flyway builds (W-495, D-1292). The runbook's
 * statements are text no compiler reads: §1.5's precheck kept reading a column V18 dropped, and §3's backup wrote a file
 * where {@code docker run --rm} lost it (W-494). Each {@code PSQL} block in §0.2 – §3 runs here, on one connection with
 * {@code PSQL}'s own search path, inside a transaction that is rolled back, so a migration that breaks a step fails the build
 * that carries it. A psql command the test does not know fails it too: a new form is taught here, never skipped.
 */
class RunbookStatementsIntegrationTest extends AbstractIntegrationTest {

    private static final Path RUNBOOK = Path.of("..", "docs", "taxplanning-build", "post-deployment-runbook.md");

    private static final Pattern HEREDOC = Pattern.compile("PSQL[^\\n]*<<'(\\w+)'\\n(.*?)\\n\\1\\n", Pattern.DOTALL);
    private static final Pattern HERE_STRING = Pattern.compile("PSQL[^\\n]*?<<< \"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern PROSE_QUERY = Pattern.compile("`((?:SELECT|SHOW) [^`]*)`");
    private static final Pattern SEARCH_PATH = Pattern.compile("PGOPTIONS='-c search_path=([a-z_,]+)'");
    private static final Pattern PSQL_VARIABLE = Pattern.compile(":'\\w+'");
    private static final Pattern COPY = Pattern.compile("\\\\copy (\\(.*\\)|\\w+) (TO|FROM) '([^']*)' CSV HEADER");
    private static final Pattern STATEMENT_END = Pattern.compile(";\\s*(?:\\n|$)");

    /** The ways the runbook writes a {@code PSQL} call; the group holding the text psql reads is 2 for a here-document, else 1. */
    private static final List<Pattern> FORMS = List.of(HEREDOC, HERE_STRING, PROSE_QUERY);

    /** One {@code PSQL} call: the runbook line it starts on, and the text psql would read. */
    private record Block(int line, String text) {}

    @Test
    void runbook_whenEveryStatementRunsOnTheFlywaySchema_noneFails() throws IOException, SQLException {
        // Given
        String runbook = Files.readString(RUNBOOK);
        String searchPath = searchPath(runbook);
        List<Block> blocks = blocks(runbook);

        // When
        List<String> failures = new ArrayList<>();
        for (Block block : blocks) {
            run(block, searchPath).ifPresent(failures::add);
        }

        // Then
        assertThat(failures).as("runbook statements that fail on the Flyway-built schema").isEmpty();
    }

    /**
     * An extraction that stops reading a form passes the test above with nothing run. A count of blocks fell with every entry
     * removed after use (W-512), so each form the runbook uses is asked for instead.
     */
    @Test
    void runbook_whenItsStepsAreRead_eachFormOfPsqlCallIsFound() throws IOException {
        // Given
        String steps = steps(Files.readString(RUNBOOK));

        // When
        List<String> missing = new ArrayList<>();
        for (Pattern form : FORMS) {
            if (!form.matcher(steps).find()) {
                missing.add(form.pattern());
            }
        }

        // Then
        assertThat(missing).as("forms of PSQL call in §0.2 – §3 the extraction no longer finds").isEmpty();
    }

    @Test
    void runbook_whenACopyNamesAFile_theFileIsInTheOwnersFolder() throws IOException {
        // Given
        List<Block> blocks = blocks(Files.readString(RUNBOOK));

        // When
        List<String> outside = new ArrayList<>();
        for (Block block : blocks) {
            Matcher copy = COPY.matcher(block.text());
            while (copy.find()) {
                if (!copy.group(3).startsWith("/w/")) {
                    outside.add("line " + block.line() + ": " + copy.group(3));
                }
            }
        }

        // Then
        assertThat(outside).as("\\copy files outside /w, the only folder PSQL's --rm container keeps (§0.2)").isEmpty();
    }

    private static String searchPath(String runbook) {
        Matcher matcher = SEARCH_PATH.matcher(runbook);
        assertThat(matcher.find()).as("§0.2's PSQL sets PGOPTIONS' search_path").isTrue();
        return matcher.group(1);
    }

    /** The {@code PSQL} blocks between §0.2 and the run log: here-documents, here-strings, and queries quoted in the prose. */
    private static List<Block> blocks(String runbook) {
        String steps = steps(runbook);
        int firstLine = lineOf(runbook, runbook.indexOf(steps));
        List<Block> blocks = new ArrayList<>();
        for (Pattern form : FORMS) {
            int group = form == HEREDOC ? 2 : 1;
            Matcher matcher = form.matcher(steps);
            while (matcher.find()) {
                blocks.add(new Block(firstLine + lineOf(steps, matcher.start()) - 1, matcher.group(group)));
            }
        }
        return blocks;
    }

    /** The runbook from §0.2 to the run log, where every step the owner runs is written. */
    private static String steps(String runbook) {
        int from = runbook.indexOf("### 0.2 ");
        int to = runbook.indexOf("## Run log");
        assertThat(from).as("§0.2 heading").isNotNegative();
        assertThat(to).as("run log heading").isGreaterThan(from);
        return runbook.substring(from, to);
    }

    private static int lineOf(String text, int index) {
        return (int) text.substring(0, index).chars().filter(character -> character == '\n').count() + 1;
    }

    /** Runs one block as psql would, then rolls it back; the first failure, naming the runbook line, or empty. */
    private Optional<String> run(Block block, String searchPath) throws SQLException {
        try (Connection connection = postgresDataSource.getConnection(); Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            try {
                statement.execute("SET LOCAL search_path TO " + searchPath);
                for (String sql : statements(block.text())) {
                    statement.execute(sql);
                }
                return Optional.empty();
            } catch (SQLException | IllegalArgumentException failure) {
                return Optional.of("line " + block.line() + ": " + failure.getMessage());
            } finally {
                connection.rollback();
            }
        }
    }

    /**
     * A block as SQL statements: a psql variable ({@code :'since'}) becomes {@code NULL}, since its value is the owner's; a
     * {@code \copy (query) TO} runs its query; a {@code \copy table FROM} reads the table. Any other psql command is refused.
     */
    private static List<String> statements(String text) {
        List<String> statements = new ArrayList<>();
        StringBuilder sql = new StringBuilder();
        String withInputs = PSQL_VARIABLE.matcher(text).replaceAll("NULL").replace("'YYYY-MM-DD'", "NULL");
        for (String line : withInputs.split("\n")) {
            if (line.startsWith("\\")) {
                addSql(statements, sql);
                statements.add(copyAsQuery(line));
            } else {
                sql.append(line).append('\n');
            }
        }
        addSql(statements, sql);
        return statements;
    }

    /** Psql runs each statement where it stands among the commands, so the text read so far is split off first. */
    private static void addSql(List<String> statements, StringBuilder sql) {
        for (String statement : STATEMENT_END.split(sql)) {
            if (!statement.isBlank()) {
                statements.add(statement);
            }
        }
        sql.setLength(0);
    }

    private static String copyAsQuery(String line) {
        Matcher copy = COPY.matcher(line);
        if (!copy.matches()) {
            throw new IllegalArgumentException("a psql command this test does not run: " + line);
        }
        String source = copy.group(1);
        if (copy.group(2).equals("TO")) {
            return source.startsWith("(") ? source.substring(1, source.length() - 1) : "SELECT * FROM " + source;
        }
        return "SELECT * FROM " + source + " LIMIT 0";
    }
}
