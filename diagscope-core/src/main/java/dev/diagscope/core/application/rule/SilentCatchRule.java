package dev.diagscope.core.application.rule;

import dev.diagscope.core.domain.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reports an empty handler. A comment in it is not a reason to stay silent: {@code // ignore} is exactly what gets
 * written when nobody decided. Two shapes are often right as they are, and are reported with MEDIUM confidence: an
 * exception whose name states an expected condition (a {@code FileAlreadyExistsException}, a failed parse), and a
 * failure to close a resource during cleanup.
 */
public final class SilentCatchRule implements DiagnosticRule {
    public static final String ID = "SILENT_CATCH";

    @Override public String id() { return ID; }

    @Override
    public List<Finding> evaluate(Flow flow) {
        var findings = new ArrayList<Finding>();
        for (var flowMethod : flow.methods()) {
            var method = flowMethod.method();
            for (var evidence : method.catches()) {
                if (!evidence.empty() || evidence.explicitlySuppressesSilentCatch()) continue;
                boolean oftenIntended = evidence.guardsOnlyRelease()
                        || DiagnosticSignals.catchesAnExpectedCondition(evidence);
                var confidence = Confidence.min(oftenIntended ? Confidence.MEDIUM : Confidence.HIGH,
                        flowMethod.confidence());
                findings.add(new Finding(
                        ID, Severity.ERROR, confidence, evidence.location(),
                        "Exception is caught and ignored.",
                        "Log, propagate, preserve the cause, or use an explicit DiagScope suppression with a reason.",
                        List.of(RelatedFlow.from(flow.entrypoint(), flowMethod, confidence)),
                        Map.of("exceptionType", evidence.exceptionType(), "method", method.id().displayName())
                ));
            }
        }
        return List.copyOf(findings);
    }
}
