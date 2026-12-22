package com.linksnap.linksnap.analytics;

import com.linksnap.linksnap.config.AnalyticsProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

/**
 * Records clicks for the statistics, off the request thread.
 *
 * <p>On its own threads it reduces the visit to the stored fields: referrer domain, browser,
 * OS and device type, and the country from the {@link CountryResolver}. The visitor's IP
 * address is only passed to that lookup; it is never stored or logged.
 *
 * <p>A redirect must never wait for, or fail because of, analytics. {@link #record} only
 * puts the click in a bounded in-memory queue and returns; a small pool of its own threads
 * turns it into a {@link ClickEvent} and writes it. If the queue is full (the database is
 * slow or down) the click is dropped, and if writing fails the error is caught: either way
 * the failure is logged, at most once a minute so an outage cannot flood the log, and the
 * redirect is unaffected. The click is still counted in {@code short_urls.click_count},
 * which is updated synchronously.
 *
 * <p>The executor is private to this class rather than a Spring bean, so it cannot replace
 * Spring Boot's application task executor or be shared with other work. On shutdown,
 * queued clicks get a few seconds to be written.
 */
@Component
public class ClickRecorder implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(ClickRecorder.class);

    static final int THREADS = 2;

    static final Duration WARNING_INTERVAL = Duration.ofMinutes(1);

    private static final int SHUTDOWN_GRACE_SECONDS = 10;

    private final ClickEventRepository repository;

    private final CountryResolver countryResolver;

    private final Executor executor;

    private final AtomicLong failuresSinceWarning = new AtomicLong();

    private final AtomicLong nextWarningAtNanos = new AtomicLong(System.nanoTime());

    @Autowired
    public ClickRecorder(ClickEventRepository repository, CountryResolver countryResolver,
                         AnalyticsProperties properties) {
        this(repository, countryResolver, newExecutor(properties.queueCapacity()));
    }

    ClickRecorder(ClickEventRepository repository, CountryResolver countryResolver, Executor executor) {
        this.repository = repository;
        this.countryResolver = countryResolver;
        this.executor = executor;
    }

    /**
     * Queues a click for recording. Never blocks and never throws.
     *
     * @param shortUrlId the link that was visited
     * @param clickedAt  when the redirect was served
     * @param visit      what the request said about the visitor
     */
    public void record(Long shortUrlId, Instant clickedAt, Visit visit) {
        try {
            executor.execute(() -> write(shortUrlId, clickedAt, visit));
        } catch (RuntimeException rejected) {
            reportFailure(rejected);
        }
    }

    private void write(Long shortUrlId, Instant clickedAt, Visit visit) {
        try {
            repository.save(new ClickEvent(
                    shortUrlId,
                    clickedAt,
                    ReferrerDomains.domainOf(visit.referrer()),
                    UserAgentParser.parse(visit.userAgent()),
                    countryOf(visit.clientAddress())));
        } catch (RuntimeException exception) {
            reportFailure(exception);
        }
    }

    /**
     * The visitor's country, or null. A failed lookup only costs the country: the click is
     * still recorded. The address goes no further than the resolver.
     */
    private @Nullable String countryOf(@Nullable String clientAddress) {
        try {
            return countryResolver.countryCode(clientAddress);
        } catch (RuntimeException lookupFailed) {
            log.debug("Country lookup failed: {}", lookupFailed.getClass().getName());
            return null;
        }
    }

    /** Logs a summary at most once per {@link #WARNING_INTERVAL}; the stack trace at debug. */
    private void reportFailure(RuntimeException exception) {
        failuresSinceWarning.incrementAndGet();
        log.debug("Could not record a click", exception);

        long now = System.nanoTime();
        long due = nextWarningAtNanos.get();
        if (now - due >= 0 && nextWarningAtNanos.compareAndSet(due, now + WARNING_INTERVAL.toNanos())) {
            log.warn("Click analytics: {} click(s) could not be recorded since the last warning ({}). "
                            + "Redirects and click counts are unaffected; this is reported at most once a minute.",
                    failuresSinceWarning.getAndSet(0), exception.toString());
        }
    }

    @Override
    public void destroy() throws Exception {
        if (executor instanceof DisposableBean disposable) {
            disposable.destroy();
        }
    }

    private static ThreadPoolTaskExecutor newExecutor(int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(THREADS);
        executor.setMaxPoolSize(THREADS);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("click-recorder-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(SHUTDOWN_GRACE_SECONDS);
        executor.initialize();
        return executor;
    }
}
