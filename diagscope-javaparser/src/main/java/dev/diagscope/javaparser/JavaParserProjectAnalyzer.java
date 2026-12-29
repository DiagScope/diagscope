package dev.diagscope.javaparser;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.Problem;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.AnnotationDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.comments.Comment;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayInitializerExpr;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.SwitchExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.BreakStmt;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.DoStmt;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.ReturnStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.SwitchEntry;
import com.github.javaparser.ast.stmt.SwitchStmt;
import com.github.javaparser.ast.stmt.ThrowStmt;
import com.github.javaparser.ast.stmt.TryStmt;
import com.github.javaparser.ast.stmt.WhileStmt;
import com.github.javaparser.symbolsolver.JavaSymbolSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ClassLoaderTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.CombinedTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.JavaParserTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ReflectionTypeSolver;
import dev.diagscope.core.application.AnalysisOptions;
import dev.diagscope.core.application.AnalysisPolicy;
import dev.diagscope.core.application.port.out.ProjectAnalyzer;
import dev.diagscope.core.domain.AdviceKind;
import dev.diagscope.core.domain.AnalyzedProject;
import dev.diagscope.core.domain.AspectAdvice;
import dev.diagscope.core.domain.ModuleScope;
import dev.diagscope.core.domain.MethodVisibility;
import dev.diagscope.core.domain.ProxyProfile;
import dev.diagscope.core.domain.ProjectLayout;
import dev.diagscope.core.domain.CatchEvidence;
import dev.diagscope.core.domain.CallableShape;
import dev.diagscope.core.domain.Entrypoint;
import dev.diagscope.core.domain.EntrypointType;
import dev.diagscope.core.domain.IdentityConflict;
import dev.diagscope.core.domain.InvocationEvidence;
import dev.diagscope.core.domain.InvocationResultUsage;
import dev.diagscope.core.domain.MethodCall;
import dev.diagscope.core.domain.MethodId;
import dev.diagscope.core.domain.MethodModel;
import dev.diagscope.core.domain.MetricNameEvidence;
import dev.diagscope.core.domain.MetricTagEvidence;
import dev.diagscope.core.domain.ParseFailure;
import dev.diagscope.core.domain.ResolutionReason;
import dev.diagscope.core.domain.SourceLocation;
import dev.diagscope.jvmanalysis.ProjectLayoutDetector;
import dev.diagscope.jvmanalysis.AspectPointcutMatcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ForkJoinPool;
import java.util.regex.Pattern;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Syntax-first Java source adapter for the alpha release. */
public final class JavaParserProjectAnalyzer implements ProjectAnalyzer {
    private static final Set<String> REST_MAPPING_ANNOTATIONS = Set.of(
            "RequestMapping", "GetMapping", "PostMapping", "PutMapping", "PatchMapping", "DeleteMapping"
    );
    /** Standard JAX-RS method annotations, used by Quarkus REST resource classes. */
    private static final Set<String> JAX_RS_HTTP_METHOD_ANNOTATIONS = Set.of(
            "GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS"
    );
    private static final Set<String> SPRING_STEREOTYPES = Set.of(
            "Component", "Service", "Repository", "Controller", "RestController", "Configuration",
            "ControllerAdvice", "RestControllerAdvice", "Aspect"
    );
    /** Annotations whose behaviour is delivered by a Spring proxy rather than by the method body. */
    private static final Set<String> PROXIED_ANNOTATIONS = Set.of(
            "Transactional", "Async", "Cacheable", "CacheEvict", "CachePut", "Caching",
            "Retryable", "CircuitBreaker", "RateLimiter", "Bulkhead", "TimeLimiter",
            "PreAuthorize", "PostAuthorize", "Secured", "RolesAllowed", "Validated",
            "Observed", "Timed", "Counted", "NewSpan", "ContinueSpan"
    );
    /** DI annotations that, when placed on a field, indicate field injection rather than constructor injection. */
    private static final Set<String> FIELD_INJECTION_ANNOTATIONS = Set.of("Autowired", "Inject", "Resource");
    private static final Set<String> EAGER_COLLECTION_ANNOTATIONS = Set.of("OneToMany", "ManyToMany");
    private static final Set<String> LOGGER_METHODS = Set.of("trace", "debug", "info", "warn", "error", "log");
    private static final Set<String> OBSERVING_COMPLETION_METHODS = Set.of(
            "get", "join", "whenComplete", "handle", "exceptionally", "thenAccept", "thenRun"
    );
    private static final Pattern STABLE_FAILURE_CODE = Pattern.compile("[A-Z][A-Z0-9_.-]{2,}");
    private static final Pattern SILENT_CATCH_SUPPRESSION = Pattern.compile(
            "(?i)diagscope\\s*:\\s*ignore\\s+SILENT_CATCH\\s*--\\s*\\S.*"
    );

    @Override
    public AnalyzedProject analyze(Path projectDirectory, AnalysisOptions options) {
        Objects.requireNonNull(projectDirectory, "projectDirectory");
        Objects.requireNonNull(options, "options");
        ProjectLayout layout = ProjectLayoutDetector.detect(projectDirectory, options.additionalSourceRoots());
        Path root = layout.root();

        List<Path> sourceFiles = discoverSourceFiles(layout.sourceRoots()).stream()
                .filter(file -> !options.policy().ignores(root.relativize(file.toAbsolutePath().normalize())))
                .toList();
        ParseBatch parseBatch = parseFiles(layout, sourceFiles,
                explicitClasspath(root, options.explicitClasspath()), options);
        MappedProject mapped = mergeMappedUnits(parseBatch.units(), layout);
        List<AspectAdvice> aspects = collectAspects(mapped);
        Map<MethodId, MethodModel> methods = resolveLocalCalls(mapped, aspects, layout);
        List<Entrypoint> entrypoints = detectEntrypoints(mapped,
                options.enabledEntrypointTypes(), options.policy());

        var failures = new ArrayList<ParseFailure>(parseBatch.failures());
        failures.sort(Comparator.comparing(failure -> failure.file().toString()));
        return new AnalyzedProject(root.getFileName().toString(), root, layout, methods, entrypoints,
                sourceFiles.size(), failures, aspects, mapped.identityConflicts());
    }

    /** Collects the Java files of every source root, deduplicated so nested modules cannot double count. */
    private static List<Path> discoverSourceFiles(List<Path> sourceRoots) {
        var files = new java.util.TreeSet<Path>();
        for (Path sourceRoot : sourceRoots) {
            try (var stream = Files.find(sourceRoot, Integer.MAX_VALUE,
                    (path, attributes) -> attributes.isRegularFile() && path.toString().endsWith(".java"))) {
                stream.forEach(files::add);
            } catch (IOException exception) {
                throw new IllegalStateException("Unable to discover Java sources under " + sourceRoot, exception);
            }
        }
        return List.copyOf(files);
    }

    private static ParseBatch parseFiles(
            ProjectLayout layout,
            List<Path> files,
            List<Path> explicitClasspath,
            AnalysisOptions options
    ) {
        Path root = layout.root();
        List<Path> sourceRoots = layout.sourceRoots();
        int parallelism = options.parallelism();
        AnalysisPolicy policy = options.policy();
        var units = new MappedUnit[files.size()];
        var failures = new ParseFailure[files.size()];
        ParserResources parserResources = parserResources(sourceRoots, explicitClasspath);
        ParserConfiguration configuration = parserResources.configuration();
        boolean symbolResolutionEnabled = !explicitClasspath.isEmpty();
        int workers = explicitClasspath.isEmpty() ? parallelism : 1;
        var pool = new ForkJoinPool(Math.min(workers, Math.max(1, files.size())));
        try {
            pool.submit(() -> IntStream.range(0, files.size()).parallel().forEach(index -> {
                Path file = files.get(index);
                Path relativeFile = root.relativize(file.toAbsolutePath().normalize());
                try {
                    var result = new JavaParser(configuration).parse(file);
                    result.getResult().ifPresent(unit -> units[index] = mapUnit(
                            new SourceContext(root, file, policy, symbolResolutionEnabled), unit));
                    if (!result.getProblems().isEmpty()) {
                        failures[index] = new ParseFailure(relativeFile, problemMessage(result.getProblems()));
                    } else if (result.getResult().isEmpty()) {
                        failures[index] = new ParseFailure(relativeFile, "JavaParser produced no compilation unit");
                    }
                } catch (IOException | RuntimeException exception) {
                    failures[index] = new ParseFailure(relativeFile,
                            exception.getClass().getSimpleName() + ": " + safeMessage(exception));
                }
            })).join();
        } finally {
            pool.shutdown();
            parserResources.close();
        }
        return new ParseBatch(
                Arrays.stream(units).filter(Objects::nonNull).toList(),
                Arrays.stream(failures).filter(Objects::nonNull).toList()
        );
    }

    private static ParserResources parserResources(List<Path> sourceRoots, List<Path> explicitClasspath) {
        var configuration = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_25);
        if (explicitClasspath.isEmpty()) return new ParserResources(configuration, null);

