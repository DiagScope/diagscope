package example.precision;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.HttpURLConnection;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.JobInterruptedException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

/**
 * Shapes that open-source projects showed the rules getting wrong. A method called {@code reports...} must produce the
 * finding of its section; one called {@code silent...} must not.
 */
@Service
public class LedgerService {
    private static final Logger log = LoggerFactory.getLogger(LedgerService.class);
    private final EntryRepository entryRepository;
    private final JdbcTemplate jdbcTemplate;
    private final IntegrityHandler integrityHandler;
    private final Map<String, Connection> open;

    LedgerService(EntryRepository entryRepository, JdbcTemplate jdbcTemplate, IntegrityHandler integrityHandler,
            Map<String, Connection> open) {
        this.entryRepository = entryRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.integrityHandler = integrityHandler;
        this.open = open;
    }

    // REACTIVE_RESULT_DISCARDED

    public Mono<String> silentTernaryInLambda(Mono<Boolean> known) {
        return known.flatMap(found -> found ? Mono.just("known") : register());
    }

    public Mono<String> silentSwitchExpression(int kind) {
        return switch (kind) {
            case 1 -> register();
            default -> Mono.empty();
        };
    }

    public void reportsDiscardedPipeline() {
        register();
    }

    Mono<String> register() {
        return Mono.just("new");
    }

    // TX_ROLLBACK_SUPPRESSED

    @Transactional
    public String silentHelperAlwaysThrows(String id) {
        try {
            return entryRepository.save(id);
        } catch (DataIntegrityViolationException e) {
            integrityHandler.translate(id, e);
            return "";
        }
    }

    @Transactional
    public String reportsHelperThatMayReturn(String id) {
        try {
            return entryRepository.save(id);
        } catch (DataIntegrityViolationException e) {
            integrityHandler.translateKnown(id, e);
            return "";
        }
    }

    @Transactional
    public void silentThrownAtTheEnd(List<String> ids) {
        List<Exception> errors = new ArrayList<>();
        for (String id : ids) {
            try {
                entryRepository.save(id);
            } catch (Exception e) {
                errors.add(e);
            }
        }
        if (!errors.isEmpty()) {
            throw new BatchFailedException(errors);
        }
    }

    @Transactional
    public int reportsCollectedAndForgotten(List<String> ids) {
        List<Exception> errors = new ArrayList<>();
        for (String id : ids) {
            try {
                entryRepository.save(id);
            } catch (Exception e) {
                errors.add(e);
            }
        }
        return errors.size();
    }

    @Transactional(readOnly = true)
    public String silentReadOnly(String id) {
        try {
            return entryRepository.findById(id);
        } catch (RuntimeException e) {
            log.warn("No entry {}", id, e);
            return "";
        }
    }

    @Transactional
    public String silentNoRow(String id) {
        try {
            return jdbcTemplate.queryForObject("select name from entry where id = ?", String.class, id);
        } catch (EmptyResultDataAccessException e) {
            return null;
        }
    }

    // AOP_SELF_INVOCATION

    @Transactional
    public void silentJoinsTheCallersTransaction(String id) {
        store(id);
    }

    public void reportsNoTransactionToJoin(String id) {
        store(id);
    }

    @Transactional
    public void reportsOwnRollbackRules(String id) {
        storeStrictly(id);
    }

    @Transactional
    public void store(String id) {
        entryRepository.save(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void storeStrictly(String id) {
        entryRepository.save(id);
    }

    // JDBC_RESOURCE_NOT_CLOSED

    public int silentHttpConnection(String url) throws IOException {
        HttpURLConnection connection = getConnection(url);
        return connection.getResponseCode();
    }

    public int silentStatementCreator(String sql) {
        return jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(sql);
            statement.setString(1, sql);
            return statement;
        });
    }

    public void silentKeptInAMap(String url) throws Exception {
        Connection connection = DriverManager.getConnection(url);
        open.put(url, connection);
    }

