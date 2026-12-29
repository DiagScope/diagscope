package dev.diagscope.core.application;

import dev.diagscope.core.domain.AnalyzedProject;
import dev.diagscope.core.domain.CatchEvidence;
import dev.diagscope.core.domain.MethodCall;
import dev.diagscope.core.domain.MethodId;
import dev.diagscope.core.domain.MethodModel;
import dev.diagscope.core.domain.SourceLocation;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Recognizes a handler that rethrows through a helper.
 *
 * <p>{@code catch (DataIntegrityViolationException e) { handleDataIntegrityIssues(command, e); return empty(); }} reads
 * like a swallowed failure, but when every path of the helper ends in a {@code throw} the {@code return} is
 * unreachable and only there for the compiler. The parsers mark such helpers
 * ({@link MethodModel#ALWAYS_THROWS_ANNOTATION}); this pass follows the resolved calls, across files and languages,
 * so every rule sees the same handler.</p>
 */
final class ThrowingHelpers {

    private ThrowingHelpers() {
    }

    static AnalyzedProject link(AnalyzedProject project) {
        Map<MethodId, MethodModel> linked = null;
        for (var entry : project.methods().entrySet()) {
            MethodModel method = entry.getValue();
            if (method.catches().stream().allMatch(CatchEvidence::failureLeavesMethod)) continue;
            var catches = method.catches().stream()
                    .map(evidence -> !evidence.failureLeavesMethod() && callsThrowingHelper(project, method, evidence)
                            ? evidence.withPropagatesElsewhere() : evidence)
                    .toList();
            if (catches.equals(method.catches())) continue;
            if (linked == null) linked = new LinkedHashMap<>(project.methods());
            linked.put(entry.getKey(), method.withCatches(catches));
        }
        return linked == null ? project : project.withMethods(linked);
    }

    private static boolean callsThrowingHelper(AnalyzedProject project, MethodModel method, CatchEvidence evidence) {
        for (MethodCall call : method.calls()) {
            if (call.target().isEmpty() || !within(call.location(), evidence.location())) continue;
            MethodModel target = project.methods().get(call.target().orElseThrow());
            if (target != null && target.annotations().contains(MethodModel.ALWAYS_THROWS_ANNOTATION)) return true;
        }
        return false;
    }

    private static boolean within(SourceLocation inner, SourceLocation outer) {
        return inner.file().equals(outer.file())
                && inner.startLine() >= outer.startLine() && inner.startLine() <= outer.endLine();
    }
}