        var solver = new CombinedTypeSolver();
        solver.add(new ReflectionTypeSolver(true));
        sourceRoots.stream().filter(Files::isDirectory).forEach(root -> solver.add(new JavaParserTypeSolver(root)));
        try {
            URL[] urls = explicitClasspath.stream().map(path -> {
                try {
                    return path.toUri().toURL();
                } catch (java.net.MalformedURLException exception) {
                    throw new IllegalArgumentException("Invalid classpath entry: " + path, exception);
                }
            }).toArray(URL[]::new);
            var loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
            solver.add(new ClassLoaderTypeSolver(loader));
            configuration.setSymbolResolver(new JavaSymbolSolver(solver));
            return new ParserResources(configuration, loader);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Unable to configure explicit classpath: "
                    + exception.getMessage(), exception);
        }
    }

    private static List<Path> explicitClasspath(Path root, List<Path> configured) {
        var result = new LinkedHashSet<Path>();
        for (Path entry : configured) {
            Path resolved = entry.isAbsolute() ? entry.toAbsolutePath().normalize()
                    : root.resolve(entry).toAbsolutePath().normalize();
            if (!Files.exists(resolved)) {
                throw new IllegalArgumentException("Explicit classpath entry does not exist: " + resolved);
            }
            if (!Files.isDirectory(resolved) && !Files.isRegularFile(resolved)) {
                throw new IllegalArgumentException("Explicit classpath entry is not a file or directory: "
                        + resolved);
            }
            String name = resolved.getFileName().toString().toLowerCase(Locale.ROOT);
            if (Files.isRegularFile(resolved) && !name.endsWith(".jar") && !name.endsWith(".zip")) {
                throw new IllegalArgumentException("Explicit classpath entry must be a JAR/ZIP or directory: "
                        + resolved);
            }
            result.add(resolved);
        }
        return List.copyOf(result);
    }

    private static String problemMessage(List<Problem> problems) {
        return problems.stream().limit(3).map(Problem::getVerboseMessage)
                .map(message -> message.replace('\r', ' ').replace('\n', ' '))
                .reduce((left, right) -> left + " | " + right)
                .orElse("Unknown parser problem");
    }

    private static String safeMessage(Throwable throwable) {
        return throwable.getMessage() == null || throwable.getMessage().isBlank()
                ? "No diagnostic message"
                : throwable.getMessage();
    }

    private static MappedUnit mapUnit(SourceContext context, CompilationUnit unit) {
        Path root = context.root();
        Path file = context.file();
        var rawMethods = new ArrayList<RawMethod>();
        var types = new ArrayList<TypeInfo>();
        String packageName = unit.getPackageDeclaration().map(node -> node.getNameAsString()).orElse("");
        for (Node node : unit.findAll(Node.class, TypeDeclaration.class::isInstance)) {
            TypeDeclaration<?> type = (TypeDeclaration<?>) node;
            if (hasMethodAncestor(type)) continue;
            String qualifiedName = qualifiedTypeName(packageName, type);
            Map<String, String> declaredVariables = declaredTypeVariables(type);
            List<AnnotationDescriptor> typeAnnotations = annotations(type.getAnnotations());
            var syntheticMarkers = syntheticTypeMarkers(unit, type, typeAnnotations);
            if (!syntheticMarkers.isEmpty()) {
                var augmented = new ArrayList<>(typeAnnotations);
                augmented.addAll(syntheticMarkers);
                typeAnnotations = List.copyOf(augmented);
            }
            types.add(typeInfo(qualifiedName, type, typeAnnotations));

            for (BodyDeclaration<?> member : type.getMembers()) {
                if (!member.isMethodDeclaration()) continue;
                rawMethods.add(mapMethod(context, qualifiedName, member.asMethodDeclaration(),
                        declaredVariables, typeAnnotations));
            }
        }
        return new MappedUnit(root.relativize(file.toAbsolutePath().normalize()),
                List.copyOf(rawMethods), List.copyOf(types), declaresProducerListener(unit));
    }

    /**
     * The class-level facts the rules read, as synthetic annotations. The merge step propagates them into every
     * method's effective annotation set without domain changes.
     */
    private static List<AnnotationDescriptor> syntheticTypeMarkers(
            CompilationUnit unit, TypeDeclaration<?> type, List<AnnotationDescriptor> typeAnnotations) {
        var markers = new ArrayList<AnnotationDescriptor>();
        fieldInjectionMarker(type).ifPresent(markers::add);
        eagerCollectionMarker(type).ifPresent(markers::add);
        optionalAutowiredMarker(type).ifPresent(markers::add);
        // @Transactional from jakarta/javax.transaction is a CDI interceptor binding, not Spring's: it has no
        // readOnly attribute and is not subject to Spring's proxy rules. Record which one the file imports.
        if (usesJakartaTransactional(unit)) {
            markers.add(new AnnotationDescriptor(MethodModel.JAKARTA_TRANSACTIONAL_ANNOTATION, Map.of()));
        }
        repositoryMarker(type, typeAnnotations).ifPresent(markers::add);
        lazyConstructorMarker(type).ifPresent(markers::add);
        return markers;
    }

    /** Field injection: any field in this class carries @Autowired, @Inject, or @Resource. */
    private static Optional<AnnotationDescriptor> fieldInjectionMarker(TypeDeclaration<?> type) {
        boolean present = type.getMembers().stream()
                .filter(BodyDeclaration::isFieldDeclaration)
                .anyMatch(field -> field.asFieldDeclaration().getAnnotations().stream()
                        .map(a -> a.getName().getIdentifier())
                        .anyMatch(FIELD_INJECTION_ANNOTATIONS::contains));
        return present ? Optional.of(new AnnotationDescriptor("FieldInjectionPresent", Map.of())) : Optional.empty();
    }

    /** JPA collections fetched eagerly: @OneToMany / @ManyToMany(fetch = EAGER). */
    private static Optional<AnnotationDescriptor> eagerCollectionMarker(TypeDeclaration<?> type) {
        var eagerMembers = type.getMembers().stream()
                .filter(BodyDeclaration::isFieldDeclaration)
                .filter(member -> annotations(member.asFieldDeclaration().getAnnotations()).stream()
                        .anyMatch(a -> EAGER_COLLECTION_ANNOTATIONS.contains(a.name())
                                && a.attributes().getOrDefault("fetch", "").contains("EAGER")))
                .toList();
        if (eagerMembers.isEmpty()) return Optional.empty();
        String eagerFields = eagerMembers.stream()
                .flatMap(member -> member.asFieldDeclaration().getVariables().stream())
                .map(variable -> variable.getNameAsString())
                .collect(java.util.stream.Collectors.joining(","));
        return Optional.of(new AnnotationDescriptor("EagerCollectionFetch", Map.of(
                "fields", eagerFields, "line", lineOf(eagerMembers.get(0)))));
    }

    /** Fields injected with @Autowired(required = false) stay null when no bean matches. */
    private static Optional<AnnotationDescriptor> optionalAutowiredMarker(TypeDeclaration<?> type) {
        String optionalFields = type.getMembers().stream()
                .filter(BodyDeclaration::isFieldDeclaration)
                .map(BodyDeclaration::asFieldDeclaration)
                .filter(field -> annotations(field.getAnnotations()).stream().anyMatch(a ->
                        "Autowired".equals(a.name()) && "false".equals(a.attributes().get("required"))))
                .filter(field -> !isNullSafeInjectionType(field.getCommonType().asString()))
                .flatMap(field -> field.getVariables().stream())
                .map(variable -> variable.getNameAsString())
                .collect(java.util.stream.Collectors.joining(","));
        return optionalFields.isEmpty() ? Optional.empty()
                : Optional.of(new AnnotationDescriptor(MethodModel.OPTIONAL_AUTOWIRED_ANNOTATION,
                        Map.of("fields", optionalFields)));
    }

    /**
     * An interface extending a Spring Data repository is instantiated by the container, so treat it as a
     * {@code @Repository} bean: its proxy carries the transaction and caching advice declared on it.
     */
    private static Optional<AnnotationDescriptor> repositoryMarker(
            TypeDeclaration<?> type, List<AnnotationDescriptor> typeAnnotations) {
        if (!type.isClassOrInterfaceDeclaration() || !type.asClassOrInterfaceDeclaration().isInterface()) {
            return Optional.empty();
        }
        if (typeAnnotations.stream().anyMatch(a -> "Repository".equals(a.name()))) return Optional.empty();
        boolean repository = type.asClassOrInterfaceDeclaration().getExtendedTypes().stream()
                .anyMatch(extended -> extended.getNameAsString().endsWith("Repository"))
                || typeAnnotations.stream().anyMatch(a -> "RepositoryDefinition".equals(a.name()));
        return repository ? Optional.of(new AnnotationDescriptor("Repository", Map.of())) : Optional.empty();
    }

    /** @Lazy on a constructor parameter: constructors are not mapped as methods, so surface it here. */
    private static Optional<AnnotationDescriptor> lazyConstructorMarker(TypeDeclaration<?> type) {
        return type.getMembers().stream()
                .filter(BodyDeclaration::isConstructorDeclaration)
                .flatMap(member -> member.asConstructorDeclaration().getParameters().stream())
                .filter(parameter -> parameter.getAnnotations().stream()
                        .anyMatch(a -> "Lazy".equals(a.getName().getIdentifier())))
                .findFirst()
                .map(parameter -> new AnnotationDescriptor("LazyConstructorParameter",
                        Map.of("line", lineOf(parameter))));
    }

    /** Injection points whose type already models absence, so a missing bean never yields a null reference. */
    private static boolean isNullSafeInjectionType(String type) {
        return type.startsWith("Optional<") || type.startsWith("ObjectProvider<") || type.startsWith("Provider<")
                || type.startsWith("java.util.Optional<");
    }

    private static boolean usesJakartaTransactional(CompilationUnit unit) {
        boolean jakarta = false;
        for (var declaration : unit.getImports()) {
            String name = declaration.getNameAsString();
            boolean wildcard = declaration.isAsterisk();
            if (name.startsWith("org.springframework.transaction.annotation")
                    || name.equals("org.springframework.transaction.annotation.Transactional")) {
                return false;
            }
            if (name.equals("jakarta.transaction.Transactional") || name.equals("javax.transaction.Transactional")
                    || wildcard && (name.equals("jakarta.transaction") || name.equals("javax.transaction"))) {
                jakarta = true;
            }
        }
        return jakarta;
    }

    /**
     * Merges the files of the project. A type or method declared again in another module keeps its place under that
     * module's qualifier (ADR-0006); only a repeat inside one module is an identity conflict.
     */
    private static MappedProject mergeMappedUnits(List<MappedUnit> units, ProjectLayout layout) {
        var rawMethods = new LinkedHashMap<MethodId, RawMethod>(Math.max(16, units.size() * 4));
        var types = new LinkedHashMap<String, TypeInfo>();
        var conflicts = new ArrayList<IdentityConflict>();
        var typeFiles = new HashMap<String, Path>();

        for (var unit : units) {
            String unitModule = layout.moduleOf(unit.file());
            for (var type : unit.types()) {
                TypeInfo previous = types.putIfAbsent(type.qualifiedName(), type);
                if (previous == null) {
                    typeFiles.put(type.qualifiedName(), unit.file());
                } else if (layout.moduleOf(typeFiles.get(type.qualifiedName())).equals(unitModule)) {
                    conflicts.add(new IdentityConflict(IdentityConflict.Kind.TYPE, type.qualifiedName(),
                            typeFiles.get(type.qualifiedName()), unit.file()));
                }
            }
            for (var rawMethod : unit.rawMethods()) {
                RawMethod previous = rawMethods.putIfAbsent(rawMethod.id(), rawMethod);
                if (previous == null) continue;
                String keptModule = layout.moduleOf(previous.location().file());
                String module = layout.moduleOf(rawMethod.location().file());
                if (!keptModule.equals(module)) {
                    MethodId qualified = rawMethod.id().withModule(module);
                    if (rawMethods.putIfAbsent(qualified, rawMethod.withId(qualified)) == null) continue;
                }
                conflicts.add(new IdentityConflict(IdentityConflict.Kind.METHOD, rawMethod.id().displayName(),
                        previous.location().file(), rawMethod.location().file()));
            }
        }
        boolean producerListenerVisible = units.stream().anyMatch(MappedUnit::producerListenerVisible);
        return new MappedProject(
                Collections.unmodifiableMap(new LinkedHashMap<>(rawMethods)),
                Collections.unmodifiableMap(new LinkedHashMap<>(types)),
                List.copyOf(conflicts),
                producerListenerVisible
        );
    }

    private static RawMethod mapMethod(
            SourceContext context,
            String declaringType,
            MethodDeclaration method,
            Map<String, String> declaredVariables,
            List<AnnotationDescriptor> typeAnnotations
    ) {
        Path root = context.root();
        Path file = context.file();
        AnalysisPolicy policy = context.policy();
        boolean symbolResolutionEnabled = context.symbolResolutionEnabled();
        MethodId id = methodId(declaringType, method);
        SourceLocation methodLocation = location(root, file, method);
        List<AnnotationDescriptor> methodAnnotations = methodAnnotationsOf(method);

        var variableTypes = variableTypesOf(method, declaredVariables);
        var catches = method.findAll(CatchClause.class).stream()
                .filter(clause -> belongsToMethod(clause, method))
                .map(clause -> catchEvidence(root, file, clause, variableTypes, policy))
                .sorted(Comparator.comparingInt(evidence -> evidence.location().startLine()))
                .toList();

        var parameterNames = new LinkedHashSet<String>();
        method.getParameters().forEach(parameter -> parameterNames.add(parameter.getNameAsString()));
        var localNames = new LinkedHashSet<String>();
        method.findAll(VariableDeclarator.class).stream()
                .filter(variable -> belongsToMethod(variable, method))
                .forEach(variable -> localNames.add(variable.getNameAsString()));
        var fieldNames = new LinkedHashSet<>(declaredVariables.keySet());
        fieldNames.removeAll(parameterNames);
        fieldNames.removeAll(localNames);
        var constantFieldNames = new LinkedHashSet<String>();
        fieldNames.stream().filter(name -> name.equals(name.toUpperCase(Locale.ROOT)))
                .forEach(constantFieldNames::add);
        var metricNamesContext = new MetricEvidenceExtractor.Names(
                Collections.unmodifiableMap(new LinkedHashMap<>(variableTypes)),
                Set.copyOf(parameterNames), Set.copyOf(localNames),
                Set.copyOf(fieldNames), Set.copyOf(constantFieldNames));

        var extracted = new MethodCalls();
        collectCalls(root, file, method, variableTypes, policy, symbolResolutionEnabled, metricNamesContext, extracted);

        int varargIndex = method.getParameters().stream().filter(parameter -> parameter.isVarArgs())
                .findFirst().map(method.getParameters()::indexOf).orElse(-1);
        int minimumArity = varargIndex >= 0 ? method.getParameters().size() - 1
                : method.getParameters().size();
        int maximumArity = varargIndex >= 0 ? Integer.MAX_VALUE : method.getParameters().size();

        return new RawMethod(id, methodLocation, typeAnnotations, methodAnnotations,
                catches,
                // Receivers that are variables declared inside this method cannot be shared state.
                InvocationEvidence.withVariableScope(extracted.invocations, localNames, parameterNames),
                dedupeTags(extracted.metricTags), dedupeMeters(extracted.metricNames),
                List.copyOf(extracted.calls), Collections.unmodifiableMap(new LinkedHashMap<>(variableTypes)),
                visibility(method), method.isStatic(), method.isFinal(), method.getTypeAsString(),
                minimumArity, maximumArity, varargIndex,
                method.getTypeParameters().stream().map(parameter -> parameter.getNameAsString())
                        .collect(java.util.stream.Collectors.toSet()), method.getBody().isPresent(),
                throwsInFinally(root, file, method));
    }

    /** Annotations written on the method plus the synthetic ones the rules read. */
    private static List<AnnotationDescriptor> methodAnnotationsOf(MethodDeclaration method) {
        var annotations = new ArrayList<>(annotations(method.getAnnotations()));
        // Synthesise a "Synchronized" annotation for the Java 'synchronized' keyword so that
        // VIRTUAL_THREAD_WITH_SYNCHRONIZED can detect it the same way it detects Kotlin's @Synchronized.
        if (method.isSynchronized()) annotations.add(new AnnotationDescriptor("Synchronized", Map.of()));
        // Synthesise a "Final" annotation for the Java 'final' keyword so that
        // TRANSACTIONAL_ON_FINAL_METHOD can detect it without a MethodModel change.
        if (method.isFinal()) annotations.add(new AnnotationDescriptor("Final", Map.of()));
        if (method.isDefault()) {
            annotations.add(new AnnotationDescriptor(MethodModel.IMPLEMENTED_IN_INTERFACE_ANNOTATION, Map.of()));
        }
        // Expose parameter names so rules can tell whether an argument comes from the caller.
        if (!method.getParameters().isEmpty()) {
            annotations.add(new AnnotationDescriptor("ParameterNames", Map.of("names", method.getParameters().stream()
                    .map(parameter -> parameter.getNameAsString())
                    .collect(java.util.stream.Collectors.joining(",")))));
        }
        parameterAnnotationsOf(method).ifPresent(annotations::add);
        if (alwaysThrows(method)) {
            annotations.add(new AnnotationDescriptor(MethodModel.ALWAYS_THROWS_ANNOTATION, Map.of()));
        }
        String returnedNames = method.findAll(ReturnStmt.class).stream()
                .filter(statement -> belongsToMethod(statement, method))
                .flatMap(statement -> statement.getExpression().stream())
                .filter(NameExpr.class::isInstance).map(Node::toString)
                .distinct().sorted().collect(java.util.stream.Collectors.joining(","));
        if (!returnedNames.isEmpty()) {
            annotations.add(new AnnotationDescriptor(MethodModel.RETURNED_NAMES_ANNOTATION,
                    Map.of("names", returnedNames)));
        }
        annotations.add(new AnnotationDescriptor(MethodModel.CYCLOMATIC_ANNOTATION,
                Map.of("value", Integer.toString(cyclomaticComplexity(method)))));
        var nullChecked = nullCheckedNames(method);
        if (!nullChecked.isEmpty()) {
            annotations.add(new AnnotationDescriptor(MethodModel.NULL_CHECKED_ANNOTATION,
                    Map.of("names", String.join(",", nullChecked))));
        }
        return List.copyOf(annotations);
    }

    /** Annotations on each parameter (p0, p1, ...), so rules can tell @RequestBody @Valid from a bare parameter. */
    private static Optional<AnnotationDescriptor> parameterAnnotationsOf(MethodDeclaration method) {
        var byIndex = new LinkedHashMap<String, String>();
        for (int index = 0; index < method.getParameters().size(); index++) {
            var names = method.getParameter(index).getAnnotations().stream()
                    .map(a -> a.getName().getIdentifier()).collect(java.util.stream.Collectors.joining(","));
            if (!names.isEmpty()) byIndex.put("p" + index, names);
        }
        return byIndex.isEmpty() ? Optional.empty()
                : Optional.of(new AnnotationDescriptor(MethodModel.PARAMETER_ANNOTATIONS, byIndex));
    }

    /** True when no path of the method returns: it has no {@code return} and its last statement always throws. */
    private static boolean alwaysThrows(MethodDeclaration method) {
        return method.getBody().filter(JavaParserProjectAnalyzer::endsInThrow).isPresent()
                && method.findAll(ReturnStmt.class).stream().noneMatch(statement ->
                        belongsToMethod(statement, method) && statement.findAncestor(LambdaExpr.class).isEmpty());
    }

    private static boolean endsInThrow(Statement statement) {
        if (statement instanceof ThrowStmt) return true;
        if (statement instanceof BlockStmt block) {
            return block.getStatements().getLast().filter(JavaParserProjectAnalyzer::endsInThrow).isPresent();
        }
        if (statement instanceof IfStmt conditional) {
            return endsInThrow(conditional.getThenStmt())
                    && conditional.getElseStmt().filter(JavaParserProjectAnalyzer::endsInThrow).isPresent();
        }
        if (statement instanceof TryStmt guarded) {
            return guarded.getFinallyBlock().filter(JavaParserProjectAnalyzer::endsInThrow).isPresent()
                    || endsInThrow(guarded.getTryBlock())
                            && guarded.getCatchClauses().stream().allMatch(clause -> endsInThrow(clause.getBody()));
        }
        return false;
    }

    /** McCabe cyclomatic complexity: one path plus one per decision point (lambdas count towards their method). */
    private static int cyclomaticComplexity(MethodDeclaration method) {
        return 1
                + method.findAll(com.github.javaparser.ast.stmt.IfStmt.class).size()
                + method.findAll(com.github.javaparser.ast.stmt.ForStmt.class).size()
                + method.findAll(com.github.javaparser.ast.stmt.ForEachStmt.class).size()
                + method.findAll(com.github.javaparser.ast.stmt.WhileStmt.class).size()
                + method.findAll(com.github.javaparser.ast.stmt.DoStmt.class).size()
                + method.findAll(com.github.javaparser.ast.stmt.CatchClause.class).size()
                + method.findAll(com.github.javaparser.ast.expr.ConditionalExpr.class).size()
                + (int) method.findAll(com.github.javaparser.ast.stmt.SwitchEntry.class).stream()
                        .filter(entry -> !entry.getLabels().isEmpty()).count()
                + (int) method.findAll(com.github.javaparser.ast.expr.BinaryExpr.class).stream()
                        .filter(binary -> binary.getOperator() == com.github.javaparser.ast.expr.BinaryExpr.Operator.AND
                                || binary.getOperator() == com.github.javaparser.ast.expr.BinaryExpr.Operator.OR)
                        .count();
    }

    /** Variables the method compares with null (x == null, x != null), so rules can see the guard. */
    private static java.util.TreeSet<String> nullCheckedNames(MethodDeclaration method) {
        var names = new java.util.TreeSet<String>();
        for (var binary : method.findAll(com.github.javaparser.ast.expr.BinaryExpr.class)) {
            boolean equality = binary.getOperator() == com.github.javaparser.ast.expr.BinaryExpr.Operator.EQUALS
                    || binary.getOperator() == com.github.javaparser.ast.expr.BinaryExpr.Operator.NOT_EQUALS;
            if (!equality) continue;
            var other = binary.getLeft().isNullLiteralExpr() ? binary.getRight()
                    : binary.getRight().isNullLiteralExpr() ? binary.getLeft() : null;
            if (other != null) names.add(other.toString().replaceFirst("^this\\.", ""));
        }
        return names;
    }

    /** The declared type of every name visible in the method: fields, parameters, locals and catch parameters. */
    private static LinkedHashMap<String, String> variableTypesOf(
            MethodDeclaration method, Map<String, String> declaredVariables) {
        var variableTypes = new LinkedHashMap<>(declaredVariables);
        method.getParameters().forEach(parameter ->
                variableTypes.put(parameter.getNameAsString(), parameter.getTypeAsString()));
        method.findAll(VariableDeclarator.class).stream()
                .filter(variable -> belongsToMethod(variable, method))
                .forEach(variable -> variableTypes.put(variable.getNameAsString(), variable.getTypeAsString()));
        method.findAll(CatchClause.class).stream()
                .filter(clause -> belongsToMethod(clause, method))
                .forEach(clause -> variableTypes.put(
                        clause.getParameter().getNameAsString(), clause.getParameter().getTypeAsString()));
        return variableTypes;
    }

    /** What the call expressions of one method produce, filled in source order. */
    private static final class MethodCalls {
        final List<InvocationEvidence> invocations = new ArrayList<>();
        final List<MetricTagEvidence> metricTags = new ArrayList<>();
        final List<MetricNameEvidence> metricNames = new ArrayList<>();
        final List<RawCall> calls = new ArrayList<>();
    }

    private static void collectCalls(
            Path root, Path file, MethodDeclaration method, Map<String, String> variableTypes, AnalysisPolicy policy,
            boolean symbolResolutionEnabled, MetricEvidenceExtractor.Names metricNamesContext, MethodCalls out) {
        List<MethodCallExpr> methodCalls = method.findAll(MethodCallExpr.class).stream()
                .filter(call -> belongsToMethod(call, method))
                .sorted(Comparator.comparingInt(call -> call.getBegin().map(position -> position.line).orElse(1)))
                .toList();
        for (var call : methodCalls) {
            InvocationEvidence invocation = invocationEvidence(
                    root, file, call, variableTypes, policy, symbolResolutionEnabled);
            out.invocations.add(invocation);
            SourceLocation callLocation = location(root, file, call);
            out.metricTags.addAll(MetricEvidenceExtractor.tags(callLocation, call, metricNamesContext));
            MetricEvidenceExtractor.meter(callLocation, call, metricNamesContext).ifPresent(out.metricNames::add);
            out.calls.add(new RawCall(location(root, file, call), scope(call), invocation.receiverType(),
                    call.getNameAsString(), call.getArguments().size(), invocation.argumentTypes()));
        }
        // Capture constructor calls (new Foo(args)) as synthetic invocations so rules can detect
        // patterns like new FixedBackOff(0, 3) for KAFKA_RETRY_WITHOUT_BACKOFF.
        // Convention: methodName = simple class name, scope = "", receiverType = "".
        method.findAll(ObjectCreationExpr.class).stream()
                .filter(call -> belongsToMethod(call, method))
                .sorted(Comparator.comparingInt(call -> call.getBegin().map(pos -> pos.line).orElse(1)))
                .forEach(call -> out.invocations.add(constructorInvocationEvidence(root, file, call)));
    }

    /** Throw statements directly inside finally blocks: a throw there replaces any exception from the try block. */
    private static List<SourceLocation> throwsInFinally(Path root, Path file, MethodDeclaration method) {
        return method.findAll(TryStmt.class).stream()
                .filter(tryStmt -> belongsToMethod(tryStmt, method))
                .filter(tryStmt -> tryStmt.getFinallyBlock().isPresent())
                .flatMap(tryStmt -> tryStmt.getFinallyBlock().get()
                        .findAll(ThrowStmt.class).stream()
                        .filter(throwStmt -> isDirectlyInFinally(throwStmt, tryStmt))
                        .map(throwStmt -> location(root, file, throwStmt)))
                .toList();
    }

    /**
     * Returns {@code true} when {@code throwStmt} sits directly inside the finally block of
     * {@code tryStmt} and not inside a nested try statement within that finally block.
     * Nested throws are suppressed by the nested try themselves, so they are not reported.
     */
    private static boolean isDirectlyInFinally(ThrowStmt throwStmt, TryStmt tryStmt) {
        Node current = throwStmt.getParentNode().orElse(null);
        while (current != null) {
            if (current instanceof TryStmt ancestor) {
                return ancestor.equals(tryStmt);
            }
            current = current.getParentNode().orElse(null);
        }
        return false;
    }

    private static boolean belongsToMethod(Node node, MethodDeclaration method) {
        Node current = node.getParentNode().orElse(null);
        while (current != null) {
            if (current instanceof MethodDeclaration ancestor) return method.equals(ancestor);
            current = current.getParentNode().orElse(null);
        }
        return false;
    }

    /** First source line of a node, as text, for synthetic marker attributes. */
    private static String lineOf(Node node) {
        return Integer.toString(node.getBegin().map(position -> position.line).orElse(1));
    }

    private static boolean hasMethodAncestor(Node node) {
        Node current = node.getParentNode().orElse(null);
        while (current != null) {
            if (current instanceof MethodDeclaration) return true;
            current = current.getParentNode().orElse(null);
        }
        return false;
    }

    private static MethodVisibility visibility(MethodDeclaration method) {
        if (method.isPrivate()) return MethodVisibility.PRIVATE;
        if (method.isProtected()) return MethodVisibility.PROTECTED;
        if (method.isPublic()) return MethodVisibility.PUBLIC;
        return MethodVisibility.PACKAGE_PRIVATE;
    }

    private static Set<String> typeAnnotationNames(List<AnnotationDescriptor> typeAnnotations) {
        var names = new TreeSet<String>();
        typeAnnotations.forEach(annotation -> names.add(annotation.name()));
        return Collections.unmodifiableSet(names);
    }

    /**
     * Collects the advice declared by {@code @Aspect} classes. Advice is instrumentation that no
     * call site mentions, so surfacing the declarations is the only way a reader can know it exists.
     */
    private static List<AspectAdvice> collectAspects(MappedProject project) {
        var advice = new ArrayList<AspectAdvice>();
        for (var raw : project.rawMethods().values()) {
            List<AnnotationDescriptor> effectiveType = effectiveTypeAnnotations(raw, project);
            Set<String> typeAnnotations = typeAnnotationNames(effectiveType);
            if (!typeAnnotations.contains("Aspect")) continue;
            boolean springManagedAspect = typeAnnotations.stream()
                    .anyMatch(name -> SPRING_STEREOTYPES.contains(name) && !"Aspect".equals(name));
            for (var annotation : effectiveMethodAnnotations(raw, project)) {
                AdviceKind.fromAnnotation(annotation.name()).ifPresent(kind -> advice.add(new AspectAdvice(
                        raw.id().declaringType(), raw.id().name(), kind,
                        firstAttribute(annotation, "value", "pointcut").orElse(""),
                        raw.location(), springManagedAspect)));
            }
        }
        advice.sort(Comparator.comparing(AspectAdvice::id).thenComparing(item -> item.kind().name()));
        return List.copyOf(advice);
    }

    /** Types returned by a {@code @Bean} factory method, which registers them without a stereotype. */
    private static Set<String> beanFactoryTypes(MappedProject project) {
        var types = new TreeSet<String>();
        for (var raw : project.rawMethods().values()) {
            if (annotation(effectiveMethodAnnotations(raw, project), "Bean").isEmpty()) continue;
            types.add(simpleName(raw.returnType()));
        }
        return Collections.unmodifiableSet(types);
    }

    private static ProxyProfile proxyProfile(
            RawMethod raw,
            TypeInfo declaringType,
            ProxyContext context,
            List<AnnotationDescriptor> effectiveTypeAnnotations,
            List<AnnotationDescriptor> effectiveMethodAnnotations
    ) {
        List<AspectAdvice> aspects = context.aspects();
        Set<String> beanFactoryTypes = context.beanFactoryTypes();
        var annotationNames = new TreeSet<String>();
        effectiveMethodAnnotations.forEach(annotation -> annotationNames.add(annotation.name()));
        Set<String> typeAnnotations = typeAnnotationNames(effectiveTypeAnnotations);
        annotationNames.addAll(typeAnnotations);

        // On a JPA entity, embeddable or mapped superclass, @Cacheable is the second-level cache marker, not Spring's.
        boolean jpaClass = typeAnnotations.contains("Entity") || typeAnnotations.contains("Embeddable")
                || typeAnnotations.contains("MappedSuperclass");
        java.util.function.Predicate<String> proxied =
                name -> PROXIED_ANNOTATIONS.contains(name) && !(jpaClass && "Cacheable".equals(name));
        var proxiedAnnotations = new TreeSet<String>();
        annotationNames.stream().filter(proxied).forEach(proxiedAnnotations::add);

        var declaredAnnotations = new TreeSet<String>();
        effectiveMethodAnnotations.stream().map(AnnotationDescriptor::name).filter(proxied)
                .forEach(declaredAnnotations::add);

        var target = new AspectPointcutMatcher.Target(
                raw.id().declaringType(), raw.id().name(), Collections.unmodifiableSet(annotationNames));
        var matchingAdvice = new ArrayList<String>();
        for (var candidate : aspects) {
            if (candidate.aspectType().equals(raw.id().declaringType())) continue;
            if (AspectPointcutMatcher.matches(candidate.pointcut(), target)) {
                matchingAdvice.add(candidate.displayName());
            }
        }

        boolean springManaged = effectiveTypeAnnotations.stream().map(AnnotationDescriptor::name)
                .anyMatch(SPRING_STEREOTYPES::contains);
        boolean finalType = declaringType != null && declaringType.finalType();
        boolean beanFactoryCandidate = beanFactoryTypes.contains(simpleName(raw.id().declaringType()));
        return new ProxyProfile(raw.visibility(), raw.staticMethod(), raw.finalMethod(), finalType,
                springManaged, beanFactoryCandidate, proxiedAnnotations, List.copyOf(matchingAdvice),
                declaredAnnotations);
    }

    private static Map<MethodId, MethodModel> resolveLocalCalls(
            MappedProject project, List<AspectAdvice> aspects, ProjectLayout layout) {
        Set<String> beanFactoryTypes = beanFactoryTypes(project);
        var proxyContext = new ProxyContext(aspects, beanFactoryTypes);
        var byQualifiedTypeAndName = new HashMap<String, List<RawMethod>>();
        var bySimpleTypeAndName = new HashMap<String, List<RawMethod>>();
        for (var method : project.rawMethods().values()) {
            MethodId id = method.id();
            byQualifiedTypeAndName.computeIfAbsent(id.declaringType() + '#' + id.name(), ignored -> new ArrayList<>())
                    .add(method);
            bySimpleTypeAndName.computeIfAbsent(simpleName(id.declaringType()) + '#' + id.name(), ignored -> new ArrayList<>())
                    .add(method);
        }
        byQualifiedTypeAndName.values().forEach(list ->
                list.sort(Comparator.comparing(method -> method.id().displayName())));
        bySimpleTypeAndName.values().forEach(list ->
                list.sort(Comparator.comparing(method -> method.id().displayName())));

        var typesBySimpleName = new HashMap<String, List<TypeInfo>>();
        project.types().values().forEach(type -> typesBySimpleName
                .computeIfAbsent(type.simpleName(), ignored -> new ArrayList<>()).add(type));
        typesBySimpleName.values().forEach(list -> list.sort(Comparator.comparing(TypeInfo::qualifiedName)));
        var implementationsBySuperType = new HashMap<String, List<TypeInfo>>();
        for (var type : project.types().values()) {
            if (type.interfaceType()) continue;
            for (String superType : allSuperTypes(type, project.types(), typesBySimpleName)) {
                implementationsBySuperType.computeIfAbsent(simpleName(superType), ignored -> new ArrayList<>())
                        .add(type);
            }
        }
        implementationsBySuperType.values().forEach(list ->
                list.sort(Comparator.comparing(TypeInfo::qualifiedName)));

        boolean producerListenerVisible = project.producerListenerVisible();
        var resolved = new LinkedHashMap<MethodId, MethodModel>(project.rawMethods().size());
        var callIndex = new CallIndex(project.types(), typesBySimpleName, implementationsBySuperType,
                byQualifiedTypeAndName, bySimpleTypeAndName);
        boolean repeatedAcrossModules = project.rawMethods().keySet().stream()
                .anyMatch(id -> !id.module().isEmpty());
        var indexByModule = new HashMap<String, CallIndex>();
        for (var raw : project.rawMethods().values()) {
            CallIndex rawIndex = repeatedAcrossModules
                    ? indexByModule.computeIfAbsent(layout.moduleOf(raw.location().file()),
                            module -> callIndex.restrictedTo(module, layout))
                    : callIndex;
            List<AnnotationDescriptor> typeAnnotations = effectiveTypeAnnotations(raw, project);
            List<AnnotationDescriptor> methodAnnotations = effectiveMethodAnnotations(raw, project);
            var effectiveNames = new TreeSet<String>();
            typeAnnotations.forEach(annotation -> effectiveNames.add(annotation.name()));
            methodAnnotations.forEach(annotation -> effectiveNames.add(annotation.name()));
            var calls = new ArrayList<MethodCall>(raw.calls().size());
            for (var call : raw.calls()) {
                Resolution resolution = resolveCall(raw, call, rawIndex);
                calls.add(new MethodCall(call.location(), call.scope(), call.methodName(), call.argumentCount(),
                        resolution.target(), resolution.reason()));
            }
            List<InvocationEvidence> invocations = producerListenerVisible
                    ? raw.invocations().stream()
                        .map(invocation -> invocation.withProducerListenerVisible(true)).toList()
                    : raw.invocations();
            invocations = enrichReceiverTypes(raw, invocations, project.types(), typesBySimpleName);
            TypeInfo declaringTypeInfo = project.types().get(raw.id().declaringType());
            boolean isInterface = declaringTypeInfo != null && declaringTypeInfo.interfaceType();
            resolved.put(raw.id(), new MethodModel(raw.id(), raw.location(), Set.copyOf(effectiveNames), raw.catches(),
                    invocations, raw.metricTags(), raw.metricNames(), calls,
                    proxyProfile(raw, declaringTypeInfo, proxyContext,
                            typeAnnotations, methodAnnotations),
                    annotationAttributes(typeAnnotations, methodAnnotations),
                    new CallableShape(raw.minimumArity(), raw.maximumArity(),
                            raw.varargIndex(), raw.typeParameters()),
                    raw.returnType(), isInterface, raw.throwsInFinally()));
        }
        return Collections.unmodifiableMap(resolved);
    }

    private static List<InvocationEvidence> enrichReceiverTypes(
            RawMethod method,
            List<InvocationEvidence> invocations,
            Map<String, TypeInfo> types,
            Map<String, List<TypeInfo>> typesBySimpleName
    ) {
        return invocations.stream().map(invocation -> {
            if (!invocation.receiverType().isBlank()) return invocation;
            RawCall call = method.calls().stream()
                    .filter(candidate -> candidate.location().equals(invocation.location()))
                    .filter(candidate -> candidate.methodName().equals(invocation.methodName()))
                    .findFirst().orElse(null);
            if (call == null) return invocation;
            String receiver = resolveScopedReceiverType(method, call.scope(), types, typesBySimpleName);
            return receiver.isBlank() ? invocation : invocation.withReceiverType(receiver);
        }).toList();
    }

    /**
     * Flattens the annotation attributes that apply to a method. Type-level declarations are the
     * defaults; a method-level annotation of the same name overrides them, exactly like Spring
     * resolves {@code @Transactional}.
     */
    private static Map<String, Map<String, String>> annotationAttributes(
            List<AnnotationDescriptor> typeAnnotations,
            List<AnnotationDescriptor> methodAnnotations
    ) {
        var attributes = new LinkedHashMap<String, Map<String, String>>();
        for (var annotation : typeAnnotations) {
            if (annotation.attributes().isEmpty()) continue;
            attributes.put(annotation.name(), annotation.attributes());
        }
        for (var annotation : methodAnnotations) {
            // A bare method-level annotation still replaces the type-level one: Spring takes the first
            // @Transactional it finds on the method and never merges in the class's readOnly or timeout.
            if (annotation.attributes().isEmpty()) {
                attributes.remove(annotation.name());
            } else {
                attributes.put(annotation.name(), annotation.attributes());
            }
        }
        return Collections.unmodifiableMap(attributes);
    }

    private static List<AnnotationDescriptor> effectiveTypeAnnotations(
            RawMethod method, MappedProject project) {
        TypeInfo owner = project.types().get(method.id().declaringType());
        if (owner == null) return expandAnnotations(method.typeAnnotations(), project.index());
        var result = new LinkedHashMap<String, AnnotationDescriptor>();
        collectTypeAnnotations(owner, project.index(), result, new LinkedHashSet<>());
        return List.copyOf(result.values());
    }

    private static void collectTypeAnnotations(
            TypeInfo type,
            TypeIndex types,
            Map<String, AnnotationDescriptor> result,
            Set<String> visited
    ) {
        if (!visited.add(type.qualifiedName())) return;
        expandAnnotations(type.declaredAnnotations(), types).forEach(annotation ->
                result.putIfAbsent(annotation.name(), annotation));
        type.superTypes().stream().sorted().forEach(superType -> {
            TypeInfo parent = findType(superType, types);
            if (parent != null) collectTypeAnnotations(parent, types, result, visited);
        });
    }

    private static List<AnnotationDescriptor> effectiveMethodAnnotations(
            RawMethod method, MappedProject project) {
        var result = new LinkedHashMap<String, AnnotationDescriptor>();
        expandAnnotations(method.methodAnnotations(), project.index()).forEach(annotation ->
                result.putIfAbsent(annotation.name(), annotation));
        TypeInfo owner = project.types().get(method.id().declaringType());
        if (owner != null) {
            collectInheritedMethodAnnotations(method, owner, project, result, new LinkedHashSet<>());
        }
        return List.copyOf(result.values());
    }

    private static void collectInheritedMethodAnnotations(
            RawMethod method,
            TypeInfo type,
            MappedProject project,
            Map<String, AnnotationDescriptor> result,
            Set<String> visited
    ) {
        if (!visited.add(type.qualifiedName())) return;
        for (String superType : type.superTypes().stream().sorted().toList()) {
            TypeInfo parent = findType(superType, project.index());
            if (parent == null) continue;
            project.rawMethodsByType().getOrDefault(parent.qualifiedName(), List.of()).stream()
                    .filter(candidate -> sameSignature(method, candidate))
                    .flatMap(candidate -> expandAnnotations(candidate.methodAnnotations(), project.index()).stream())
                    .forEach(annotation -> result.putIfAbsent(annotation.name(), annotation));
            collectInheritedMethodAnnotations(method, parent, project, result, visited);
        }
    }

    private static boolean sameSignature(RawMethod left, RawMethod right) {
        if (!left.id().name().equals(right.id().name())) return false;
        if (left.id().parameterTypes().size() != right.id().parameterTypes().size()) return false;
        for (int index = 0; index < left.id().parameterTypes().size(); index++) {
            if (!simpleName(left.id().parameterTypes().get(index))
                    .equals(simpleName(right.id().parameterTypes().get(index)))) return false;
        }
        return true;
    }

    private static List<AnnotationDescriptor> expandAnnotations(
            List<AnnotationDescriptor> annotations, TypeIndex types) {
        var result = new LinkedHashMap<String, AnnotationDescriptor>();
        collectExpandedAnnotations(annotations, types, result, new LinkedHashSet<>());
        return List.copyOf(result.values());
    }

    private static void collectExpandedAnnotations(
            List<AnnotationDescriptor> annotations,
            TypeIndex types,
            Map<String, AnnotationDescriptor> result,
            Set<String> visited
    ) {
        for (AnnotationDescriptor annotation : annotations) {
            result.putIfAbsent(annotation.name(), annotation);
            TypeInfo annotationType = types.annotationTypeBySimpleName().get(annotation.name());
            if (annotationType != null && visited.add(annotationType.qualifiedName())) {
                collectExpandedAnnotations(annotationType.declaredAnnotations(), types, result, visited);
            }
        }
    }

    private static TypeInfo findType(String typeName, TypeIndex index) {
        TypeInfo exact = index.types().get(baseTypeName(typeName));
        if (exact != null) return exact;
        List<TypeInfo> candidates = index.bySimpleName().getOrDefault(simpleName(typeName), List.of());
        return candidates.size() == 1 ? candidates.get(0) : null;
    }

    /** The lookup tables call resolution consults, bundled so the resolution steps stay readable. */
    private record CallIndex(
            Map<String, TypeInfo> types,
            Map<String, List<TypeInfo>> typesBySimpleName,
            Map<String, List<TypeInfo>> implementationsBySuperType,
            Map<String, List<RawMethod>> byQualifiedTypeAndName,
            Map<String, List<RawMethod>> bySimpleTypeAndName
    ) {
        /** The same lookups as seen from a caller in {@code module}: its own module's methods win over a repeat. */
        CallIndex restrictedTo(String module, ProjectLayout layout) {
            Function<RawMethod, String> moduleOf = method -> layout.moduleOf(method.location().file());
            return new CallIndex(types, typesBySimpleName, implementationsBySuperType,
                    ModuleScope.restrictedTo(byQualifiedTypeAndName, module, moduleOf),
                    ModuleScope.restrictedTo(bySimpleTypeAndName, module, moduleOf));
        }

        List<RawMethod> hierarchy(TypeInfo type, String methodName, boolean skipDeclared) {
            return hierarchyMethods(type, methodName, types, typesBySimpleName, byQualifiedTypeAndName,
                    new LinkedHashSet<>(), skipDeclared);
        }
    }

    private static Resolution resolveCall(RawMethod raw, RawCall call, CallIndex index) {
        String scope = call.scope();
        if (scope.isBlank() || "this".equals(scope)) return resolveOwnCall(raw, call, index);
        if ("super".equals(scope)) return resolveInheritedCall(raw, call, index);

        String declaredType = call.receiverType().isBlank()
                ? resolveScopedReceiverType(raw, scope, index.types(), index.typesBySimpleName())
                : call.receiverType();
        if (!declaredType.isBlank()) return resolveDeclaredReceiver(call, declaredType, index);

        String possibleType = simpleName(scope);
        if (index.typesBySimpleName().containsKey(possibleType)) {
            return choose(index.bySimpleTypeAndName().get(possibleType + '#' + call.methodName()),
                    call, ResolutionReason.DECLARED_RECEIVER);
        }
        return new Resolution(Optional.empty(),
                looksExternal(scope) ? ResolutionReason.EXTERNAL : ResolutionReason.UNRESOLVED);
    }

    /** A call without a receiver: the declaring class first, then what it inherits. */
    private static Resolution resolveOwnCall(RawMethod raw, RawCall call, CallIndex index) {
        Resolution direct = choose(
                index.byQualifiedTypeAndName().get(raw.id().declaringType() + '#' + call.methodName()),
                call, ResolutionReason.SAME_CLASS);
        if (direct.target().isPresent() || direct.reason() == ResolutionReason.AMBIGUOUS) return direct;
        return resolveInheritedCall(raw, call, index);
    }

    private static Resolution resolveInheritedCall(RawMethod raw, RawCall call, CallIndex index) {
        TypeInfo owner = index.types().get(raw.id().declaringType());
        return choose(owner == null ? List.of() : index.hierarchy(owner, call.methodName(), true),
                call, ResolutionReason.DECLARED_RECEIVER);
    }

    /** A call on a receiver whose declared type is known. */
    private static Resolution resolveDeclaredReceiver(RawCall call, String declaredType, CallIndex index) {
        String receiver = simpleName(declaredType);
        List<TypeInfo> receiverTypes = index.typesBySimpleName().getOrDefault(receiver, List.of());
        if (receiverTypes.size() > 1 && !index.types().containsKey(baseTypeName(declaredType))) {
            return new Resolution(Optional.empty(), ResolutionReason.AMBIGUOUS);
        }
        TypeInfo receiverInfo = Optional.ofNullable(index.types().get(baseTypeName(declaredType)))
                .orElseGet(() -> receiverTypes.size() == 1 ? receiverTypes.get(0) : null);
        if (receiverInfo == null) return new Resolution(Optional.empty(), ResolutionReason.EXTERNAL);
        if (!receiverInfo.interfaceType()) return resolveConcreteReceiver(call, receiverInfo, index);
        return resolveInterfaceReceiver(call, receiver, receiverInfo, index);
    }

    private static Resolution resolveConcreteReceiver(RawCall call, TypeInfo receiverInfo, CallIndex index) {
        Resolution direct = choose(
                index.byQualifiedTypeAndName().get(receiverInfo.qualifiedName() + '#' + call.methodName()),
                call, ResolutionReason.DECLARED_RECEIVER);
        if (direct.target().isPresent() || direct.reason() == ResolutionReason.AMBIGUOUS) return direct;
        return choose(index.hierarchy(receiverInfo, call.methodName(), false), call, ResolutionReason.DECLARED_RECEIVER);
    }

    /** An interface receiver resolves through its implementations, or through its own default methods. */
    private static Resolution resolveInterfaceReceiver(
            RawCall call, String receiver, TypeInfo receiverInfo, CallIndex index) {
        var implementationCandidates = new LinkedHashMap<MethodId, RawMethod>();
        for (var type : index.implementationsBySuperType().getOrDefault(receiver, List.of())) {
            index.hierarchy(type, call.methodName(), false).stream()
                    .filter(candidate -> candidate.acceptsArity(call.argumentCount()))
                    .forEach(candidate -> implementationCandidates.putIfAbsent(candidate.id(), candidate));
        }
        if (implementationCandidates.size() == 1) {
            return new Resolution(Optional.of(implementationCandidates.keySet().iterator().next()),
                    ResolutionReason.SINGLE_IMPLEMENTATION);
        }
        if (implementationCandidates.size() > 1) {
            List<RawMethod> typed = bestTypedMatches(List.copyOf(implementationCandidates.values()),
                    call.argumentTypes());
            if (typed.size() == 1) {
                return new Resolution(Optional.of(typed.get(0).id()), ResolutionReason.SINGLE_IMPLEMENTATION);
            }
            return new Resolution(Optional.empty(), ResolutionReason.AMBIGUOUS);
        }
        return choose(index.hierarchy(receiverInfo, call.methodName(), false), call, ResolutionReason.DECLARED_RECEIVER);
    }

    private static Resolution choose(List<RawMethod> candidates, RawCall call, ResolutionReason successReason) {
        if (candidates == null) return new Resolution(Optional.empty(), ResolutionReason.UNRESOLVED);
        List<RawMethod> matches = candidates.stream().filter(RawMethod::executableBody)
                .filter(candidate -> candidate.acceptsArity(call.argumentCount())).toList();
        if (matches.size() == 1) return new Resolution(Optional.of(matches.get(0).id()), successReason);
        if (matches.size() > 1) {
            List<RawMethod> typed = bestTypedMatches(matches, call.argumentTypes());
            if (typed.size() == 1) return new Resolution(Optional.of(typed.get(0).id()), successReason);
            return new Resolution(Optional.empty(), ResolutionReason.AMBIGUOUS);
        }
        return new Resolution(Optional.empty(), ResolutionReason.UNRESOLVED);
    }

    private static List<RawMethod> hierarchyMethods(
            TypeInfo type,
            String methodName,
            Map<String, TypeInfo> types,
            Map<String, List<TypeInfo>> typesBySimpleName,
            Map<String, List<RawMethod>> byTypeAndName,
            Set<String> visited,
            boolean skipDeclared
    ) {
        if (!visited.add(type.qualifiedName())) return List.of();
        if (!skipDeclared) {
            List<RawMethod> declared = byTypeAndName.getOrDefault(
                            type.qualifiedName() + '#' + methodName, List.of()).stream()
                    .filter(RawMethod::executableBody).toList();
            if (!declared.isEmpty()) return declared;
        }
        var inherited = new LinkedHashMap<MethodId, RawMethod>();
        type.superTypes().stream().sorted().forEach(superType -> {
            TypeInfo parent = findType(superType, types, typesBySimpleName);
            if (parent == null) return;
            hierarchyMethods(parent, methodName, types, typesBySimpleName, byTypeAndName,
                    visited, false).forEach(method -> inherited.putIfAbsent(method.id(), method));
        });
        return List.copyOf(inherited.values());
    }

    private static Set<String> allSuperTypes(
            TypeInfo type, Map<String, TypeInfo> types, Map<String, List<TypeInfo>> typesBySimpleName) {
        var result = new TreeSet<String>();
        collectSuperTypes(type, types, typesBySimpleName, result, new LinkedHashSet<>());
        return Collections.unmodifiableSet(result);
    }

    private static void collectSuperTypes(
            TypeInfo type,
            Map<String, TypeInfo> types,
            Map<String, List<TypeInfo>> typesBySimpleName,
            Set<String> result,
            Set<String> visited
    ) {
        if (!visited.add(type.qualifiedName())) return;
        for (String superType : type.superTypes()) {
            result.add(superType);
            TypeInfo parent = findType(superType, types, typesBySimpleName);
            if (parent != null) collectSuperTypes(parent, types, typesBySimpleName, result, visited);
        }
    }

    private static TypeInfo findType(
            String typeName, Map<String, TypeInfo> types, Map<String, List<TypeInfo>> typesBySimpleName) {
        TypeInfo exact = types.get(baseTypeName(typeName));
        if (exact != null) return exact;
        List<TypeInfo> candidates = typesBySimpleName.getOrDefault(simpleName(typeName), List.of());
        return candidates.size() == 1 ? candidates.get(0) : null;
    }

    private static String resolveScopedReceiverType(
            RawMethod caller,
            String scope,
            Map<String, TypeInfo> types,
            Map<String, List<TypeInfo>> typesBySimpleName
    ) {
        if (scope == null || !scope.matches("(?:this\\.)?[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)*")) {
            return "";
        }
        String[] parts = scope.split("\\.");
        int index;
        String currentType;
        if ("this".equals(parts[0])) {
            currentType = caller.id().declaringType();
            index = 1;
        } else {
            currentType = caller.variableTypes().get(parts[0]);
            index = 1;
        }
        if (currentType == null || currentType.isBlank()) return "";
        while (index < parts.length) {
            TypeInfo info = findType(currentType, types, typesBySimpleName);
            if (info == null) return "";
            currentType = info.memberTypes().get(parts[index++]);
            if (currentType == null || currentType.isBlank()) return "";
        }
        return currentType;
    }

    private static List<RawMethod> bestTypedMatches(List<RawMethod> candidates, List<String> argumentTypes) {
        int bestScore = Integer.MIN_VALUE;
        var best = new ArrayList<RawMethod>();
        for (RawMethod candidate : candidates) {
            int score = compatibilityScore(candidate, argumentTypes);
            if (score < 0) continue;
            if (score > bestScore) {
                bestScore = score;
                best.clear();
            }
            if (score == bestScore) best.add(candidate);
        }
        return List.copyOf(best);
    }

    private static int compatibilityScore(RawMethod candidate, List<String> argumentTypes) {
        int score = 0;
        for (int index = 0; index < argumentTypes.size(); index++) {
            String argument = normalizedJvmType(argumentTypes.get(index));
            if (argument.isBlank() || "null".equals(argument)) continue;
            int parameterIndex = candidate.varargIndex() >= 0 && index >= candidate.varargIndex()
                    ? candidate.varargIndex() : index;
            if (parameterIndex >= candidate.id().parameterTypes().size()) return -1;
            String parameter = normalizedJvmType(candidate.id().parameterTypes().get(parameterIndex));
            if (parameter.isBlank() || "Any".equals(parameter) || "Object".equals(parameter)
                    || candidate.typeParameters().contains(parameter)) continue;
            if (parameter.equals(argument)) score += 3;
            else if (isNumericType(parameter) && isNumericType(argument)) score += 1;
            else return -1;
        }
        return score;
    }

    private static boolean isNumericType(String type) {
        return Set.of("Byte", "Short", "Int", "Long", "Float", "Double").contains(type);
    }

    private static String normalizedJvmType(String type) {
        String normalized = simpleName(type).replace("...", "").trim();
        return switch (normalized) {
            case "Integer", "int" -> "Int";
            case "long" -> "Long";
            case "boolean" -> "Boolean";
            case "double" -> "Double";
            case "float" -> "Float";
            case "short" -> "Short";
            case "byte" -> "Byte";
            case "char", "Character" -> "Char";
            default -> normalized;
        };
    }

    private static boolean looksExternal(String scope) {
        if (scope.startsWith("System.") || scope.startsWith("java.")) return true;
        int separator = scope.indexOf('.');
        String root = separator < 0 ? scope : scope.substring(0, separator);
        return !root.isBlank() && Character.isUpperCase(root.charAt(0));
    }

    private static List<Entrypoint> detectEntrypoints(
            MappedProject project,
            Set<EntrypointType> enabledTypes,
            AnalysisPolicy policy
    ) {
        var result = new ArrayList<Entrypoint>();
        for (var method : project.rawMethods().values()) {
            if (!method.executableBody()) continue;
            List<AnnotationDescriptor> typeAnnotations = effectiveTypeAnnotations(method, project);
            List<AnnotationDescriptor> methodAnnotations = effectiveMethodAnnotations(method, project);
            if (enabledTypes.contains(EntrypointType.REST)) {
                detectRestEntrypoint(method, typeAnnotations, methodAnnotations).ifPresent(result::add);
            }
            if (enabledTypes.contains(EntrypointType.KAFKA_LISTENER)) {
                detectKafkaEntrypoint(method, typeAnnotations, methodAnnotations).ifPresent(result::add);
            }
            if (enabledTypes.contains(EntrypointType.REACTIVE_MESSAGE)) {
                annotation(methodAnnotations, "Incoming").ifPresent(annotation -> result.add(new Entrypoint(
                        EntrypointType.REACTIVE_MESSAGE, method.id(), reactiveMessageDisplay(annotation),
                        method.location())));
            }
            if (enabledTypes.contains(EntrypointType.SCHEDULED)) {
                annotation(methodAnnotations, "Scheduled").ifPresent(annotation -> {
                    String schedule = scheduleDisplay(annotation);
                    result.add(new Entrypoint(EntrypointType.SCHEDULED, method.id(), schedule, method.location()));
                });
            }
            addCustomEntrypoints(result, method, methodAnnotations, enabledTypes, policy);
            if (enabledTypes.contains(EntrypointType.PUBLIC_METHOD)) {
                detectPublicMethodEntrypoint(method).ifPresent(result::add);
            }
        }
        result.sort(Comparator.comparing((Entrypoint entrypoint) -> entrypoint.type().name())
                .thenComparing(Entrypoint::displayName)
                .thenComparing(entrypoint -> entrypoint.method().displayName()));
        return List.copyOf(result);
    }

    private static void addCustomEntrypoints(
            List<Entrypoint> result,
            RawMethod method,
            List<AnnotationDescriptor> effectiveMethodAnnotations,
            Set<EntrypointType> enabledTypes,
            AnalysisPolicy policy
    ) {
        Set<String> methodAnnotations = effectiveMethodAnnotations.stream()
                .map(AnnotationDescriptor::name).collect(java.util.stream.Collectors.toSet());
        for (EntrypointType type : enabledTypes) {
            if (result.stream().anyMatch(entrypoint -> entrypoint.type() == type
                    && entrypoint.method().equals(method.id()))) continue;
            policy.customEntrypointAnnotations(type).stream()
                    .filter(methodAnnotations::contains)
                    .findFirst()
                    .ifPresent(annotation -> result.add(new Entrypoint(type, method.id(),
                            "Custom " + type + " @" + annotation, method.location())));
        }
    }

    /**
     * Recognises every syntax-visible Kafka listener shape: a method level {@code @KafkaListener},
     * a class level {@code @KafkaListener} whose payload methods carry {@code @KafkaHandler}, and
     * the topic selectors ({@code topics}, {@code topicPattern}, {@code topicPartitions}).
     */
    private static Optional<Entrypoint> detectKafkaEntrypoint(
            RawMethod method,
            List<AnnotationDescriptor> typeAnnotations,
            List<AnnotationDescriptor> methodAnnotations
    ) {
        Optional<AnnotationDescriptor> methodLevel = annotation(methodAnnotations, "KafkaListener");
        if (methodLevel.isPresent()) {
            return Optional.of(new Entrypoint(EntrypointType.KAFKA_LISTENER, method.id(),
                    kafkaDisplay(methodLevel.orElseThrow()), method.location()));
        }
        boolean classListener = annotation(typeAnnotations, "KafkaListener").isPresent();
        boolean handler = annotation(methodAnnotations, "KafkaHandler").isPresent()
                || annotation(methodAnnotations, "DltHandler").isPresent();
        if (!classListener || !handler) {
            return Optional.empty();
        }
        AnnotationDescriptor typeAnnotation = annotation(typeAnnotations, "KafkaListener").orElseThrow();
        String display = kafkaDisplay(typeAnnotation);
        if (annotation(methodAnnotations, "DltHandler").isPresent()) {
            display = display + " (DLT handler)";
        }
        return Optional.of(new Entrypoint(EntrypointType.KAFKA_LISTENER, method.id(), display, method.location()));
    }

    private static String kafkaDisplay(AnnotationDescriptor annotation) {
        Optional<String> topics = firstAttribute(annotation, "topics", "value");
        if (topics.isPresent()) {
            return "Kafka topic=" + topics.orElseThrow();
        }
        Optional<String> pattern = firstAttribute(annotation, "topicPattern");
        if (pattern.isPresent()) {
            return "Kafka topicPattern=" + pattern.orElseThrow();
        }
        Optional<String> partitions = firstAttribute(annotation, "topicPartitions");
        if (partitions.isPresent()) {
            return "Kafka topicPartitions=" + partitions.orElseThrow();
        }
        return "Kafka topic=unknown";
    }

    /** `@Incoming` names a logical channel; its connector is deliberately not guessed as Kafka. */
    private static String reactiveMessageDisplay(AnnotationDescriptor annotation) {
        return firstAttribute(annotation, "value", "channel")
                .map(channel -> "Reactive message channel=" + channel)
                .orElse("Reactive message channel=unknown");
    }

    private static Optional<Entrypoint> detectRestEntrypoint(
            RawMethod method,
            List<AnnotationDescriptor> typeAnnotations,
            List<AnnotationDescriptor> methodAnnotations
    ) {
        boolean controller = annotation(typeAnnotations, "RestController").isPresent()
                || annotation(typeAnnotations, "Controller").isPresent();
        Optional<AnnotationDescriptor> mapping = methodAnnotations.stream()
                .filter(annotation -> REST_MAPPING_ANNOTATIONS.contains(annotation.name()))
                .findFirst();
        if (controller && mapping.isPresent()) {
            String prefix = annotation(typeAnnotations, "RequestMapping")
                    .flatMap(annotation -> firstAttribute(annotation, "path", "value"))
                    .orElse("");
            String methodPath = firstAttribute(mapping.orElseThrow(), "path", "value").orElse("");
            String path = combinePaths(prefix, methodPath);
            String verb = restVerb(mapping.orElseThrow());
            return Optional.of(new Entrypoint(EntrypointType.REST, method.id(),
                    verb + ' ' + path, method.location()));
        }

        return detectJaxRsRestEntrypoint(method, typeAnnotations, methodAnnotations);
    }

    /**
     * Recognises JAX-RS resources used by Quarkus REST. A resource class must carry {@code @Path}
     * and an exposed method must carry one of the standard HTTP method annotations. A bare
     * {@code @Path} method only contributes a URI segment and is not an entrypoint by itself.
     */
    private static Optional<Entrypoint> detectJaxRsRestEntrypoint(
            RawMethod method,
            List<AnnotationDescriptor> typeAnnotations,
            List<AnnotationDescriptor> methodAnnotations
    ) {
        Optional<AnnotationDescriptor> resourcePath = annotation(typeAnnotations, "Path");
        if (resourcePath.isEmpty()) return Optional.empty();
        Optional<AnnotationDescriptor> httpMethod = methodAnnotations.stream()
                .filter(annotation -> JAX_RS_HTTP_METHOD_ANNOTATIONS.contains(annotation.name()))
                .findFirst();
        if (httpMethod.isEmpty()) return Optional.empty();

        String prefix = firstAttribute(resourcePath.orElseThrow(), "value", "path").orElse("");
        String methodPath = annotation(methodAnnotations, "Path")
                .flatMap(annotation -> firstAttribute(annotation, "value", "path"))
                .orElse("");
        return Optional.of(new Entrypoint(EntrypointType.REST, method.id(),
                httpMethod.orElseThrow().name() + ' ' + combinePaths(prefix, methodPath), method.location()));
    }

    private static String restVerb(AnnotationDescriptor annotation) {
        return switch (annotation.name()) {
            case "GetMapping" -> "GET";
            case "PostMapping" -> "POST";
            case "PutMapping" -> "PUT";
            case "PatchMapping" -> "PATCH";
            case "DeleteMapping" -> "DELETE";
            case "RequestMapping" -> annotation.attributes().getOrDefault("method", "HTTP")
                    .replace("RequestMethod.", "").replace("{", "").replace("}", "")
                    .split(",", 2)[0].trim();
            default -> "HTTP";
        };
    }

    private static String combinePaths(String prefix, String suffix) {
        String left = normalizePath(prefix);
        String right = normalizePath(suffix);
        if ("/".equals(left)) return right;
        if ("/".equals(right)) return left;
        return normalizePath(left + '/' + right.substring(1));
    }

    private static String normalizePath(String path) {
        String value = path == null ? "" : path.trim();
        if (value.isBlank()) return "/";
        if (!value.startsWith("/")) value = '/' + value;
        while (value.length() > 1 && value.endsWith("/")) value = value.substring(0, value.length() - 1);
        return value.replaceAll("/{2,}", "/");
    }

    private static String scheduleDisplay(AnnotationDescriptor annotation) {
        var details = new ArrayList<String>();
        for (String attribute : List.of("cron", "every", "fixedRateString", "fixedRate", "fixedDelayString",
                "fixedDelay", "delay", "delayed", "identity")) {
            String value = annotation.attributes().get(attribute);
            if (value != null && !value.isBlank()) details.add(attribute + '=' + value);
        }
        return details.isEmpty() ? "Scheduled" : "Scheduled " + String.join(", ", details);
    }

    private static Optional<AnnotationDescriptor> annotation(List<AnnotationDescriptor> annotations, String name) {
        return annotations.stream().filter(annotation -> name.equals(annotation.name())).findFirst();
    }

    private static Optional<String> firstAttribute(AnnotationDescriptor annotation, String... names) {
        for (String name : names) {
            String value = annotation.attributes().get(name);
            if (value != null && !value.isBlank()) {
                return Optional.of(value.split(",", 2)[0].trim());
            }
        }
        return Optional.empty();
    }

    private static CatchEvidence catchEvidence(
            Path root,
            Path file,
            CatchClause clause,
            Map<String, String> variableTypes,
            AnalysisPolicy policy
    ) {
        var body = clause.getBody();
        boolean hasLog = body.findAll(MethodCallExpr.class).stream()
                .anyMatch(call -> isLoggerCall(call, variableTypes, policy));
        boolean hasThrow = !body.findAll(ThrowStmt.class).isEmpty();
        List<ReturnStmt> returns = body.findAll(ReturnStmt.class);
        Optional<Expression> returned = returns.stream().findFirst().flatMap(ReturnStmt::getExpression);
        String exceptionVariable = clause.getParameter().getNameAsString();
        // Any use of the exception in the handler (printed, wrapped, passed on) keeps the evidence somewhere.
        boolean preservesCause = body.findAll(NameExpr.class).stream()
                .anyMatch(name -> exceptionVariable.equals(name.getNameAsString()));
        boolean stableFailureCode = returned.stream().anyMatch(JavaParserProjectAnalyzer::containsStableFailureCode);
        // A handler whose variable is called ignore or ignored says in code that dropping it is on purpose.
        boolean suppression = IGNORED_EXCEPTION_NAMES.contains(exceptionVariable)
                || body.getAllContainedComments().stream().map(Comment::getContent)
                .anyMatch(content -> SILENT_CATCH_SUPPRESSION.matcher(content.trim()).find());
        return new CatchEvidence(
                location(root, file, clause),
                clause.getParameter().getTypeAsString(),
                body.getStatements().isEmpty(),
                hasLog,
                hasThrow,
                !returns.isEmpty(),
                returned.map(Node::toString).orElse(""),
                suppression,
                preservesCause,
                stableFailureCode,
                runsOnOtherThread(clause),
                losesCauseOnRethrow(body, exceptionVariable),
                thrownAfterTheHandler(clause, exceptionVariable),
                guardsOnlyRelease(clause)
        );
    }

    private static final Set<String> COLLECTING_METHODS = Set.of(
            "add", "addAll", "addFirst", "addLast", "offer", "put", "set", "accept", "addSuppressed");

    /**
     * True when the handler keeps the exception in a variable and the method throws because of that variable further
     * down: {@code errors.add(e)} in a loop, then {@code if (!errors.isEmpty()) throw new JobException(errors)}.
     */
    private static boolean thrownAfterTheHandler(CatchClause clause, String exceptionVariable) {
        var keepers = new LinkedHashSet<String>();
        for (var call : clause.getBody().findAll(MethodCallExpr.class)) {
            boolean collects = COLLECTING_METHODS.contains(call.getNameAsString()) && call.getArguments().stream()
                    .anyMatch(argument -> isName(argument, exceptionVariable));
            if (collects) call.getScope().filter(NameExpr.class::isInstance).ifPresent(kept -> keepers.add(kept.toString()));
        }
        for (var assignment : clause.getBody().findAll(AssignExpr.class)) {
            if (isName(assignment.getValue(), exceptionVariable) && assignment.getTarget() instanceof NameExpr kept) {
                keepers.add(kept.getNameAsString());
            }
        }
        if (keepers.isEmpty()) return false;
        var lambda = clause.findAncestor(LambdaExpr.class);
        return clause.findAncestor(MethodDeclaration.class).stream()
                .flatMap(method -> method.findAll(ThrowStmt.class).stream())
                .filter(statement -> startsAfter(statement, clause)
                        && statement.findAncestor(LambdaExpr.class).equals(lambda))
                .anyMatch(statement -> mentionsAny(statement, keepers) || statement.findAncestor(IfStmt.class)
                        .filter(guard -> startsAfter(guard, clause) && mentionsAny(guard.getCondition(), keepers))
                        .isPresent());
    }

    private static boolean isName(Expression expression, String name) {
        return expression instanceof NameExpr reference && name.equals(reference.getNameAsString());
    }

    private static boolean mentionsAny(Node node, Set<String> names) {
        return node.findAll(NameExpr.class).stream().anyMatch(name -> names.contains(name.getNameAsString()));
    }

    private static boolean startsAfter(Node node, Node earlier) {
        return node.getBegin().isPresent() && earlier.getEnd().isPresent()
                && node.getBegin().orElseThrow().isAfter(earlier.getEnd().orElseThrow());
    }

    private static final Set<String> RELEASE_METHODS = Set.of("close", "disconnect", "dispose");

    /** True when the protected block only closes a resource: {@code try { transport.close(); } catch (...) { }}. */
    private static boolean guardsOnlyRelease(CatchClause clause) {
        return clause.getParentNode().filter(TryStmt.class::isInstance).map(TryStmt.class::cast)
                .filter(guarded -> guarded.getResources().isEmpty() && !guarded.getTryBlock().getStatements().isEmpty())
                .filter(guarded -> guarded.getTryBlock().getStatements().stream()
                        .allMatch(JavaParserProjectAnalyzer::onlyReleases))
                .isPresent();
    }

    private static boolean onlyReleases(Statement statement) {
        if (statement instanceof IfStmt conditional) {
            return conditional.getElseStmt().isEmpty() && onlyReleases(conditional.getThenStmt());
        }
        if (statement instanceof BlockStmt block) {
            return !block.getStatements().isEmpty()
                    && block.getStatements().stream().allMatch(JavaParserProjectAnalyzer::onlyReleases);
        }
        return statement instanceof ExpressionStmt simple && simple.getExpression() instanceof MethodCallExpr call
                && RELEASE_METHODS.contains(call.getNameAsString());
    }

    private static final Set<String> IGNORED_EXCEPTION_NAMES = Set.of("ignore", "ignored");

    private static final Set<String> UNUSED_EXCEPTION_NAMES = Set.of("ignored", "ignore", "expected", "unused", "_");

    /** Selectors that carry the cause or its stack trace onward when called on the caught exception. */
    private static final Set<String> CAUSE_CARRIERS = Set.of(
            "getCause", "initCause", "addSuppressed", "getSuppressed", "getStackTrace", "setStackTrace",
            "printStackTrace", "fillInStackTrace");

    /**
     * True when the handler throws a newly built exception and the caught one never travels with it: the caught
     * exception is not passed as a bare value anywhere in the handler (as a constructor or method argument, to
     * {@code initCause} or to a logger) and none of its cause-carrying methods is called.
     */
    private static boolean losesCauseOnRethrow(BlockStmt body, String exceptionVariable) {
        if (UNUSED_EXCEPTION_NAMES.contains(exceptionVariable)) return false;
        boolean throwsNewException = body.findAll(ThrowStmt.class).stream()
                .anyMatch(statement -> statement.getExpression() instanceof ObjectCreationExpr);
        if (!throwsNewException) return false;
        boolean carriesException = body.findAll(NameExpr.class).stream()
                .filter(name -> exceptionVariable.equals(name.getNameAsString()))
                .anyMatch(name -> name.getParentNode()
                        .map(parent -> !(parent instanceof MethodCallExpr call && call.getScope()
                                .filter(name::equals).isPresent() && !CAUSE_CARRIERS.contains(call.getNameAsString()))
                                && !(parent instanceof FieldAccessExpr))
                        .orElse(true));
        return !carriesException;
    }

    private static final Set<String> THREAD_HANDOFF_METHODS = Set.of(
            "submit", "execute", "runAsync", "supplyAsync", "schedule", "scheduleAtFixedRate",
            "scheduleWithFixedDelay", "invokeAll", "invokeAny", "thenRunAsync", "thenApplyAsync",
            "thenAcceptAsync", "handleAsync", "whenCompleteAsync", "executeBlocking", "runOnContext");

    /** True when the catch sits in a lambda handed to an executor, so it does not run in the caller's transaction. */
    private static boolean runsOnOtherThread(CatchClause clause) {
        return clause.findAncestor(LambdaExpr.class)
                .flatMap(Node::getParentNode)
                .filter(MethodCallExpr.class::isInstance)
                .map(parent -> THREAD_HANDOFF_METHODS.contains(((MethodCallExpr) parent).getNameAsString()))
                .orElse(false);
    }

    private static boolean isLoggerCall(
            MethodCallExpr call,
            Map<String, String> variableTypes,
            AnalysisPolicy policy
    ) {
        if (!LOGGER_METHODS.contains(call.getNameAsString())) return false;
        String rawScope = scope(call);
        String receiverType = Optional.ofNullable(receiverType(rawScope, variableTypes)).orElse("");
        String hint = (rawScope + ' ' + receiverType).toLowerCase(Locale.ROOT);
        return hint.contains("logger") || hint.matches(".*\\blog\\b.*")
                || policy.isCustomLogger(rawScope, receiverType);
    }

    private static boolean containsStableFailureCode(Expression expression) {
        boolean literal = expression.findAll(StringLiteralExpr.class).stream()
                .map(StringLiteralExpr::asString)
                .anyMatch(value -> STABLE_FAILURE_CODE.matcher(value).matches());
        if (literal) return true;
        return expression.findAll(FieldAccessExpr.class).stream()
                .map(FieldAccessExpr::getNameAsString)
                .anyMatch(value -> STABLE_FAILURE_CODE.matcher(value).matches());
    }

    private static InvocationEvidence invocationEvidence(
            Path root,
            Path file,
            MethodCallExpr call,
            Map<String, String> variableTypes,
            AnalysisPolicy policy,
            boolean symbolResolutionEnabled
    ) {
        String rawScope = scope(call);
        String receiverType = symbolResolutionEnabled ? resolvedReceiverType(call) : "";
        if (receiverType.isBlank()) {
            receiverType = Optional.ofNullable(receiverType(rawScope, variableTypes))
                    .orElseGet(() -> inferReceiverType(rawScope));
        }
        return new InvocationEvidence(
                location(root, file, call),
                rawScope,
                receiverType,
                call.getNameAsString(),
                call.getArguments().stream().map(Node::toString).toList(),
                resultUsage(call),
                false,
                isTryResource(call),
                assignedVariable(call),
                insideFinally(call),
                insideLoop(call),
                isLoggerCall(call, variableTypes, policy),
                argumentTypes(call, variableTypes, symbolResolutionEnabled),
                isExpressionLambdaBody(call)
        ).withAssignedType(assignedType(call, variableTypes));
    }

    /** Declared type of the variable the result goes to; empty for {@code var} and when there is no variable. */
    private static String assignedType(MethodCallExpr call, Map<String, String> variableTypes) {
        String type = variableTypes.getOrDefault(assignedVariable(call).replaceFirst("^this\\.", ""), "");
        return "var".equals(type) ? "" : qualified(type, call);
    }

    /** The type with its package when the imports of the file settle it, otherwise as written. */
    private static String qualified(String type, Node node) {
        if (!type.matches("\\w+")) return type;
        var unit = node.findCompilationUnit().orElse(null);
        if (unit == null) return type;
        boolean wildcard = false;
        for (var declaration : unit.getImports()) {
            if (declaration.isStatic()) continue;
            if (declaration.isAsterisk()) wildcard = true;
            else if (declaration.getName().getIdentifier().equals(type)) return declaration.getNameAsString();
        }
        // Without a wildcard import, an unimported type is in the same package (or in java.lang, or nested)
        return wildcard ? type : unit.getPackageDeclaration().map(name -> name.getNameAsString() + '.').orElse("") + type;
    }

    /** True when the call is the whole body of an expression lambda ({@code x -> call(x)}), whose value is returned. */
    private static boolean isExpressionLambdaBody(MethodCallExpr call) {
        return call.getParentNode()
                .filter(ExpressionStmt.class::isInstance)
                .flatMap(Node::getParentNode)
                .filter(LambdaExpr.class::isInstance)
                .map(LambdaExpr.class::cast)
                .map(lambda -> lambda.getExpressionBody().isPresent())
                .orElse(false);
    }

    /**
     * Maps an {@code ObjectCreationExpr} (e.g., {@code new FixedBackOff(0, 3)}) to a synthetic
     * {@link InvocationEvidence} so that rules can detect constructor-call patterns.
     *
     * <p>Convention: {@code methodName} is the simple class name, {@code scope} and
     * {@code receiverType} are empty. The arguments list mirrors the constructor argument
     * source text, identical to the regular invocation evidence format.</p>
     */
    /**
     * Maps an {@code ObjectCreationExpr} (e.g., {@code new FixedBackOff(0, 3)}) to a synthetic
     * {@link InvocationEvidence} so that rules can detect constructor-call patterns.
     *
     * <p>Convention: {@code methodName} is the simple class name, {@code scope} and
     * {@code receiverType} are empty. The arguments list mirrors the constructor argument
     * source text, identical to the regular invocation evidence format.</p>
     */
    private static InvocationEvidence constructorInvocationEvidence(
            Path root, Path file, ObjectCreationExpr call) {
        String simpleName = call.getType().getNameAsString(); // e.g. "FixedBackOff"
        List<String> args = call.getArguments().stream().map(Node::toString).toList();
        return new InvocationEvidence(
                location(root, file, call),
                "",             // scope — no receiver for constructors
                "",             // receiverType
                simpleName,
                args,
                InvocationResultUsage.IGNORED
        );
    }

    /** Conservative source-only argument types used by the cross-language linker. */
    private static List<String> argumentTypes(
            MethodCallExpr call, Map<String, String> variableTypes, boolean symbolResolutionEnabled) {
        return call.getArguments().stream()
                .map(argument -> argumentType(argument, variableTypes, symbolResolutionEnabled)).toList();
    }

    private static String argumentType(
            Expression expression, Map<String, String> variableTypes, boolean symbolResolutionEnabled) {
        if (symbolResolutionEnabled) {
            try {
                String resolved = expression.calculateResolvedType().describe();
                if (!resolved.isBlank()) return resolved;
            } catch (RuntimeException ignored) {
                // An incomplete explicit classpath retains the deterministic syntax fallback below.
            }
        }
        if (expression.isNameExpr()) {
            return Objects.requireNonNullElse(variableTypes.get(expression.asNameExpr().getNameAsString()), "");
        }
        if (expression.isStringLiteralExpr() || expression.isTextBlockLiteralExpr()) return "String";
        if (expression.isIntegerLiteralExpr()) return "int";
        if (expression.isLongLiteralExpr()) return "long";
        if (expression.isDoubleLiteralExpr()) {
            String value = expression.asDoubleLiteralExpr().getValue();
            return value.endsWith("f") || value.endsWith("F") ? "float" : "double";
        }
        if (expression.isBooleanLiteralExpr()) return "boolean";
        if (expression.isCharLiteralExpr()) return "char";
        if (expression.isNullLiteralExpr()) return "null";
        if (expression.isObjectCreationExpr()) return expression.asObjectCreationExpr().getTypeAsString();
        if (expression.isCastExpr()) return expression.asCastExpr().getTypeAsString();
        return "";
    }

    private static String inferReceiverType(String rawScope) {
        if (rawScope.isBlank()) return "";
        if (rawScope.startsWith("System.")) return rawScope;
        int separator = rawScope.indexOf('.');
        String root = separator < 0 ? rawScope : rawScope.substring(0, separator);
        return !root.isBlank() && Character.isUpperCase(root.charAt(0)) ? root : "";
    }

    /** True when the call initialises a try-with-resources resource, which guarantees closing. */
    private static boolean isTryResource(MethodCallExpr call) {
        Node current = call;
        while (current.getParentNode().isPresent()) {
            Node parent = current.getParentNode().orElseThrow();
            if (parent instanceof com.github.javaparser.ast.stmt.TryStmt tryStmt) {
                for (Expression resource : tryStmt.getResources()) {
                    if (resource == current || resource.isAncestorOf(call)) {
                        return true;
                    }
                }
                return false;
            }
            current = parent;
        }
        return false;
    }

    /** True when the call runs from a {@code finally} block, so the failure path executes it too. */
    private static boolean insideFinally(MethodCallExpr call) {
        Node current = call;
        while (current.getParentNode().isPresent()) {
            Node parent = current.getParentNode().orElseThrow();
            if (parent instanceof com.github.javaparser.ast.stmt.TryStmt tryStmt
                    && tryStmt.getFinallyBlock().map(block -> block.isAncestorOf(call)).orElse(false)) {
                return true;
            }
            current = parent;
        }
        return false;
    }

    /**
     * True when the call runs inside a for/while/do-while body and repeats per iteration. Two calls inside the loop
     * statement do not: the source of a for-each ({@code for (var order : repository.findAll())}), and a call on a
     * path that then leaves the loop ({@code if (duplicate) { name = repository.find(id); throw ...; }}).
     */
    private static boolean insideLoop(MethodCallExpr call) {
        boolean leavesMethod = false;
        boolean breaks = false;
        Node current = call;
        while (current.getParentNode().isPresent()) {
            Node parent = current.getParentNode().orElseThrow();
            if (parent instanceof MethodDeclaration) return false;
            if (repeats(parent, current)) {
                if (!leavesMethod && !breaks) return true;
                breaks = false; // it may still repeat with an outer loop
            } else if (parent instanceof LambdaExpr) {
                leavesMethod = false; // a return in a lambda only leaves the lambda
                breaks = false;
            } else if (parent instanceof SwitchStmt) {
                breaks = false; // the break belonged to the switch
            } else if (parent instanceof TryStmt guarded && !guarded.getCatchClauses().isEmpty()
                    && guarded.getTryBlock() == current) {
                leavesMethod = false; // when it fails, the handler may go on to the next iteration: a retry loop
                breaks = false;
            }
            Statement last = parent instanceof BlockStmt block ? block.getStatements().getLast().orElse(null) : null;
            leavesMethod |= parent instanceof ThrowStmt || parent instanceof ReturnStmt
                    || last instanceof ThrowStmt || last instanceof ReturnStmt;
            breaks |= last instanceof BreakStmt;
            current = parent;
        }
        return false;
    }

    /** True when {@code part} is executed again for every iteration of the loop {@code statement}. */
    private static boolean repeats(Node statement, Node part) {
        if (statement instanceof ForEachStmt loop) return loop.getIterable() != part;
        if (statement instanceof ForStmt loop) return loop.getInitialization().stream().noneMatch(init -> init == part);
        return statement instanceof WhileStmt || statement instanceof DoStmt;
    }

    /** Name of the variable the call result is assigned to, empty when the result is not assigned. */
    private static String assignedVariable(MethodCallExpr call) {
        Node current = call;
        while (current.getParentNode().isPresent()) {
            Node parent = current.getParentNode().orElseThrow();
            if (parent instanceof VariableDeclarator variable
                    && variable.getInitializer().orElse(null) == current) {
                return variable.getNameAsString();
            }
            if (parent instanceof AssignExpr assignment && assignment.getValue() == current) {
                return assignment.getTarget().toString();
            }
            // An argument is consumed by the enclosing call: it is not what the variable receives.
            if ((parent instanceof MethodCallExpr outer && outer.getArguments().contains(current))
                    || (parent instanceof ObjectCreationExpr created && created.getArguments().contains(current))) {
                return "";
            }
            if (parent instanceof Expression) {
                current = parent;
                continue;
            }
            return "";
        }
        return "";
    }

    /**
     * JavaParser wraps the body of an expression lambda and the right side of a {@code case x ->} in an
     * {@code ExpressionStmt}, although their value is used: {@code ok -> ok ? save(it) : Mono.empty()}. When the call
     * itself is the lambda body the value may or may not be used, which {@link #isExpressionLambdaBody} reports.
     */
    private static boolean givesItsValueAway(ExpressionStmt statement, boolean isTheCallItself) {
        Node owner = statement.getParentNode().orElse(null);
        if (owner instanceof LambdaExpr) return !isTheCallItself;
        return owner instanceof SwitchEntry entry && entry.getParentNode().orElse(null) instanceof SwitchExpr;
    }

    private static InvocationResultUsage resultUsage(MethodCallExpr call) {
        Node current = call;
        while (current.getParentNode().isPresent()) {
            Node parent = current.getParentNode().orElseThrow();
            if (parent instanceof ExpressionStmt statement) {
                return givesItsValueAway(statement, current == call)
                        ? InvocationResultUsage.RETURNED : InvocationResultUsage.IGNORED;
            }
            if (parent instanceof ReturnStmt) return InvocationResultUsage.RETURNED;
            if (parent instanceof VariableDeclarator variable && variable.getInitializer().orElse(null) == current) {
                return InvocationResultUsage.ASSIGNED;
            }
            if (parent instanceof AssignExpr assignment && assignment.getValue() == current) {
                return InvocationResultUsage.ASSIGNED;
            }
            if (parent instanceof MethodCallExpr outer) {
                if (outer.getArguments().contains(current)) return InvocationResultUsage.USED_AS_ARGUMENT;
                return OBSERVING_COMPLETION_METHODS.contains(outer.getNameAsString())
                        ? InvocationResultUsage.OBSERVED
                        : InvocationResultUsage.CHAINED;
            }
            if (parent instanceof Expression || parent instanceof ArrayInitializerExpr) {
                current = parent;
                continue;
            }
            break;
        }
        return InvocationResultUsage.UNKNOWN;
    }

    private static MethodId methodId(String declaringType, MethodDeclaration method) {
        return new MethodId(declaringType, method.getNameAsString(),
                method.getParameters().stream().map(parameter -> parameter.getTypeAsString()).toList());
    }

    private static Map<String, String> declaredTypeVariables(TypeDeclaration<?> type) {
        var result = new LinkedHashMap<String, String>();
        for (BodyDeclaration<?> member : type.getMembers()) {
            if (member instanceof FieldDeclaration field) {
                field.getVariables().forEach(variable ->
                        result.put(variable.getNameAsString(), variable.getTypeAsString()));
            }
        }
        if (type instanceof RecordDeclaration record) {
            record.getParameters().forEach(parameter ->
                    result.put(parameter.getNameAsString(), parameter.getTypeAsString()));
        }
        return result;
    }

    private static TypeInfo typeInfo(
            String qualifiedName, TypeDeclaration<?> type, List<AnnotationDescriptor> typeAnnotations) {
        var superTypes = new LinkedHashSet<String>();
        boolean interfaceType = false;
        if (type instanceof ClassOrInterfaceDeclaration declaration) {
            interfaceType = declaration.isInterface();
            declaration.getExtendedTypes().forEach(parent -> superTypes.add(parent.getNameWithScope()));
            declaration.getImplementedTypes().forEach(parent -> superTypes.add(parent.getNameWithScope()));
        } else if (type instanceof EnumDeclaration declaration) {
            declaration.getImplementedTypes().forEach(parent -> superTypes.add(parent.getNameWithScope()));
        } else if (type instanceof RecordDeclaration declaration) {
            declaration.getImplementedTypes().forEach(parent -> superTypes.add(parent.getNameWithScope()));
        }
        boolean finalType = type.getModifiers().stream()
                .anyMatch(modifier -> modifier.getKeyword() == com.github.javaparser.ast.Modifier.Keyword.FINAL);
        return new TypeInfo(qualifiedName, simpleName(qualifiedName), interfaceType, Set.copyOf(superTypes),
                List.copyOf(typeAnnotations), type instanceof AnnotationDeclaration,
                Map.copyOf(declaredTypeVariables(type)), finalType);
    }

    private static String qualifiedTypeName(String packageName, TypeDeclaration<?> type) {
        return type.getFullyQualifiedName().orElseGet(() -> {
            var names = new ArrayList<String>();
            Node current = type;
            while (current instanceof TypeDeclaration<?> declaration) {
                names.add(declaration.getNameAsString());
                current = declaration.getParentNode().orElse(null);
            }
            Collections.reverse(names);
            String localName = String.join(".", names);
            return packageName.isBlank() ? localName : packageName + '.' + localName;
        });
    }

    private static List<AnnotationDescriptor> annotations(NodeList<AnnotationExpr> annotations) {
        var result = new ArrayList<AnnotationDescriptor>(annotations.size());
        for (var annotation : annotations) {
            var attributes = new TreeMap<String, String>();
            if (annotation instanceof SingleMemberAnnotationExpr single) {
                attributes.put("value", annotationValue(single.getMemberValue()));
            } else if (annotation instanceof NormalAnnotationExpr normal) {
                normal.getPairs().forEach(pair ->
                        attributes.put(pair.getNameAsString(), annotationValue(pair.getValue())));
            }
            result.add(new AnnotationDescriptor(annotation.getName().getIdentifier(), attributes));
        }
        return List.copyOf(result);
    }

    private static String annotationValue(Expression expression) {
        if (expression instanceof StringLiteralExpr literal) return literal.asString();
        if (expression instanceof ArrayInitializerExpr array) {
            return array.getValues().stream().map(JavaParserProjectAnalyzer::annotationValue)
                    .reduce((left, right) -> left + ',' + right).orElse("");
        }
        return expression.toString();
    }

    private static String scope(MethodCallExpr call) {
        return call.getScope().map(Node::toString).orElse("");
    }

    private static SourceLocation location(Path root, Path file, Node node) {
        int start = node.getBegin().map(position -> position.line).orElse(1);
        int end = node.getEnd().map(position -> position.line).orElse(start);
        return new SourceLocation(root.relativize(file.toAbsolutePath().normalize()), start, end);
    }

    private static String simpleName(String type) {
        if (type == null || type.isBlank()) return "";
        String baseType = baseTypeName(type);
        int lastDot = baseType.lastIndexOf('.');
        return lastDot >= 0 ? baseType.substring(lastDot + 1) : baseType;
    }

    private static String baseTypeName(String type) {
        String normalized = type == null ? "" : type.trim();
        int generic = normalized.indexOf('<');
        if (generic >= 0) normalized = normalized.substring(0, generic);
        while (normalized.endsWith("[]")) normalized = normalized.substring(0, normalized.length() - 2);
        return normalized;
    }

    private static String receiverType(String scope, Map<String, String> variableTypes) {
        String direct = variableTypes.get(scope);
        if (direct != null) return direct;
        if (scope.startsWith("this.")) {
            String field = scope.substring("this.".length());
            if (!field.contains(".")) return variableTypes.get(field);
        }
        return null;
    }

    private static String resolvedReceiverType(MethodCallExpr call) {
        if (call.getScope().isEmpty()) return "";
        try {
            return call.getScope().orElseThrow().calculateResolvedType().describe();
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    /** Detects a syntax-visible ProducerListener declaration or registration in this compilation unit. */
    private static boolean declaresProducerListener(CompilationUnit unit) {
        boolean registered = unit.findAll(MethodCallExpr.class).stream()
                .map(MethodCallExpr::getNameAsString)
                .anyMatch("setProducerListener"::equals);
        if (registered) return true;
        return unit.findAll(com.github.javaparser.ast.type.ClassOrInterfaceType.class).stream()
                .map(com.github.javaparser.ast.type.ClassOrInterfaceType::getNameAsString)
                .anyMatch("ProducerListener"::equals);
    }

    private static List<MetricTagEvidence> dedupeTags(List<MetricTagEvidence> tags) {
        var unique = new LinkedHashMap<String, MetricTagEvidence>();
        for (var tag : tags) {
            unique.putIfAbsent(tag.location().startLine() + "|" + tag.tagName() + "|" + tag.valueExpression(), tag);
        }
        return List.copyOf(unique.values());
    }

    private static List<MetricNameEvidence> dedupeMeters(List<MetricNameEvidence> meters) {
        var unique = new LinkedHashMap<String, MetricNameEvidence>();
        for (var meter : meters) {
            unique.putIfAbsent(meter.location().startLine() + "|" + meter.meterType()
                    + "|" + meter.nameExpression(), meter);
        }
        return List.copyOf(unique.values());
    }

    /** What stays the same for every method of one source file. */
    private record SourceContext(Path root, Path file, AnalysisPolicy policy, boolean symbolResolutionEnabled) {}

    /** The project-wide facts a proxy profile is computed against. */
    private record ProxyContext(List<AspectAdvice> aspects, Set<String> beanFactoryTypes) {}

    private record MappedUnit(Path file, List<RawMethod> rawMethods, List<TypeInfo> types,
            boolean producerListenerVisible) {}

    private record ParseBatch(List<MappedUnit> units, List<ParseFailure> failures) {}

    private record ParserResources(ParserConfiguration configuration, URLClassLoader classLoader)
            implements AutoCloseable {
        @Override
        public void close() {
            if (classLoader == null) return;
            try {
                classLoader.close();
            } catch (IOException ignored) {
                // diagscope:ignore SILENT_CATCH -- parsing is complete; failing to close a dependency JAR must not discard the analysis
            }
        }
    }

    private record AnnotationDescriptor(String name, Map<String, String> attributes) {
        private AnnotationDescriptor {
            attributes = Collections.unmodifiableMap(new TreeMap<>(attributes));
        }
    }

    private record TypeInfo(
            String qualifiedName,
            String simpleName,
            boolean interfaceType,
            Set<String> superTypes,
            List<AnnotationDescriptor> declaredAnnotations,
            boolean annotationType,
            Map<String, String> memberTypes,
            boolean finalType
    ) {}

    private record RawCall(SourceLocation location, String scope, String receiverType, String methodName,
            int argumentCount, List<String> argumentTypes) {
        private RawCall {
            argumentTypes = List.copyOf(argumentTypes);
        }
    }

    /** Object methods that are not meaningful entrypoints. */
    private static final Set<String> SKIP_PUBLIC_METHOD_NAMES = Set.of(
            "equals", "hashCode", "toString", "compareTo", "clone", "finalize",
            "getClass", "notify", "notifyAll", "wait", "main");

    /**
     * Treats every non-static, non-trivial public method as an entrypoint so that DiagScope
     * can analyze framework-free Java projects (libraries, utilities, plain applications).
     */
    private static Optional<Entrypoint> detectPublicMethodEntrypoint(RawMethod method) {
        if (method.visibility() != MethodVisibility.PUBLIC) return Optional.empty();
        if (method.staticMethod()) return Optional.empty();
        if (!method.executableBody()) return Optional.empty();
        String name = method.id().name();
        if (SKIP_PUBLIC_METHOD_NAMES.contains(name)) return Optional.empty();
        // Skip trivial getters / setters (0–1 params, name starts with get/set/is, ≤ 1 call)
        if (method.invocations().size() <= 1 &&
                (name.startsWith("get") || name.startsWith("set") || name.startsWith("is"))) {
            return Optional.empty();
        }
        String display = method.id().declaringType() + "." + name + "()";
        return Optional.of(new Entrypoint(EntrypointType.PUBLIC_METHOD, method.id(), display, method.location()));
    }

    private record RawMethod(
            MethodId id,
            SourceLocation location,
            List<AnnotationDescriptor> typeAnnotations,
            List<AnnotationDescriptor> methodAnnotations,
            List<CatchEvidence> catches,
            List<InvocationEvidence> invocations,
            List<MetricTagEvidence> metricTags,
            List<MetricNameEvidence> metricNames,
            List<RawCall> calls,
            Map<String, String> variableTypes,
            MethodVisibility visibility,
            boolean staticMethod,
            boolean finalMethod,
            String returnType,
            int minimumArity,
            int maximumArity,
            int varargIndex,
            Set<String> typeParameters,
            boolean executableBody,
            List<SourceLocation> throwsInFinally
    ) {
        private RawMethod {
            throwsInFinally = List.copyOf(throwsInFinally == null ? List.of() : throwsInFinally);
        }

        private RawMethod withId(MethodId other) {
            return new RawMethod(other, location, typeAnnotations, methodAnnotations, catches, invocations, metricTags,
                    metricNames, calls, variableTypes, visibility, staticMethod, finalMethod, returnType,
                    minimumArity, maximumArity, varargIndex, typeParameters, executableBody, throwsInFinally);
        }

        private boolean acceptsArity(int arity) {
            return arity >= minimumArity && arity <= maximumArity;
        }
    }

    private record MappedProject(
            Map<MethodId, RawMethod> rawMethods,
            Map<String, TypeInfo> types,
            List<IdentityConflict> identityConflicts,
            boolean producerListenerVisible,
            TypeIndex index,
            Map<String, List<RawMethod>> rawMethodsByType
    ) {
        MappedProject(Map<MethodId, RawMethod> rawMethods, Map<String, TypeInfo> types,
                      List<IdentityConflict> identityConflicts, boolean producerListenerVisible) {
            this(rawMethods, types, identityConflicts, producerListenerVisible, TypeIndex.of(types),
                    rawMethods.values().stream().collect(Collectors.groupingBy(
                            method -> method.id().declaringType(), LinkedHashMap::new, Collectors.toList())));
        }
    }

    /**
     * Type lookups built once. Resolving a supertype or an annotation by simple name used to scan every type in the
     * project for each call, which made a project of several thousand classes take minutes.
     */
    private record TypeIndex(
            Map<String, TypeInfo> types,
            Map<String, List<TypeInfo>> bySimpleName,
            Map<String, TypeInfo> annotationTypeBySimpleName
    ) {
        static TypeIndex of(Map<String, TypeInfo> types) {
            var bySimpleName = new HashMap<String, List<TypeInfo>>();
            var annotationTypes = new HashMap<String, List<TypeInfo>>();
            for (TypeInfo type : types.values()) {
                bySimpleName.computeIfAbsent(type.simpleName(), ignored -> new ArrayList<>()).add(type);
                if (type.annotationType()) {
                    annotationTypes.computeIfAbsent(type.simpleName(), ignored -> new ArrayList<>()).add(type);
                }
            }
            var unique = new HashMap<String, TypeInfo>();
            annotationTypes.forEach((name, list) -> { if (list.size() == 1) unique.put(name, list.get(0)); });
            return new TypeIndex(types, bySimpleName, unique);
        }
    }

    private record Resolution(Optional<MethodId> target, ResolutionReason reason) {}
}
