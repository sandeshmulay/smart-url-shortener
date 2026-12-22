package com.linksnap.linksnap.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.linksnap.linksnap.config.AnalyticsProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DataAccessResourceFailureException;

@ExtendWith(OutputCaptureExtension.class)
class ClickRecorderTest {

    private static final Instant CLICKED_AT = Instant.parse("2026-12-01T08:30:00.123456Z");

    private static final Visit VISIT = new Visit(
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 "
                    + "(KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1",
            "https://www.Example.org/private/page?session=abc123",
            "203.0.113.9");

    /** Runs the write on the calling thread, so the test can inspect it straight away. */
    private static final Executor SAME_THREAD = Runnable::run;

    private final ClickEventRepository repository = mock(ClickEventRepository.class);

    @Test
    void storesOnlyTheReducedFieldsOfTheVisit() {
        new ClickRecorder(repository, CountryResolver.NONE, SAME_THREAD).record(42L, CLICKED_AT, VISIT);

        ArgumentCaptor<ClickEvent> saved = ArgumentCaptor.forClass(ClickEvent.class);
        verify(repository).save(saved.capture());
        ClickEvent event = saved.getValue();
        assertThat(event.getShortUrlId()).isEqualTo(42L);
        assertThat(event.getClickedAt()).isEqualTo(CLICKED_AT);
        assertThat(event.getReferrerDomain()).isEqualTo("www.example.org");
        assertThat(event.getBrowser()).isEqualTo("Safari");
        assertThat(event.getOs()).isEqualTo("iOS");
        assertThat(event.getDeviceType()).isEqualTo("Mobile");
        assertThat(event.getCountryCode()).isNull();
    }

    @Test
    void visitWithoutHeadersIsStoredAsDirectAndOther() {
        new ClickRecorder(repository, CountryResolver.NONE, SAME_THREAD).record(7L, CLICKED_AT, new Visit(null, null, null));

        ArgumentCaptor<ClickEvent> saved = ArgumentCaptor.forClass(ClickEvent.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getReferrerDomain()).isNull();
        assertThat(saved.getValue().getBrowser()).isEqualTo("Other");
        assertThat(saved.getValue().getOs()).isEqualTo("Other");
        assertThat(saved.getValue().getDeviceType()).isEqualTo("Other");
    }

    @Test
    void countryIsLookedUpFromTheVisitorsAddress() {
        CountryResolver resolver = mock(CountryResolver.class);
        when(resolver.countryCode("203.0.113.9")).thenReturn("NL");

        new ClickRecorder(repository, resolver, SAME_THREAD).record(42L, CLICKED_AT, VISIT);

        ArgumentCaptor<ClickEvent> saved = ArgumentCaptor.forClass(ClickEvent.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getCountryCode()).isEqualTo("NL");
    }

    @Test
    void countryComesFromARealGeoIpDatabase() throws Exception {
        try (GeoLite2CountryResolver resolver = new GeoLite2CountryResolver(
                TestGeoDatabase.write("GeoLite2-Country", Map.of("203.0.113.0/24", "NL")))) {

            new ClickRecorder(repository, resolver, SAME_THREAD).record(42L, CLICKED_AT, VISIT);
        }

        ArgumentCaptor<ClickEvent> saved = ArgumentCaptor.forClass(ClickEvent.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getCountryCode()).isEqualTo("NL");
    }

    @Test
    void failedCountryLookupStillRecordsTheClick(CapturedOutput output) {
        CountryResolver broken = address -> {
            throw new IllegalStateException("lookup exploded for " + address);
        };

        new ClickRecorder(repository, broken, SAME_THREAD).record(42L, CLICKED_AT, VISIT);

        ArgumentCaptor<ClickEvent> saved = ArgumentCaptor.forClass(ClickEvent.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getCountryCode()).isNull();
        assertThat(saved.getValue().getBrowser()).isEqualTo("Safari");
        assertThat(output).doesNotContain("could not be recorded").doesNotContain("203.0.113.9");
    }

