package com.linksnap.linksnap.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.linksnap.linksnap.config.AnalyticsProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;

@ExtendWith(OutputCaptureExtension.class)
class ClickEventRetentionTest {

    private static final Instant NOW = Instant.parse("2026-12-22T03:30:00Z");

    private final ClickEventRepository repository = mock(ClickEventRepository.class);

    @Test
    void deletesEventsOlderThanTheRetentionPeriod() {
        when(repository.deleteBatchOlderThan(any(), anyInt())).thenReturn(7);

        long deleted = retention(90).deleteExpiredClickEvents();

        assertThat(deleted).isEqualTo(7);
        verify(repository).deleteBatchOlderThan(Instant.parse("2026-09-23T03:30:00Z"), ClickEventRetention.BATCH_SIZE);
    }

    @Test
    void retentionPeriodIsConfigurable() {
        retention(1).deleteExpiredClickEvents();

        verify(repository).deleteBatchOlderThan(Instant.parse("2026-12-21T03:30:00Z"), ClickEventRetention.BATCH_SIZE);
    }

    @Test
    void keepsDeletingFullBatchesUntilNoneAreLeft() {
        int full = ClickEventRetention.BATCH_SIZE;
        when(repository.deleteBatchOlderThan(any(), anyInt())).thenReturn(full, full, 3);

        assertThat(retention(90).deleteExpiredClickEvents()).isEqualTo(2L * full + 3);
        verify(repository, times(3)).deleteBatchOlderThan(any(), anyInt());
    }

    @Test
    void nothingToDeleteTakesOneQuery(CapturedOutput output) {
        assertThat(retention(90).deleteExpiredClickEvents()).isZero();

        verify(repository, times(1)).deleteBatchOlderThan(any(), anyInt());
        assertThat(output).contains("Click retention cleanup deleted 0 event(s)");
    }

    @Test
    void failureIsLoggedAndLeftForTheNextRun(CapturedOutput output) {
        when(repository.deleteBatchOlderThan(any(), anyInt()))
                .thenReturn(ClickEventRetention.BATCH_SIZE)
                .thenThrow(new DataAccessResourceFailureException("database is down"));

        assertThat(retention(90).deleteExpiredClickEvents()).isZero();
        assertThat(output).contains("Click retention cleanup failed after deleting 10000 event(s)")
                .contains("database is down");
    }

    @Test
    void retentionMustBeAtLeastOneDay() {
        assertThatThrownBy(() -> new AnalyticsProperties(10_000, null, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("app.analytics.retention-days must be at least 1");
    }

    private ClickEventRetention retention(int days) {
        return new ClickEventRetention(repository, new AnalyticsProperties(10_000, null, days),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }
}