    public boolean reportsLeakedConnection(String url) throws Exception {
        Connection connection = DriverManager.getConnection(url);
        return connection.isValid(1);
    }

    private HttpURLConnection getConnection(String url) {
        return null;
    }

    // SILENT_CATCH and SILENT_FAILURE_CONVERSION, at the confidence that blocks an assistant

    public void silentExpectedCondition(String id) {
        try {
            entryRepository.create(id);
        } catch (EntryAlreadyExistsException e) {
            // created by another node
        }
    }

    public void silentCloseDuringCleanup(AutoCloseable handle) {
        try {
            handle.close();
        } catch (Exception e) {
            // nothing left to do
        }
    }

    public void reportsDomainFailureIgnored(String id) {
        try {
            entryRepository.charge(id);
        } catch (PaymentException e) {
            // ignore
        }
    }

    public String silentNotFoundIsAnAnswer(String id) {
        try {
            return entryRepository.load(id);
        } catch (EntryNotFoundException e) {
            return null;
        }
    }

    public boolean silentInterruptRestored() {
        try {
            Thread.sleep(10);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public Mono<String> silentFailureAsValue(String id) {
        try {
            return Mono.just(entryRepository.load(id));
        } catch (RuntimeException e) {
            return Mono.error(new BatchFailedException(List.of()));
        }
    }

    public String reportsAnyFailureBecomesNull(String id) {
        try {
            return entryRepository.load(id);
        } catch (Exception e) {
            return null;
        }
    }

    // LOG_WITHOUT_THROWABLE

    public void silentWarningOutsideTheHandler(AutoCloseable channel) {
        if (channel == null) {
            log.warn("Channel is closed already");
            return;
        }
        try {
            channel.close();
        } catch (Exception e) {
            log.warn("Closing the channel failed", e);
        }
    }

    public void reportsWarningInsideTheHandler(AutoCloseable channel) {
        try {
            channel.close();
        } catch (Exception e) {
            log.warn("Closing the channel failed");
        }
    }

    // N_PLUS_ONE_QUERY_RISK

    public int silentQueryIsTheSourceOfTheLoop() {
        int total = 0;
        for (String entry : entryRepository.findAll()) {
            total += entry.length();
        }
        return total;
    }

    public void silentQueryBeforeLeaving(List<String> ids) {
        for (String id : ids) {
            if (id.isBlank()) {
                String name = entryRepository.findById(id);
                throw new IllegalArgumentException(name);
            }
        }
    }

    public int reportsQueryPerIteration(List<String> ids) {
        int total = 0;
        for (String id : ids) {
            total += entryRepository.findById(id).length();
        }
        return total;
    }

    public String reportsQueryInARetryLoop(String id) {
        while (true) {
            try {
                return entryRepository.findById(id);
            } catch (IllegalStateException e) {
                log.warn("Retrying {}", id, e);
            }
        }
    }

    // INTERRUPTED_EXCEPTION_SWALLOWED

    public void silentOtherInterruptedType(Job job) {
        try {
            job.run();
        } catch (JobInterruptedException e) {
            log.warn("The job was stopped", e);
        }
    }

    public void reportsInterruptLost() {
        try {
            Thread.sleep(10);
        } catch (InterruptedException e) {
            log.warn("Interrupted", e);
        }
    }

    // OBJECT_INPUT_STREAM_RISK

    public Object silentDeepCopy(Object source) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new ObjectOutputStream(bytes).writeObject(source);
        return new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray())).readObject();
    }

    public Object reportsForeignBytes(byte[] body) throws Exception {
        return new ObjectInputStream(new ByteArrayInputStream(body)).readObject();
    }

    // SECRET_IN_STRING_LITERAL

    public void silentNotASecret(UserView view, Credentials credentials) {
        view.setPassword("[PROTECTED]");
        view.setPassword("{noop}");
        credentials.resolveCredential("GOOGLE_CLOUD_PROJECT");
        credentials.add("token_type", "bearer");
    }

    public void reportsHardcodedPassword(UserView view) {
        view.setPassword("s3cr3tValue");
    }
}