    @Test
    void databaseFailureIsLoggedAndSwallowed(CapturedOutput output) {
        when(repository.save(any())).thenThrow(new DataAccessResourceFailureException("database is down"));
        ClickRecorder recorder = new ClickRecorder(repository, CountryResolver.NONE, SAME_THREAD);

        assertThatNoException().isThrownBy(() -> recorder.record(42L, CLICKED_AT, VISIT));
        assertThat(output).contains("1 click(s) could not be recorded").contains("database is down");
    }

    @Test
    void fullQueueIsLoggedAndSwallowed(CapturedOutput output) {
        Executor rejecting = task -> {
            throw new TaskRejectedException("queue full");
        };
        ClickRecorder recorder = new ClickRecorder(repository, CountryResolver.NONE, rejecting);

        assertThatNoException().isThrownBy(() -> recorder.record(42L, CLICKED_AT, VISIT));
        assertThat(output).contains("could not be recorded").contains("queue full");
        verifyNoInteractions(repository);
    }

    @Test
    void repeatedFailuresAreWarnedAboutOnlyOncePerInterval(CapturedOutput output) {
        when(repository.save(any())).thenThrow(new DataAccessResourceFailureException("database is down"));
        ClickRecorder recorder = new ClickRecorder(repository, CountryResolver.NONE, SAME_THREAD);

        for (int i = 0; i < 100; i++) {
            recorder.record(42L, CLICKED_AT, VISIT);
        }

        assertThat(output.getAll().split("could not be recorded", -1)).hasSize(2);
    }

    @Test
    void failureLogNeverContainsTheVisitorsAddressOrFullReferrer(CapturedOutput output) {
        when(repository.save(any())).thenThrow(new DataAccessResourceFailureException("database is down"));

        new ClickRecorder(repository, CountryResolver.NONE, SAME_THREAD).record(42L, CLICKED_AT, VISIT);

        assertThat(output).contains("could not be recorded")
                .doesNotContain("203.0.113.9")
                .doesNotContain("session=abc123");
    }

    /**
     * The real executor: while the database hangs, every call still returns at once. The
     * two writer threads and the one-place queue hold three clicks; the rest are dropped.
     */
    @Test
    void neverBlocksTheCallerWhileTheDatabaseHangs() throws Exception {
        CountDownLatch databaseHangs = new CountDownLatch(1);
        when(repository.save(any())).thenAnswer(invocation -> {
            databaseHangs.await(10, TimeUnit.SECONDS);
            return invocation.getArgument(0);
        });
        ClickRecorder recorder = new ClickRecorder(repository, CountryResolver.NONE, new AnalyticsProperties(1, null, 90));
        try {
            long start = System.nanoTime();
            for (int i = 0; i < 20; i++) {
                recorder.record(42L, CLICKED_AT, VISIT);
            }
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));

            databaseHangs.countDown();
            verify(repository, timeout(5_000).times(ClickRecorder.THREADS + 1)).save(any());
        } finally {
            databaseHangs.countDown();
            recorder.destroy();
        }
        verify(repository, times(ClickRecorder.THREADS + 1)).save(any());
    }

    @Test
    void queuedClicksAreWrittenOnShutdown() throws Exception {
        CountDownLatch slowDatabase = new CountDownLatch(1);
        when(repository.save(any())).thenAnswer(invocation -> {
            slowDatabase.await(200, TimeUnit.MILLISECONDS);
            return invocation.getArgument(0);
        });
        ClickRecorder recorder = new ClickRecorder(repository, CountryResolver.NONE, new AnalyticsProperties(100, null, 90));
        for (int i = 0; i < 10; i++) {
            recorder.record(42L, CLICKED_AT, VISIT);
        }

        slowDatabase.countDown();
        recorder.destroy();

        verify(repository, times(10)).save(any());
    }
}
