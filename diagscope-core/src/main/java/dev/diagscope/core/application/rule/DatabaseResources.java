package dev.diagscope.core.application.rule;

import dev.diagscope.core.domain.InvocationEvidence;
import dev.diagscope.core.domain.MethodModel;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared recognition of database resource acquisition and release, used by the JDBC, JPA and
 * {@code JdbcTemplate} rules so they classify the same call the same way.
 */
final class DatabaseResources {

    /** Calls that hand back a resource the caller owns and must close. */
    static final Set<String> JDBC_ACQUISITIONS = Set.of(
            "getConnection", "createStatement", "prepareStatement", "prepareCall",
            "executeQuery", "getResultSet", "getGeneratedKeys");

    private static final Set<String> JDBC_RECEIVER_HINTS = Set.of(
            "datasource", "connection", "statement", "preparedstatement", "callablestatement",
            "resultset");

    private static final Set<String> CONNECTION_SOURCE_HINTS = Set.of(
            "datasource", "drivermanager", "pool", "driver", "connectionprovider");

    /** Calls that return a {@code ResultSet}, which its {@code Statement} closes when it is closed. */
    static final Set<String> RESULT_SET_ACQUISITIONS = Set.of("executeQuery", "getResultSet", "getGeneratedKeys");

    private static final Set<String> JDBC_RESOURCE_TYPES = Set.of(
            "Connection", "Statement", "PreparedStatement", "CallableStatement", "ResultSet");

    /** Driver-specific subtypes: OracleConnection, PgStatement, SQLServerResultSet. */
    private static final Pattern VENDOR_JDBC_TYPE = Pattern.compile(
            "(Oracle|Pg|PG|MySQL|Maria|SQLServer|DB2|H2|Hikari|Jdbc|JDBC)\\w*(Connection|Statement|ResultSet)");

    private static final Pattern JDBC_LOOKALIKE = Pattern.compile(
            "(?!javax?\\.sql\\.).+\\.(Connection|Statement|PreparedStatement|CallableStatement|ResultSet)\\??");

    /** Calls that hand the object they receive to something that outlives the method: a map, a list, a holder. */
    private static final Set<String> HAND_OVERS = Set.of(
            "put", "putIfAbsent", "add", "addLast", "addFirst", "offer", "push", "set", "register", "store");

    private static final Pattern RELEASE_HELPER = Pattern.compile("(close|release)\\w*");

    private static final Set<String> RELEASES = Set.of("close", "releaseConnection", "closeConnection");

    private DatabaseResources() {
    }

    /**
     * True when the variable leaves the method: a lambda returns it ({@code connection -> { ps = ...; return ps; }}, a
     * {@code PreparedStatementCreator}, whose statement JdbcTemplate closes), or it is stored somewhere that lives on.
     */
    static boolean handedOver(MethodModel method, String variable) {
        if (variable.isBlank()) return false;
        boolean returned = method.annotationAttribute(MethodModel.RETURNED_NAMES_ANNOTATION, "names").stream()
                .flatMap(names -> Arrays.stream(names.split(","))).anyMatch(variable::equals);
        return returned || method.invocations().stream().anyMatch(call ->
                HAND_OVERS.contains(call.methodName()) && call.arguments().contains(variable));
    }

    /** True when the method itself returns a JDBC resource, so its caller owns and closes what it acquires. */
    static boolean returnsJdbcResource(MethodModel method) {
        return JDBC_RESOURCE_TYPES.contains(simpleReturnType(method));
    }

    /** True when the method itself returns an {@code EntityManager}, so its caller owns and closes it. */
    static boolean returnsEntityManager(MethodModel method) {
        return "EntityManager".equals(simpleReturnType(method));
    }

    private static String simpleReturnType(MethodModel method) {
        return simpleType(method.returnType());
    }

    private static String simpleType(String type) {
        int generics = type.indexOf('<');
        if (generics >= 0) type = type.substring(0, generics);
        int dot = type.lastIndexOf('.');
        if (dot >= 0) type = type.substring(dot + 1);
        return type.replace("?", "").trim();
    }

