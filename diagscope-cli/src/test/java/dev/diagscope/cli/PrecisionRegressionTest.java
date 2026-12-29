package dev.diagscope.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.diagscope.testfixtures.FixtureCatalog;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * False positives found on open-source projects, kept as source in the {@code precision-regressions} fixture. Every
 * shape that must stay silent has a neighbour that must still be reported, so a rule cannot pass by going quiet.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PrecisionRegressionTest {
    private JsonNode findings;

    @BeforeAll
    void scan(@TempDir Path temp) throws IOException {
        Path project = FixtureCatalog.copyTo(temp, "precision-regressions");
        Path output = temp.resolve("out");
        int exit = DiagScopeMain.createCommandLine().execute("scan", "--project", project.toString(),
                "--output", output.toString(), "--format", "JSON", "--entrypoint", "PUBLIC_METHOD");
        assertThat(exit).isZero();
        findings = new ObjectMapper().readTree(output.resolve("result.json").toFile()).get("findings");
    }

    @Test
    void a_value_returned_by_a_lambda_or_a_branch_is_not_discarded() {
        assertThat(methodsFor("REACTIVE_RESULT_DISCARDED")).containsExactly(
                "KotlinLedgerService.reportsDiscardedPipeline", "LedgerService.reportsDiscardedPipeline");
    }

    @Test
    void a_failure_that_still_leaves_the_method_rolls_the_transaction_back() {
        assertThat(methodsFor("TX_ROLLBACK_SUPPRESSED")).containsExactly(
                "KotlinLedgerService.reportsCollectedAndForgotten", "LedgerService.reportsCollectedAndForgotten",
                "LedgerService.reportsHelperThatMayReturn");
    }

    @Test
    void a_self_invocation_that_joins_the_callers_transaction_loses_nothing() {
        assertThat(methodsFor("AOP_SELF_INVOCATION")).containsExactly(
                "LedgerService.reportsNoTransactionToJoin", "LedgerService.reportsOwnRollbackRules");
    }

    @Test
    void only_a_jdbc_resource_that_stays_in_the_method_can_leak_there() {
        assertThat(methodsFor("JDBC_RESOURCE_NOT_CLOSED")).containsExactly("LedgerService.reportsLeakedConnection");
    }

    @Test
    void only_a_handler_that_hides_an_unforeseen_failure_is_certain() {
        assertThat(certainMethodsFor("SILENT_CATCH")).containsExactly(
                "KotlinLedgerService.reportsDomainFailureIgnored", "LedgerService.reportsDomainFailureIgnored");
        assertThat(methodsFor("SILENT_CATCH")).contains("LedgerService.silentExpectedCondition",
                "LedgerService.silentCloseDuringCleanup", "KotlinLedgerService.silentCloseDuringCleanup");
        assertThat(methodsFor("SILENT_FAILURE_CONVERSION"))
                .containsExactly("LedgerService.reportsAnyFailureBecomesNull");
    }

    @Test
    void a_log_line_outside_the_handler_has_no_throwable_to_pass() {
        assertThat(methodsFor("LOG_WITHOUT_THROWABLE")).containsExactly("LedgerService.reportsWarningInsideTheHandler");
    }

    @Test
    void a_query_that_runs_once_is_not_n_plus_one() {
        assertThat(methodsFor("N_PLUS_ONE_QUERY_RISK"))
                .contains("KotlinLedgerService.reportsQueryPerIteration", "LedgerService.reportsQueryInARetryLoop",
                        "LedgerService.reportsQueryPerIteration")
                .noneMatch(method -> method.contains("silentQuery"));
    }

    @Test
    void only_the_interrupted_exception_carries_the_threads_flag() {
        assertThat(methodsFor("INTERRUPTED_EXCEPTION_SWALLOWED")).containsExactly("LedgerService.reportsInterruptLost");
    }

    @Test
    void bytes_written_by_the_same_method_are_not_foreign() {
        assertThat(methodsFor("OBJECT_INPUT_STREAM_RISK")).containsExactly("LedgerService.reportsForeignBytes");
    }

    @Test
    void a_marker_or_the_name_of_a_credential_is_not_a_secret() {
        assertThat(methodsFor("SECRET_IN_STRING_LITERAL")).containsExactly("LedgerService.reportsHardcodedPassword");
    }

    private Set<String> methodsFor(String ruleId) {
        return methods(ruleId, false);
    }

    /** Findings of HIGH confidence, the ones the coding-assistant hook blocks on. */
    private Set<String> certainMethodsFor(String ruleId) {
        return methods(ruleId, true);
    }

    private Set<String> methods(String ruleId, boolean onlyCertain) {
        var methods = new TreeSet<String>();
        for (JsonNode finding : findings) {
            if (!ruleId.equals(finding.get("ruleId").asText())) continue;
            if (onlyCertain && !"HIGH".equals(finding.get("confidence").asText())) continue;
            String method = finding.get("evidence").get("method").asText();
            methods.add(method.replaceFirst("\\(.*", "").replace("example.precision.", ""));
        }
        return methods;
    }
}
