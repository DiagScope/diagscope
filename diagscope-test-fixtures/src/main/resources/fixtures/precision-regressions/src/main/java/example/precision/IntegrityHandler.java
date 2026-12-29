package example.precision;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class IntegrityHandler {
    private static final Logger log = LoggerFactory.getLogger(IntegrityHandler.class);

    /** Never returns. */
    public void translate(String id, Exception cause) {
        if (cause.getMessage().contains("external_id")) {
            throw new IllegalArgumentException("Duplicate " + id, cause);
        }
        log.error("Unknown integrity issue for {}", id, cause);
        throw new IllegalStateException("Unknown integrity issue", cause);
    }

    /** Returns when the issue is not known. */
    public void translateKnown(String id, Exception cause) {
        if (cause.getMessage().contains("external_id")) {
            throw new IllegalArgumentException("Duplicate " + id, cause);
        }
    }
}
