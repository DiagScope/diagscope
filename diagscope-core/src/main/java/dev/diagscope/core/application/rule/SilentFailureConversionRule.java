package dev.diagscope.core.application.rule;

import dev.diagscope.core.domain.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reports a catch block that turns an exception into a normal return value and leaves no trace of it. A handler that
 * uses the exception (prints it, wraps it, passes it on), logs, rethrows or returns a stable failure code is not
 * reported, and neither is a failed parse of a number or a date: the input is invalid, nothing is being hidden. The
 * same goes for "not found" exceptions, for a handler that restores the interrupt flag, and for one that returns the
 * failure as a value ({@code Mono.error(...)}). Two shapes may be deliberate and are reported with MEDIUM confidence:
 * a handler for an exception that names an expected condition, and one that computes its answer another way instead of returning a constant.
 * So is a handler whose variable is called {@code ignored}.
 */
public final class SilentFailureConversionRule implements DiagnosticRule {
    public static final String ID = "SILENT_FAILURE_CONVERSION";

    private static final Set<String> PARSE_FAILURES = Set.of(
            "NumberFormatException", "DateTimeParseException", "IllegalArgumentException");

    /** Exceptions that answer "there is none", so an empty result says the same thing. */
    private static final Pattern ABSENCE = Pattern.compile(
            "NoSuch\\w+Exception|NoResultException|EmptyResultDataAccessException|NoTransactionException"
                    // FileNotFoundException is also thrown for a file that exists but cannot be opened (its Javadoc)
                    + "|(?!FileNotFound|ClassNotFound)\\w*NotFoundException");

    /** The failure is the returned value: {@code Mono.error(...)}, {@code CompletableFuture.failedFuture(...)}. */
    private static final Pattern FAILURE_AS_VALUE = Pattern.compile(
            "(?s)^(\\w+\\.)*(<.*?>)?(error|failedFuture|failedStage|failure|failed)\\s*(<.*?>)?\\(.*");

    /** Constants and empty containers: nothing was done about the failure. */
    private static final Pattern CONSTANT_ANSWER = Pattern.compile(
            "(?s)[^(]*|(\\w+\\.)*(empty\\w*|of|ofNullable|just|completedFuture)\\([^()]*\\)|new\\s+[\\w.<>, ]+\\(\\)");

    /** A yes/no question: failing to answer it is a "no" by the method's own contract ({@code canConnect}, {@code isLocked}). */
    private static final Pattern PREDICATE_NAME = Pattern.compile(
            "(is|has|can|should|supports?|exists?|matches|contains|allows?|accepts?|valid(ate)?|check)([A-Z_]\\w*)?");

    @Override public String id() { return ID; }

    @Override
    public List<Finding> evaluate(Flow flow) {
        var findings = new ArrayList<Finding>();
        for (var flowMethod : flow.methods()) {
            var method = flowMethod.method();
            for (var evidence : method.catches()) {
                if (!evidence.hasReturn() || evidence.hasLog() || evidence.failureLeavesMethod()
                        || evidence.preservesCause() || evidence.hasStableFailureCode()
                        || PARSE_FAILURES.containsAll(evidence.caughtTypes())
                        || evidence.caughtTypes().stream().allMatch(type -> ABSENCE.matcher(type).matches())
                        || FAILURE_AS_VALUE.matcher(evidence.returnedExpression().strip()).matches()
                        || restoresInterruptFlag(method, evidence)
                        || leavesASignal(method, evidence)
                        || answersAYesNoQuestion(method, evidence.returnedExpression())) continue;
                boolean constant = CONSTANT_ANSWER.matcher(evidence.returnedExpression().strip()).matches();
                boolean certain = constant && !DiagnosticSignals.catchesAnExpectedCondition(evidence)
                        && !evidence.explicitlySuppressesSilentCatch();
                var confidence = Confidence.min(certain ? Confidence.HIGH : Confidence.MEDIUM, flowMethod.confidence());
                findings.add(new Finding(
                        ID, Severity.ERROR, confidence, evidence.location(),
                        "Exception is converted to a normal return value without preserving diagnostic evidence.",
                        "Preserve the cause, emit a diagnostic signal, or return a result containing a stable failure code.",
                        List.of(RelatedFlow.from(flow.entrypoint(), flowMethod, confidence)),
                        Map.of("returnedExpression", evidence.returnedExpression(), "method", method.id().displayName())
                ));
            }
        }
        return List.copyOf(findings);
    }

    private static boolean answersAYesNoQuestion(MethodModel method, String returned) {
        String type = method.returnType();
        boolean booleanResult = "boolean".equals(type) || "Boolean".equals(type);
        String literal = returned == null ? "" : returned.strip();
        return booleanResult && (literal.equals("false") || literal.equals("true"))
                && PREDICATE_NAME.matcher(method.id().name()).matches();
    }

    private static final Pattern REPORTING_NAME = Pattern.compile("(log|report|record|audit)([A-Z]\\w*)?");

    /**
     * True when the handler tells somebody: it counts a metric, calls a reporting helper, or writes the failure into
     * the object it returns ({@code response.setSuccess(false); return response;}).
     */
    private static boolean leavesASignal(MethodModel method, CatchEvidence evidence) {
        String returned = evidence.returnedExpression().strip();
        return method.invocations().stream().filter(call -> within(call, evidence)).anyMatch(call -> {
            String receiver = RuleSupport.hintText(call).toLowerCase(java.util.Locale.ROOT);
            return receiver.contains("metric") || receiver.contains("counter") || receiver.contains("meter")
                    || REPORTING_NAME.matcher(call.methodName()).matches()
                    || !returned.isEmpty() && returned.equals(call.scope());
        });
    }

    private static boolean within(InvocationEvidence call, CatchEvidence evidence) {
        return call.location().startLine() >= evidence.location().startLine()
                && call.location().startLine() <= evidence.location().endLine();
    }

    /** {@code Thread.currentThread().interrupt(); return false;} is the documented way to stop, not a hidden failure. */
    private static boolean restoresInterruptFlag(MethodModel method, CatchEvidence evidence) {
        return List.of("InterruptedException").equals(evidence.caughtTypes()) && method.invocations().stream()
                .anyMatch(call -> "interrupt".equals(call.methodName()) && within(call, evidence));
    }
}
