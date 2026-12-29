package dev.diagscope.core.application.rule;

import dev.diagscope.core.domain.AnalyzedProject;
import dev.diagscope.core.domain.Confidence;
import dev.diagscope.core.domain.Finding;
import dev.diagscope.core.domain.MethodModel;
import dev.diagscope.core.domain.Severity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reports {@code @TransactionalEventListener} methods that do not declare an explicit
 * {@code phase} attribute.
 *
 * <p><b>Why it matters:</b> When {@code phase} is not specified, Spring defaults to
 * {@code TransactionPhase.AFTER_COMMIT} — meaning the listener runs <em>after</em> the committing
 * transaction has already committed and the database session is closed. This is generally correct,
 * and many teams are unaware of this implicit default. The transaction that published the event is over by then, so
 * a write in the listener needs a transaction of its own.</p>
 *
 * <p>Combining it with {@code @Async} is not a defect: Spring Modulith's {@code @ApplicationModuleListener} is
 * {@code @Async @Transactional(propagation = REQUIRES_NEW) @TransactionalEventListener}.</p>
 *
 * <p><b>Detection strategy:</b></p>
 * <ol>
 *   <li>Find methods carrying {@code TransactionalEventListener} in their annotation set.</li>
 *   <li>Check {@code annotationAttributes("TransactionalEventListener")} for a {@code phase}
 *       key. If absent or blank, report it as INFO.</li>
 * </ol>
 */
public final class TransactionalEventListenerMissingPhaseRule implements ProjectRule {

    public static final String ID = "TRANSACTIONAL_EVENT_LISTENER_MISSING_PHASE";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<Finding> evaluate(AnalyzedProject project) {
        var findings = new ArrayList<Finding>();
        for (MethodModel method : project.methods().values()) {
            check(method, findings);
        }
        return List.copyOf(findings);
    }

    private static void check(MethodModel method, List<Finding> findings) {
        if (!method.annotations().contains("TransactionalEventListener")) return;

        var attrs = method.annotationAttributes().get("TransactionalEventListener");
        boolean phaseExplicit = attrs != null && attrs.containsKey("phase")
                && !attrs.get("phase").isBlank();

        if (phaseExplicit) return;

        boolean isAlsoAsync = method.annotations().contains("Async");
        String display = method.id().displayName();

        String message = "'" + display + "' uses @TransactionalEventListener without an explicit phase, so it runs after"
                + " the commit" + (isAlsoAsync ? ", on another thread" : "") + "."
                + (method.annotations().contains("Transactional") ? ""
                        : " It has no transaction of its own: a write in it does not join the one that published the event.");

        String recommendation = "Declare the phase to make the contract visible:"
                + " @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT). When the listener writes, give it"
                + " its own @Transactional(propagation = REQUIRES_NEW); combined with @Async that is what Spring"
                + " Modulith's @ApplicationModuleListener declares.";

        findings.add(new Finding(
                ID, Severity.INFO, Confidence.HIGH, method.location(),
                message,
                recommendation,
                List.of(),
                Map.of(
                        "method", display,
                        "alsoAsync", String.valueOf(isAlsoAsync),
                        "declaringType", method.id().declaringType()
                )));
    }
}
