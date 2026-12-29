package dev.diagscope.core.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * What a handler does with the exception it caught.
 *
 * @param propagatesElsewhere whether the failure still leaves the method although the handler contains no
 *        {@code throw}: it is collected (or assigned) and the method throws it further down, or the handler calls a
 *        helper that always throws
 * @param guardsOnlyRelease whether the protected block does nothing but close a resource
 */
public record CatchEvidence(
        SourceLocation location,
        String exceptionType,
        boolean empty,
        boolean hasLog,
        boolean hasThrow,
        boolean hasReturn,
        String returnedExpression,
        boolean explicitlySuppressesSilentCatch,
        boolean preservesCause,
        boolean hasStableFailureCode,
        boolean runsOnOtherThread,
        boolean losesCauseOnRethrow,
        boolean propagatesElsewhere,
        boolean guardsOnlyRelease
) {
    public CatchEvidence {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(exceptionType, "exceptionType");
        returnedExpression = returnedExpression == null ? "" : returnedExpression;
    }

    /** Whether the caller of the method learns about the failure: thrown here, further down, or by a helper. */
    public boolean failureLeavesMethod() {
        return hasThrow || propagatesElsewhere;
    }

    /** Simple names of the caught types: two for {@code catch (IOException | java.sql.SQLException e)}. */
    public List<String> caughtTypes() {
        return Arrays.stream(exceptionType.split("\\|")).map(String::trim)
                .map(type -> type.substring(type.lastIndexOf('.') + 1)).toList();
    }

    /** Returns a copy that records that the failure still leaves the method. */
    public CatchEvidence withPropagatesElsewhere() {
        return propagatesElsewhere ? this : new CatchEvidence(location, exceptionType, empty, hasLog, hasThrow,
                hasReturn, returnedExpression, explicitlySuppressesSilentCatch, preservesCause, hasStableFailureCode,
                runsOnOtherThread, losesCauseOnRethrow, true, guardsOnlyRelease);
    }

    public CatchEvidence(
            SourceLocation location,
            String exceptionType,
            boolean empty,
            boolean hasLog,
            boolean hasThrow,
            boolean hasReturn,
            String returnedExpression,
            boolean explicitlySuppressesSilentCatch,
            boolean preservesCause,
            boolean hasStableFailureCode,
            boolean runsOnOtherThread,
            boolean losesCauseOnRethrow
    ) {
        this(location, exceptionType, empty, hasLog, hasThrow, hasReturn, returnedExpression,
                explicitlySuppressesSilentCatch, preservesCause, hasStableFailureCode, runsOnOtherThread,
                losesCauseOnRethrow, false, false);
    }

    public CatchEvidence(
            SourceLocation location,
            String exceptionType,
            boolean empty,
            boolean hasLog,
            boolean hasThrow,
            boolean hasReturn,
            String returnedExpression
    ) {
        this(location, exceptionType, empty, hasLog, hasThrow, hasReturn, returnedExpression,
                false, false, false, false, false);
    }

    public CatchEvidence(
            SourceLocation location,
            String exceptionType,
            boolean empty,
            boolean hasLog,
            boolean hasThrow,
            boolean hasReturn,
            String returnedExpression,
            boolean explicitlySuppressesSilentCatch,
            boolean preservesCause,
            boolean hasStableFailureCode,
            boolean runsOnOtherThread
    ) {
        this(location, exceptionType, empty, hasLog, hasThrow, hasReturn, returnedExpression,
                explicitlySuppressesSilentCatch, preservesCause, hasStableFailureCode, runsOnOtherThread, false);
    }

    public CatchEvidence(
            SourceLocation location,
            String exceptionType,
            boolean empty,
            boolean hasLog,
            boolean hasThrow,
            boolean hasReturn,
            String returnedExpression,
            boolean explicitlySuppressesSilentCatch,
            boolean preservesCause,
            boolean hasStableFailureCode
    ) {
        this(location, exceptionType, empty, hasLog, hasThrow, hasReturn, returnedExpression,
                explicitlySuppressesSilentCatch, preservesCause, hasStableFailureCode, false, false);
    }
}
