package example.precision

import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import reactor.core.publisher.Mono

/** The Kotlin side of LedgerService: same names, same expectations. */
@Service
open class KotlinLedgerService(private val entryRepository: EntryRepository) {
    private val log = LoggerFactory.getLogger(KotlinLedgerService::class.java)

    open fun silentIfExpressionValue(known: Boolean): Mono<String> {
        val result = if (known) {
            register()
        } else {
            Mono.empty()
        }
        return result
    }

    open fun silentWhenBranchValue(kind: Int): Mono<String> {
        return when (kind) {
            1 -> { register() }
            else -> { Mono.empty() }
        }
    }

    open fun reportsDiscardedPipeline() {
        register()
    }

    open fun register(): Mono<String> = Mono.just("new")

    @Transactional
    open fun silentHelperAlwaysThrows(id: String): String {
        try {
            return entryRepository.save(id)
        } catch (e: DataIntegrityViolationException) {
            translate(id, e)
        }
    }

    private fun translate(id: String, cause: Exception): Nothing {
        log.error("Integrity issue for {}", id, cause)
        throw IllegalStateException("Integrity issue", cause)
    }

    @Transactional
    open fun silentThrownAtTheEnd(ids: List<String>) {
        val errors = mutableListOf<Exception>()
        for (id in ids) {
            try {
                entryRepository.save(id)
            } catch (e: Exception) {
                errors += e
            }
        }
        if (errors.isNotEmpty()) {
            throw BatchFailedException(errors)
        }
    }

    @Transactional
    open fun reportsCollectedAndForgotten(ids: List<String>): Int {
        val errors = mutableListOf<Exception>()
        for (id in ids) {
            try {
                entryRepository.save(id)
            } catch (e: Exception) {
                errors += e
            }
        }
        return errors.size
    }

    open fun silentQueryIsTheSourceOfTheLoop(): Int {
        var total = 0
        for (entry in entryRepository.findAll()) {
            total += entry.length
        }
        return total
    }

    open fun silentQueryBeforeLeaving(ids: List<String>) {
        for (id in ids) {
            if (id.isBlank()) {
                val name = entryRepository.findById(id)
                throw IllegalArgumentException(name)
            }
        }
    }

    open fun reportsQueryPerIteration(ids: List<String>): Int {
        var total = 0
        for (id in ids) {
            total += entryRepository.findById(id).length
        }
        return total
    }

    open fun silentCloseDuringCleanup(handle: AutoCloseable) {
        try {
            handle.close()
        } catch (e: Exception) {
        }
    }

    open fun reportsDomainFailureIgnored(id: String) {
        try {
            entryRepository.charge(id)
        } catch (e: PaymentException) {
        }
    }
}
