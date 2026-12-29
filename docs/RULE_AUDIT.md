# Rule claim audit

Every rule states a claim about how a framework or the JVM behaves ("Spring ignores X", "Y fails silently").
A rule whose claim is wrong is worse than a noisy rule: it teaches people to distrust the tool. This page records the
claims that were checked against the framework's own documentation or source, what was found, and where to look.
When a rule's claim is changed, add the check here.

Method: read the reference text or the source of the exact class that implements the behaviour (the sources are
the `main` branch of each project's GitHub repository). A blog post or a forum answer is not evidence.

Each rule carries a basis, shown by `diagscope explain <RULE>` and kept in `RuleSources`: **sourced** (with the
references read), **pattern** (the harm follows from the language or the JDK, no framework claim) or **unverified**
(default for any rule nobody has checked). `RuleSourcesContractTest` fails when any rule in the catalog is unverified, so a new rule
cannot ship without declaring where its claim comes from.

## Corrected or removed

| Rule | Claim made | What the source says | Result |
| --- | --- | --- | --- |
| `CLOCK_DEPENDENCY_NOT_INJECTED` | `now(ZoneId)` is "externally controlled" and skipped | `LocalDateTime.now(ZoneId)` is `now(Clock.system(zone))`: the system clock again. The catalog already said it was flagged; the code skipped it | Code fixed (1.1.0) |
| `HTTP_CLIENT_CREATED_PER_REQUEST` | Every HTTP client allocates a thread pool and connection pool | True for `OkHttpClient` (its Javadoc: "performs best when you create a single instance and reuse it"). `new RestTemplate()` uses `SimpleClientHttpRequestFactory` over `HttpURLConnection`, no pool of its own; a default `WebClient` uses Reactor Netty's global `HttpResources` | Narrowed to OkHttp (1.1.0). On the corpus the two removed findings were WebClient |
| `MASS_ASSIGNMENT_RISK` | A controller with `@InitBinder` has restricted the binding | `@InitBinder` configures the `WebDataBinder` that fills command and form objects. A `@RequestBody` is read by `readWithMessageConverters` (Jackson); the binder only validates it | `@RequestBody` no longer exempted by an `@InitBinder` (1.1.0) |
| `APPLICATION_CONTEXT_LOCATOR` | Spring cannot detect circular dependencies at startup; scoped beans misbehave | Neither is in `BeanFactory`'s Javadoc, which says only that it is "generally better to rely on Dependency Injection". A lookup is also the way out of a circular dependency | Text reduced to the sourced claim; receiver must look like a context; `main` skipped (1.1.0) |
| `OUTBOX_PATTERN_MISSING` | An `AFTER_COMMIT` listener "decouples the commit from the send correctly" | `TransactionalEventListener`: the transaction "will have been committed already". A crash after the commit still loses the event | Text corrected: it narrows the window, only an outbox row closes it. Suppression kept |
| `ENTITY_EXPOSED_IN_REST_RESPONSE` | Jackson serialises every mapped field | Jackson detects public getters by default (`MapperFeature.AUTO_DETECT_GETTERS`) and honours `@JsonIgnore`, which the rule cannot see | Text corrected |
| `AOP_ADVICE_ON_PRIVATE_METHOD` | A private `@Around` method never runs | `AbstractAspectJAdvice` calls `ReflectionUtils.makeAccessible(aspectJAdviceMethod)` before invoking it | Removed |
| `SYNCHRONIZED_ON_SPRING_BEAN` | `synchronized` locks the proxy, not the bean | A proxy delegates to the target, so the target's monitor is taken | Removed |
| `EVENT_LISTENER_ON_PRIVATE_METHOD` | A private listener is silently never called | `ApplicationListenerMethodAdapter` makes it accessible; `AopUtils.selectInvocableMethod` throws `IllegalStateException` at start-up only when the bean is a proxy | Rewritten (2.0.0) |
| `TRANSACTIONAL_ON_INTERFACE` | CGLIB ignores `@Transactional` on interface methods | Spring reference: "does work for interface-based and target-class proxies as of 5.0"; still ignored in AspectJ mode | INFO/LOW (2.0.0) |
| `VIRTUAL_THREAD_WITH_SYNCHRONIZED` | `synchronized` pins the carrier | JEP 491 (JDK 24) removed monitor pinning | INFO/MEDIUM (2.0.0) |
| `COROUTINE_EXCEPTION_NOT_HANDLED`, `FLOW_EXCEPTION_NOT_CAUGHT` | Failure is silently lost | kotlinx.coroutines passes it to the thread's uncaught exception handler (stderr) | WARNING, text corrected |
| `TRANSACTION_ISOLATION_DANGEROUS` | READ_COMMITTED is the database default; READ_UNCOMMITTED is always a dirty read | PostgreSQL treats READ_UNCOMMITTED as READ_COMMITTED; Oracle has no READ_UNCOMMITTED | WARNING, text corrected |
| `CORS_WILDCARD_ORIGIN` | A wildcard origin enables CSRF with cookies | `@CrossOrigin.allowCredentials` is unset by default (`CrossOrigin.java`), so no credentials are sent; Spring rejects `*` with credentials | INFO (2.0.0) |
| `KAFKA_LISTENER_MANUAL_ACK_WRONG_MODE` | Without a manual ack mode `acknowledge()` is ignored | `KafkaMessageListenerContainer` passes `null` unless `isAnyManualAck`, so the call throws `NullPointerException` | Text corrected |
| `KAFKA_SEND_RESULT_IGNORED` | A send failure is never observed | `KafkaTemplate` defaults to a `LoggingProducerListener` | Text corrected |
| `KAFKA_DEAD_LETTER_NOT_CONFIGURED` | A failed record is silently discarded | The default error handler logs it at ERROR and skips it | INFO, text corrected |
| `TRANSACTIONAL_ASYNC_COMBINATION` | The worker thread has no transaction | `AsyncAnnotationBeanPostProcessor` sets `beforeExistingAdvisors(true)`: the async advice is outermost, the transaction starts on the worker thread | INFO, text corrected |
| `TRANSACTIONAL_EVENT_LISTENER_MISSING_PHASE` | The session is closed, so lazy loading fails | `TransactionPhase` Javadoc: in AFTER_COMMIT "interactions with the underlying transactional resource will not be committed" | INFO, text rewritten (2.0.0) |
| `TRANSACTIONAL_ON_REST_CONTROLLER` | The connection is held through serialization | The transaction commits when the controller method returns, before message conversion | INFO (2.0.0) |
| `SCHEDULED_NON_VOID_RETURN` | A non-void return is a bug | Spring documents that the value is ignored; since 6.1 a reactive return is subscribed to (`ScheduledAnnotationReactiveSupport`) | INFO, reactive types skipped |
| `SCHEDULED_EXCEPTION_NOT_HANDLED` | Future runs stop | The scheduler logs and runs the task again | INFO (2.0.0) |
| `ASYNC_DEFAULT_EXECUTOR` | `@Async` always uses a thread-per-call executor | Spring Boot supplies a pooled executor | LOW confidence |
| `FEIGN_CLIENT_NO_FALLBACK` | A fallback improves resilience | Spring Cloud OpenFeign docs: a fallback is only used with `spring.cloud.openfeign.circuitbreaker.enabled=true` | INFO, text corrected |
| `JDBC_TEMPLATE_CONNECTION_ESCAPE` | `DataSourceUtils.getConnection` escapes the transaction | It is the transaction-aware way to obtain a connection | No longer reported |
| `OBJECT_MAPPER_CREATED_PER_REQUEST` | The constructor scans the classpath | It does not; the cost is re-warming the serializer caches on each new mapper | Text corrected |
| `MISSING_REQUEST_BODY_VALIDATION` | `@Valid` needs a class-level `@Validated` | `@Valid` on the `@RequestBody` parameter is what triggers validation | Rewritten (2.0.0) |
| `MISSING_TRANSACTION_ANNOTATION` | One repository call needs a transaction | Spring Data repository methods are transactional on their own | Rewritten (1.1.0) |

| `SEQUENTIAL_FUTURE_JOIN_IN_LOOP` | Joining futures in a loop makes the total the sum of the tasks | Only true when each task is started and joined in the same iteration. Starting all futures first and joining in a second loop (the standard idiom, and the old fixture's "trigger") takes the longest task | Rewritten (2.0.0) |
| `BULK_OPERATION_IN_LOOP`, `JPA_BATCH_LOOP_WITHOUT_FLUSH_CLEAR` | `saveAll()` batches the writes | `SimpleJpaRepository.saveAll` and `deleteAllById` still run one statement per entity; batching needs `hibernate.jdbc.batch_size` | Text corrected |
| `STREAM_IO_NOT_CLOSED` | `BufferedReader.lines()` needs closing | The reader owns the file handle, not the stream | Only `Files.list/walk/lines/find` reported (1.1.0) |
| `THREAD_LOCAL_LEAK` vs `THREAD_LOCAL_NOT_REMOVED` | Two rules, one problem | Same detection, reported twice on the same call | `THREAD_LOCAL_LEAK` removed; `THREAD_LOCAL_NOT_REMOVED` accepts a `remove()` anywhere in the class (interceptor `preHandle`/`afterCompletion`) and is WARNING (1.1.0) |
| `CANCELLATION_EXCEPTION_SWALLOWED` | The coroutine keeps running after cancellation | The next suspension point throws again; the harm is code after the catch and retry loops that spin | Text corrected |
| `REFLECTIVE_ACCESS_IN_PRODUCTION` | `setAccessible` fails on Java 17+ | Only for members of JDK-internal packages | Text corrected |
| `REGEX_COMPILED_IN_LOOP` | Builds an NFA/DFA | `java.util.regex` compiles to a node graph and matches by backtracking | Text corrected |
| `TIMER_TASK_EXCEPTION_KILLS_TIMER` | The failure is not logged | The thread's default uncaught exception handler prints it to stderr | Text corrected |
| `KAFKA_CONSUMER_GROUP_HARDCODED` | A staging consumer joins the production group | Only when the environments share a cluster | Text corrected |
| `METRIC_CREATED_IN_LOOP` | Each lookup multiplies time series | Re-resolving the same name and tags returns the existing meter; series multiply only when tags differ | Text corrected |
| `TRANSACTION_WITH_HTTP_CALL` | The database connection is held for the whole HTTP roundtrip | `DataSourceTransactionManager.doBegin` takes the connection at the start. `HibernateJpaDialect` prepares it at the start only for a read-only transaction or an explicit isolation level, and Hibernate's resource-local default is delayed acquisition (`DELAYED_ACQUISITION_AND_RELEASE_AFTER_TRANSACTION`), so under JPA a call before the first statement holds the transaction but no connection yet | Text and limits corrected |
| `PROPAGATION_SUPPORTS_WRITE_RISK` | Each write commits immediately in auto-commit mode | True for JDBC. A Spring Data call runs in its own transaction (its methods are `@Transactional`), and `persist`/`merge`/`remove` on the shared `EntityManager` throw `TransactionRequiredException` outside a transaction (`SharedEntityManagerCreator`) | Text corrected |
| `MISSING_BULKHEAD_ON_HTTP_CLIENT` | A slow downstream holds a request thread per in-flight call | True for a blocking client (`RestTemplate`, `RestClient`, `HttpClient.send`). A `WebClient` call or `HttpClient.sendAsync` returns before the response arrives and holds no thread unless the method then waits (`block`, `join`, `get`) | Non-blocking calls reported only when the method waits; `java.net.http.HttpClient` was already matched, and the limits said it was not |
| `KAFKA_RETRY_WITHOUT_BACKOFF` | A zero-delay `FixedBackOff` causes hundreds of attempts per second | `FixedBackOff(interval, maxAttempts)` redelivers each failing record at most `maxAttempts` times. Spring Kafka's own `DefaultErrorHandler()` default is `FixedBackOff(0, 9)` (`SeekUtils.DEFAULT_BACK_OFF`), which the rule does not report | Text corrected, limit added |
| `RETRY_ON_ALL_EXCEPTIONS` | Applies to Spring Retry `@Retryable` and to MicroProfile `@Retry` | Only `@Retryable` is detected. MicroProfile's `@Retry` does retry everything by default (`retryOn() default {Exception.class}`), but the simple name `Retry` is also Resilience4j's annotation and the rule matches by simple name | Applicability corrected to Spring Retry; the recommendation now suggests `retryFor`, since `include` is deprecated in spring-retry |
| `TRANSACTIONAL_ON_FINAL_METHOD` | A final method with `@Transactional` is never advised | Spring (CGLIB): true. A Jakarta `@Transactional` in Quarkus is a CDI interceptor binding, and the Quarkus CDI reference says `quarkus.arc.transform-unproxyable-classes` (default `true`) lets CDI "handle 'final' classes and methods", as in Kotlin | Jakarta `@Transactional` no longer reported |
| `DELETE_ALL_WITHOUT_ID` | `deleteAll()` loads every entity and deletes one by one | Spring Data's `SimpleJpaRepository`: true. Panache's `PanacheRepositoryBase.deleteAll()`: "uses a bulk delete query" | CDI beans (Quarkus, Jakarta EE) no longer reported |
| `CIRCUIT_BREAKER_WITHOUT_FALLBACK`, `BULKHEAD_WITHOUT_FALLBACK`, `RATE_LIMITER_WITHOUT_FALLBACK` | A `@CircuitBreaker` or `@Bulkhead` without `fallbackMethod` | Resilience4j's annotations all declare a required `name()` and a `fallbackMethod`. MicroProfile's `@CircuitBreaker` and `@Bulkhead` have neither; their fallback is a separate `@Fallback` | Reported only for an annotation that has a `name` |
| `SPAN_NOT_CLOSED` | A started span is never ended | A span returned from the method (a helper that builds and starts it) is ended by the caller | Returned or passed-on spans skipped |
| `SCHEDULED_FIXED_RATE_TOO_AGGRESSIVE` | Slow runs queue up indefinitely; under a thread pool concurrent runs contend | `ScheduledExecutorService.scheduleAtFixedRate`: "subsequent executions may start late, but will not concurrently execute". `ThreadPoolTaskScheduler` delegates to it. A late run delays the next, which then catch up back to back | Text corrected |
| `UNGUARDED_THREAD_CREATION` | New threads exhaust the file-descriptor limit | "unable to create native thread" is the operating system's thread limit, not file descriptors | Text corrected |
| `BLOCKING_CALL_ON_COMMON_POOL`, `COMPLETABLE_FUTURE_IN_REACTIVE_CONTEXT` | `supplyAsync` without an executor always uses the common pool, which has about one thread per core | `CompletableFuture.defaultExecutor`: the common pool "if it supports more than one parallel thread, or else an Executor using one thread per async task"; `ForkJoinPool` suggests a parallelism of one less than the cores | Text corrected: one thread fewer than the processors, and no pool sharing for async stages when it has a single thread |
| `AOP_ADVICE_NOT_APPLIED`, `AOP_SELF_INVOCATION` | A private method under a class-level `@Transactional` loses the transaction | The proxy never sees a private method and its callers already run inside the advised method. Found by scanning jhipster-sample-app (24 findings, all of this kind) | Only an annotation or advice on the method itself counts |
| `AOP_ADVICE_NOT_APPLIED` | `@Transactional` cannot be applied to a protected or package-visible method | Spring reference (transaction annotations): "As of 6.0, protected or package-visible methods can also be made transactional for class-based proxies"; CDI interceptors (Quarkus) also advise them. The cache annotations still need public methods | Reported for `@Transactional` only when the method is private or static |

## Checked and kept

Read against the source in a later pass and now listed with their references (`diagscope explain`):
`CAUSE_LOST_ON_RETHROW` (`Throwable`'s Javadoc: a cause is associated through a constructor argument or `initCause`, and
"the detail message associated with `cause` is not automatically incorporated" in the new exception; the rule was added
after that reading and found nothing on the 12-project calibration corpus, so its recall on real code is untested),
`SYSTEM_ENV_IN_BEAN` (`StandardEnvironment` registers `systemProperties` and `systemEnvironment` as property sources, so `Environment` and `@Value` reach both),
`DYNAMIC_METRIC_NAME` (`MeterRegistry` keeps one meter per `Meter.Id`, name plus tags, in its `meterMap`),
`TIMED_ON_PRIVATE_METHOD` (`TimedAspect` is a proxy-based `@Around` on `execution(@Timed * *.*(..))`),
`DELETE_ALL_WITHOUT_ID` (`SimpleJpaRepository.deleteAll` loads `findAll()` and deletes one by one),
`DRIVER_MANAGER_DATASOURCE_USED` (Javadoc: "not an actual connection pool", a new connection on every call),
`MULTIPLE_SCHEDULED_NO_THREAD_POOL` (`ScheduledTaskRegistrar` falls back to `newSingleThreadScheduledExecutor`; Spring
Boot's scheduler pool size defaults to 1, which `spring.task.scheduling.pool.size` can change),
`CONFIGURATION_PROPERTIES_NOT_VALIDATED` (Spring Boot validates only when the class, or its `@Bean` method, is
`@Validated`) and `CACHEABLE_ON_VOID_METHOD` (`ConcurrentMapCacheManager` allows null values by default, so the
`null` of a void method is cached), `TRANSACTIONAL_READONLY_MISSING` (`HibernateJpaDialect` switches the session to
`FlushMode.MANUAL` for a read-only transaction), `ENTITY_MANAGER_CLEAR_IN_TRANSACTION` and
`ENTITY_MANAGER_FIND_DEREFERENCE` (Jakarta Persistence `EntityManager` Javadoc: `clear()` drops unflushed changes,
`find` returns `null` for a missing row), `CACHE_EVICT_WITHOUT_ALL_ENTRIES_ON_VOID` (`SimpleKeyGenerator` returns
`SimpleKey.EMPTY` for no arguments), `CACHE_EVICT_MISSING` (the default `ConcurrentMapCacheManager` cache never evicts)
and `CACHE_NAME_MISMATCH` (a code-shape check, no framework claim).

Kafka and Resilience4j: `CIRCUIT_BREAKER_WITHOUT_FALLBACK`, `BULKHEAD_WITHOUT_FALLBACK` and `RATE_LIMITER_WITHOUT_FALLBACK`
(`FallbackExecutor.execute` returns `primaryFunction.get()` when no fallback is configured, so
`CallNotPermittedException`, `BulkheadFullException` and `RequestNotPermitted` reach the caller; the annotations all
have `fallbackMethod`), `RETRY_ON_ALL_EXCEPTIONS` (spring-retry `@Retryable`: with `include`/`retryFor` and `exclude`
empty, all exceptions are retried; with only `exclude` set, all that are not excluded), `KAFKA_TOPIC_HARDCODED`
(`ContainerProperties.missingTopicsFatal` is `false` by default, so a missing topic does not stop the listener),
`KAFKA_LISTENER_ERROR_NOT_PROPAGATED` (the container's error handler runs only for an exception that leaves the
listener). `KAFKA_CONSUMER_GROUP_HARDCODED` is a statement about Kafka group membership, `RETRY_WITHOUT_DIAGNOSTICS` and
`FALLBACK_HIDES_FAILURE` about observability: no framework behaviour to check. The MicroProfile `@Retry` default (`retryOn = {Exception.class}`) was read in `Retry.java`; it is the reason the
rule's applicability no longer lists it.

`@Async`, `@Scheduled` and Mutiny: `ASYNC_VOID_RETURN` (`AsyncExecutionAspectSupport.handleError` rethrows for a `Future`
return and otherwise calls the `AsyncUncaughtExceptionHandler`, whose default logs at ERROR),
`SCHEDULED_NO_INITIAL_DELAY` (tasks are activated in the `ContextRefreshedEvent` phase; `initialDelay` defaults to -1,
and the scheduler logs a failing run and runs again), `MUTINY_SUBSCRIPTION_FAILURE_UNOBSERVED` (`UniSubscribe.with(onItem)`
passes `Infrastructure::handleDroppedException` as the failure callback; its default handler prints to standard error).
`MUTINY_FAILURE_RECOVERED_SILENTLY`, `UNGUARDED_THREAD_CREATION`, `ASYNC_RESULT_UNOBSERVED` and
`SCHEDULED_TASK_SWALLOWS_FAILURE` state no framework behaviour.

Last batch: `EAGER_COLLECTION_FETCH` (`FetchType.EAGER` is a requirement on the provider and `@OneToMany` is LAZY by
default; the Hibernate user guide: a lookup by id uses an outer join, an entity query needs a secondary select, the
N+1 case), `MDC_CONTEXT_LOST` (`LogbackMDCAdapter` keeps the map in a plain `ThreadLocal`, not an inheritable one),
`HTTP_TIMEOUT_NOT_SET` (`SimpleClientHttpRequestFactory` starts with both timeouts at -1), `OBJECT_MAPPER_CREATED_PER_REQUEST`
(Jackson: mappers are thread-safe once configured), `BCRYPT_CREATED_PER_CALL` (`BCryptPasswordEncoder` holds only final
fields), `HTTP_CLIENT_NO_ERROR_HANDLER` (`DefaultResponseErrorHandler` treats 4xx and 5xx as errors),
`LAZY_BEAN_CIRCULAR_INDICATOR` (`@Lazy` on an injection point injects a lazy-resolution proxy),
`TIMER_STARTED_NOT_STOPPED` (`Timer.Sample.stop(Timer)` is what records), `AOP_ADVICE_NOT_APPLIED` and
`AOP_UNMANAGED_ADVICE_TARGET` (the proxying reference). `N_PLUS_ONE_QUERY_RISK` is a pattern.

`ASYNC_ON_PRIVATE_METHOD`, `CACHEABLE_ON_PRIVATE_METHOD`, `TRANSACTIONAL_ON_FINAL_METHOD` (a CGLIB proxy cannot
intercept private or final methods), `AOP_SELF_INVOCATION`, `BULKHEAD_WITHOUT_FALLBACK` and
`CIRCUIT_BREAKER_WITHOUT_FALLBACK` (the exception reaching the caller is the documented default, now INFO),
`CACHEABLE_ON_VOID_METHOD`, `CONFIGURATION_PROPERTIES_NOT_VALIDATED`, `DELETE_ALL_WITHOUT_ID`,
`DRIVER_MANAGER_DATASOURCE_USED`, `MULTIPLE_SCHEDULED_NO_THREAD_POOL`, `TIMED_ON_PRIVATE_METHOD`,
`RETRY_ON_ALL_EXCEPTIONS`, `VALUE_WITHOUT_DEFAULT` (now INFO: a missing placeholder fails loudly at start-up).

Also read and kept as written: `APPLICATION_CONTEXT_LOCATOR`, `BLOCKING_CALL_ON_COMMON_POOL`,
`CHECK_THEN_ACT_ON_MAP`, `CLOCK_DEPENDENCY_NOT_INJECTED`, `COMPLETABLE_FUTURE_IN_REACTIVE_CONTEXT`,
`COUNT_DOWN_LATCH_NOT_IN_FINALLY`, `EXECUTOR_NOT_SHUTDOWN`, `FUTURE_GET_WITHOUT_TIMEOUT`, `HTTP_TIMEOUT_NOT_SET`,
`OPTIONAL_GET_WITHOUT_CHECK`, `RANDOM_PER_CALL`, `SIMPLE_DATE_FORMAT_PER_CALL`, `SYSTEM_ENV_IN_BEAN`,
`THREAD_SLEEP_IN_FLOW`, `UNBOUNDED_THREAD_POOL`, `VIRTUAL_THREAD_WITH_THREAD_LOCAL`, the Mutiny rules,
`TIMER_STARTED_NOT_STOPPED`, `HTTP_CLIENT_NO_ERROR_HANDLER`, `CACHE_EVICT_WITHOUT_ALL_ENTRIES_ON_VOID`,
`LAZY_BEAN_CIRCULAR_INDICATOR`, `KAFKA_TOPIC_HARDCODED`.

## Marked as pattern without reading the source

Every rule is either sourced or a pattern, and `RuleSourcesContractTest` fails for a rule that is neither. The pattern
group is mostly code shape and style (`GOD_CLASS_DETECTED`, `HIGH_METHOD_COMPLEXITY`, `EXCESSIVE_METHOD_PARAMETERS`,
`FIELD_INJECTION_USED`, the logging and test rules). The eight rules that used to be listed here (`APPLICATION_CONTEXT_LOCATOR`, `SYSTEM_ENV_IN_BEAN`,
`CLOCK_DEPENDENCY_NOT_INJECTED`, `HTTP_CLIENT_CREATED_PER_REQUEST`, `DYNAMIC_METRIC_NAME`, `OUTBOX_PATTERN_MISSING`,
`MASS_ASSIGNMENT_RISK`, `ENTITY_EXPOSED_IN_REST_RESPONSE`) were read against the sources and are now sourced; what the
reading found is in the table above. No rule is currently marked as pattern for lack of a reading.

Read in the last passes and now sourced: `REACTIVE_MESSAGE_ERROR_NOT_PROPAGATED` (SmallRye Reactive Messaging, "Acknowledgment":
the message of a payload-consuming method is acknowledged when the method returns and nacked with the exception when it
throws, and the connector's failure strategy, which fails by default, acts on the nack only),
`VERTX_EXECUTE_BLOCKING_FAILURE_IGNORED` (`ExecuteBlocking` catches the `Throwable` and calls `promise.fail(t)`, with no
logging on that path, so the failure lives only in the future), `AUTOWIRED_REQUIRED_FALSE_UNSAFE` (`AutowiredFieldElement` sets the field only
`if (value != null)`), `VALUE_WITHOUT_DEFAULT` (`PlaceholderParser`: "Could not resolve placeholder"),
`MISSING_RESPONSE_STATUS` (`ServletInvocableHandlerMethod` leaves the status alone when there is no `@ResponseStatus`),
`METRIC_CREATED_IN_LOOP` (`MeterRegistry` returns the meter already in its map for the same id),
`VIRTUAL_THREAD_WITH_THREAD_LOCAL` (`ThreadLocal`: each thread holds its own copy; the claim about millions of virtual
threads comes from JEP 444, which could not be opened).

Also not read: Quarkus-specific behaviour, and the two web pages that could not be
opened from the audit environment (JEP 491, PostgreSQL isolation levels). The rules have no field data for Quarkus or
Vert.x beyond the open-source quickstarts.

## Second calibration round: five larger projects

Five projects that are not tutorials: OpenMRS core (legacy, 930 files), ThingsBoard (5,500 files), Shopizer, macrozheng/mall
and RuoYi, all scanned with the entrypoints REST, Kafka, scheduled, reactive and `PUBLIC_METHOD`. Each ERROR/HIGH rule
(the class the hook gates on) was sampled and the source read.

| Rule | Findings | What the code showed | Change |
| --- | --- | --- | --- |
| `SECRET_IN_STRING_LITERAL` | 41 | All but 3 were exception constructors or validators whose name contains "credential", "password" or "token", given a message | Not a setter; a sentence is not a secret (1.1.0) |
| `JDBC_RESOURCE_NOT_CLOSED` | 48 | 25 were `getConnection()` on Liquibase's `Database`, which owns the connection; 19 were a `ResultSet` read from a statement that is closed or reported elsewhere | 1.2.0 |
| `CACHEABLE_ON_VOID_METHOD` / `_PRIVATE_METHOD` | 238 | `@Cacheable` on an `@Entity` class (JPA), merged onto every method | Entities skipped; AOP rules too |
| `SILENT_CATCH` | 122 | 64 had a variable named `ignore` or `ignored` | Name counts as intent (1.1.0) |
| `TX_ROLLBACK_SUPPRESSED` | 39 | 13 caught a parse or host lookup that crosses no transactional boundary; the rest are real or arguable | Local failures skipped (1.2.0) |
| `INTERRUPTED_EXCEPTION_SWALLOWED` | 30 | Sampled four, all as described | Unchanged |
| `CAUSE_LOST_ON_RETHROW` | 107 | Real cases (a `RestApiException("Error while binding")` with no cause), and validation (`valueOf` to bad request) | `IllegalArgumentException` is LOW |

A user then reported false alarms in `LOCK_NOT_RELEASED` (a lock taken in a try-with-resources, `KeyLock.AutoUnlock`),
which none of the 16 corpus projects exercised, so the corpus had not shown it. Reviewing every other ERROR rule on the
same projects found more: `NATIVE_QUERY_STRING_CONCAT` fired on `executor.execute(() -> a + b)` and on literals joined by `+`;
`SILENT_FAILURE_CONVERSION` fired on yes/no methods; `ASYNC_RESULT_UNOBSERVED` on tasks that catch their own failure. Left
as they were, because the code showed they describe a real defect: `INTERRUPTED_EXCEPTION_SWALLOWED`,
`OBJECT_INPUT_STREAM_RISK`, `DB_RESOURCE_CLOSE_NOT_GUARDED`, `TRANSACTIONAL_NO_ROLLBACK_FOR_EXCEPTION` (a deliberate
`noRollbackFor = Exception.class` with a comment still changes what commits), and the hardcoded passwords in example code.
`SENSITIVE_PAYLOAD_LOGGED` matches names, so a CoAP request `token` is reported like an auth token (arguable, MEDIUM).

Also found: ThingsBoard's scan did not finish in nine minutes because the Java parser scanned every type and method for
each supertype and annotation lookup; it takes 46 seconds now. A parameter with two `@RequestBody` annotations (Spring's
and Swagger's) stopped the whole scan with `duplicate element`, and a rule that throws now no longer stops the scan.

Not reviewed in this round: `SILENT_FAILURE_CONVERSION` (88), `DUPLICATE_DIAGNOSTIC_SIGNAL` (328), `LOG_WITHOUT_THROWABLE`
(276) and the style rules, which are WARNING or INFO and do not gate.

## Third calibration round: projects the rules had never seen

The first two rounds tuned the rules on 16 projects and then measured them on the same 16. This round scanned projects
that no rule had been adjusted for, read the findings an assistant is blocked on (ERROR with HIGH confidence, the default
of the `init-agent` hook), fixed the causes, and took **new** projects for the next measurement. All scans used the
entrypoints of the hook.

| Set | Projects | Blocking findings, 0.1.8 | Blocking findings, 0.1.9 |
| --- | --- | ---: | ---: |
| A | Apollo, Halo, Conductor, Spring Cloud Data Flow, Fineract | 171 | 56 |
| B | Nacos, Genie, litemall, Kill Bill, PiggyMetrics, Zipkin | 184 | 89 |
| C | ShenYu, Microcks, DolphinScheduler | 111 | 34 |
| D | InLong, ReportPortal service-api | 175 | 130 |
| | The 16 projects of the earlier rounds | 234 | 164 |

In 0.1.8 at least 46 of the 171 findings of set A stated something false (27%). Set D was scanned with every fix but the
last four below: the 29 findings outside the exception rules were all read and 11 were false; of the 107 in the exception
rules 40 were read and 3 were false. That estimates about 14% false. The last fixes came from that reading and have **not** been
measured on a fifth set. "False" means that the message is wrong about the code; whether a true finding deserves a change
is a separate question, and for `SILENT_CATCH` and `SILENT_FAILURE_CONVERSION` the answer was often no.

| Rule | What the code showed | Change |
| --- | --- | --- |
| `REACTIVE_RESULT_DISCARDED` | 22 of 23: `x -> ok ? a() : b()` and `case 1 -> a()`. JavaParser wraps both in an expression statement, so a value that is returned looked discarded. In Kotlin the same happened to the last expression of an `if`, `when` or `try` block | Both parsers follow the value out |
| `TX_ROLLBACK_SUPPRESSED` | 140 of Fineract's 169: the handler calls a helper of which every path throws, and the `return` after it is unreachable. Others collect the exceptions and throw at the end, read "no row" as an answer, or run in a read-only transaction | The parsers mark methods that always throw (`AlwaysThrows`) and `ThrowingHelpers` follows the call; `CatchEvidence.propagatesElsewhere`; `NoResultException` "is not automatically marked for rollback" (its Javadoc); `readOnly = true` skipped |
| `AOP_SELF_INVOCATION` | About 143 of 151 `@Transactional` findings: the caller already runs in a transaction. A participating transaction joins the outer scope's characteristics (Spring reference, transaction propagation), so the bypassed proxy would have changed nothing | Skipped unless the callee has other rollback rules or needs its own boundary |
| `JDBC_RESOURCE_NOT_CLOSED` | Any `getConnection()`: Pinecone's `Index`, `HttpURLConnection`, Nacos's own `Connection`. Also a statement that a `PreparedStatementCreator` lambda returns, and a connection stored in a map | The declared type is read, with its import; a returned or stored resource is not a leak of the method. MEDIUM when neither the receiver nor the variable has a visible type |
| `SILENT_CATCH`, `SILENT_FAILURE_CONVERSION` | `NotFoundException` to `null`, a restored interrupt flag, `Mono.error(...)`, `AlreadyExists` on a concurrent insert, a failed `close()` during cleanup | "Not found" and failures returned as values are answers. HIGH only when the exception does not name an expected condition: `catch (Exception e) { return null; }` and `catch (PaymentException e) { }` stay HIGH |
| `LOG_WITHOUT_THROWABLE` | 193 of the removed findings: `log.warn("Channel is closed already")` in a method that has a `catch` somewhere else | Only inside the handler |
| `N_PLUS_ONE_QUERY_RISK`, `STRING_FORMAT_IN_LOOP` | The query that feeds the loop (`for (var o : repository.findAll())`), and calls on a path that then throws, returns or breaks | `insideLoop` means once per iteration |
| `TRANSACTIONAL_EVENT_LISTENER_MISSING_PHASE` | ERROR for `@Async @TransactionalEventListener`, which is what Spring Modulith's `@ApplicationModuleListener` declares | Always INFO; text rewritten |
| `OBJECT_INPUT_STREAM_RISK` | Deep copies that read back the bytes they have just written | Skipped |
| `INTERRUPTED_EXCEPTION_SWALLOWED` | Spring Batch's `JobInterruptedException`; helpers such as `rethrowInterruptedException(e)` | Exact type; helpers recognized by name |
| `SECRET_IN_STRING_LITERAL` | `setPassword("[PROTECTED]")`, `"{noop}"`, `resolveUserCredential("NAME")`, `token_type=bearer`, `"max_tokens"` | Markers, lookups and names about a credential skipped |
| `SPAN_NOT_CLOSED`, `DB_RESOURCE_CLOSE_NOT_GUARDED`, `LOCK_NOT_RELEASED`, `SCHEDULED_TASK_SWALLOWS_FAILURE` | A Log4j appender named `otelAppender`, Brave's `ThreadLocalSpan`, connections kept in fields, a method that only locks, a heartbeat that drops the dead client | Narrowed |

The fingerprint of a finding could also change between two scans of the same code: a method's annotations were kept in a
`Set.copyOf`, which iterates in an order that depends on the JVM run, and `TIMED_ON_PRIVATE_METHOD` and
`SCHEDULED_NO_INITIAL_DELAY` put that order into their evidence. They are sorted in `MethodModel` now.

One finding shows why the rules are worth keeping: after the fix the only `REACTIVE_RESULT_DISCARDED` left at HIGH in set A is
`interval.unsubscribeOn(scheduler);` in Conductor's `JetStreamObservableQueue.stop()`, a statement without any effect.

## What `PUBLIC_METHOD` adds on the calibration corpus (hook noise)

The `init-agent` hook scans with `PUBLIC_METHOD` among the entrypoints, so code no endpoint reaches is checked. Each
project was scanned twice, with and without it, and findings compared by fingerprint (11 projects, 0.1.3 + hook fix).

| Project | Default | + PUBLIC_METHOD | Extra | Extra ERROR |
| --- | ---: | ---: | ---: | ---: |
| spring-petclinic | 11 | 11 | 0 | 0 |
| spring-petclinic-kotlin | 5 | 5 | 0 | 0 |
| spring-petclinic-microservices | 21 | 22 | 1 | 0 |
| tut-spring-boot-kotlin | 1 | 2 | 1 | 0 |
| spring-kotlin-functional | 0 | 1 | 1 | 1 |
| jhipster-sample-app | 78 | 84 | 6 | 0 |
| quarkus-super-heroes | 2 | 9 | 7 | 0 |
| quarkus-quickstarts | 57 | 71 | 14 | 0 |
| spring-cloud-contract-samples | 103 | 126 | 23 | 0 |
| spring-data-examples | 48 | 90 | 42 | 5 |
| vertx-examples | 37 | 275 | 238 | 8 |

No finding is lost. Spring applications gain little; the extra volume is example code that prints to standard output
(213 of the 238 in vertx-examples are `SYSTEM_OUTPUT`).

**The 14 extra ERROR findings, read against the source:** 6 are correct or plausible (`SILENT_CATCH` x3,
`INTERRUPTED_EXCEPTION_SWALLOWED`, `SILENT_FAILURE_CONVERSION` x2) and **8 were false positives**, now fixed:

| Rule | Extra | False positives | Why, and the fix (rule version 1.1.0) |
| --- | ---: | ---: | --- |
| `HTTP_CLIENT_ERROR_DISCARDED` (MEDIUM) | 4 | 4 | Fired on a `Handler.handle(...)`, a Vert.x `termServer.listen()`, a gRPC server `onSuccess` and a Spring functional `filter`: none is an HTTP client call. The rule now needs a `WebClient`, `RestClient`, `RestTemplate`, `HttpClient` or `OkHttpClient` call in the same method. |
| `READONLY_TRANSACTION_WRITE` (HIGH) | 2 | 2 | The method carries its own `@Transactional`, which replaces a class-level `readOnly = true`: Spring returns the method's attribute first and never merges the class's (`AbstractFallbackTransactionAttributeSource.computeTransactionAttribute`, 6.1.14). Both parsers dropped a method annotation with no attributes instead of letting it override. Fixed in the parsers, so every rule reading annotation attributes benefits. |
| `JDBC_RESOURCE_NOT_CLOSED` (HIGH) | 2 | 2 | One was a factory returning the `Connection` it acquires (the caller owns it), the other assigned the connection to a field (it lives as long as the object). The rule skips a method whose return type is a JDBC resource, and the parsers now mark a result assigned to a field or another object's property (`InvocationEvidence.assignedToField`). |

Rescanning the corpus after the fix removes exactly these 8 findings and adds none, in both entrypoint modes. The
extra ERROR findings from `PUBLIC_METHOD` drop from 14 to 6.

Known limits of the fixes: `HTTP_CLIENT_ERROR_DISCARDED` stays silent when the error operator is in a different method
from the HTTP call, or when the client is a local created in the method (the receiver type is unknown).
`JPA_ENTITY_MANAGER_NOT_CLOSED` (1.1.0) has the same "never closed in this method" logic and received the same two
exemptions (a method returning `EntityManager`, and a result assigned to a field) by analogy, with unit tests; it
produced no finding on the corpus, so the fix is not corpus-validated.