    /** False only when the source declares the variable with a type that is not a JDBC one. */
    private static boolean mayHoldJdbcResource(InvocationEvidence invocation) {
        // java.sql.Connection is only visible through an import, so another package's Connection is another class
        String declared = invocation.assignedType();
        if (JDBC_LOOKALIKE.matcher(declared).matches()) return false;
        String type = simpleType(declared);
        return type.isEmpty() || JDBC_RESOURCE_TYPES.contains(type) || VENDOR_JDBC_TYPE.matcher(type).matches();
    }

    /**
     * True when nothing in the source says that a {@code getConnection()} hands out a JDBC connection: neither the
     * receiver nor the variable has a visible type. Many clients have a method of that name.
     */
    static boolean connectionKindUnknown(InvocationEvidence invocation) {
        return "getConnection".equals(invocation.methodName()) && invocation.assignedType().isBlank()
                && CONNECTION_SOURCE_HINTS.stream().noneMatch(hint(invocation)::contains);
    }

    /** True when the receiver of the call is recognisably a JDBC handle rather than an unrelated API. */
    static boolean looksJdbc(InvocationEvidence invocation) {
        // Index conn = getConnection(name), HttpURLConnection conn = getConnection(url)
        if (!mayHoldJdbcResource(invocation)) return false;
        if ("getConnection".equals(invocation.methodName())) {
            // A resolved receiver that is not a pool or driver (Liquibase's Database, a framework's own handle)
            // hands out a connection it owns and closes itself.
            String receiverType = invocation.receiverType() == null ? "" : invocation.receiverType().toLowerCase(Locale.ROOT);
            return receiverType.isBlank() || CONNECTION_SOURCE_HINTS.stream().anyMatch(receiverType::contains);
        }
        String receiver = hint(invocation);
        return JDBC_RECEIVER_HINTS.stream().anyMatch(receiver::contains);
    }

    /** True when the call obtains a container- or application-managed JPA {@code EntityManager}. */
    static boolean createsEntityManager(InvocationEvidence invocation) {
        return "createEntityManager".equals(invocation.methodName());
    }

    /** True when the call reaches the raw connection behind a {@code JdbcTemplate}. */
    static boolean escapesJdbcTemplate(InvocationEvidence invocation) {
        if (!"getConnection".equals(invocation.methodName())) {
            return false;
        }
        String hint = hint(invocation);
        // DataSourceUtils.getConnection is the transaction-aware way to get a connection, so it is not an escape.
        return hint.contains("jdbctemplate") || hint.contains("jdbcoperations")
                || hint.contains("namedparameterjdbc");
    }

    /**
     * Reports how the method releases {@code variable}: not at all, only on the success path, or on
     * every path because the release runs from a {@code finally} block.
     */
    static Release releaseOf(MethodModel method, String variable) {
        if (variable.isBlank()) {
            return Release.NONE;
        }
        Release release = Release.NONE;
        for (InvocationEvidence invocation : method.invocations()) {
            if (!isRelease(invocation, variable)) {
                continue;
            }
            int line = invocation.location().startLine();
            boolean onFailure = method.catches().stream().anyMatch(handler ->
                    line >= handler.location().startLine() && line <= handler.location().endLine());
            if (invocation.insideFinally() || onFailure) {
                return Release.GUARDED;
            }
            release = Release.HAPPY_PATH_ONLY;
        }
        return release;
    }

    private static boolean isRelease(InvocationEvidence invocation, String variable) {
        if (RELEASES.contains(invocation.methodName()) && variable.equals(invocation.scope())) {
            return true;
        }
        if (!RELEASE_HELPER.matcher(invocation.methodName()).matches()) {
            return false;
        }
        // DataSourceUtils.releaseConnection(connection, dataSource), closeQuietly(connection) and friends.
        return invocation.arguments().stream().anyMatch(variable::equals);
    }

    private static String hint(InvocationEvidence invocation) {
        return (RuleSupport.hintText(invocation)).toLowerCase(Locale.ROOT);
    }

    /** How a resource variable is released inside the method that acquired it. */
    enum Release {
        /** No release call is visible in the method. */
        NONE,
        /** Released, but only where the success path reaches it — a throw skips the release. */
        HAPPY_PATH_ONLY,
        /** Released from a {@code finally} block, so the failure path releases it too. */
        GUARDED
    }
}
