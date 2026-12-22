package com.linksnap.linksnap.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.linksnap.linksnap.analytics.ClickEventRepository;
import com.linksnap.linksnap.analytics.ClickEventRetention;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

/** The retention cleanup is scheduled from {@code app.analytics.retention-cleanup-cron}. */
class SchedulingConfigTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(SchedulingConfig.class)
            .withBean(ClickEventRepository.class, () -> mock(ClickEventRepository.class))
            .withBean(AnalyticsProperties.class, () -> new AnalyticsProperties(10_000, null, 90))
            .withBean(Clock.class, Clock::systemUTC)
            .withBean(ClickEventRetention.class);

    @Test
    void runsDailyAt0330UtcByDefault() {
        context.run(app -> assertThat(cronExpressions(app)).containsExactly("0 30 3 * * *"));
    }

    @Test
    void scheduleIsConfigurable() {
        context.withPropertyValues("app.analytics.retention-cleanup-cron=0 0 */6 * * *")
                .run(app -> assertThat(cronExpressions(app)).containsExactly("0 0 */6 * * *"));
    }

    @Test
    void dashDisablesTheCleanup() {
        context.withPropertyValues("app.analytics.retention-cleanup-cron=-")
                .run(app -> assertThat(cronExpressions(app)).isEmpty());
    }

    @Test
    void invalidScheduleStopsStartup() {
        context.withPropertyValues("app.analytics.retention-cleanup-cron=every night")
                .run(app -> assertThat(app).hasFailed());
    }

    private static List<String> cronExpressions(AssertableApplicationContext app) {
        return app.getBeansOfType(ScheduledTaskHolder.class).values().stream()
                .flatMap(holder -> holder.getScheduledTasks().stream())
                .map(ScheduledTask::getTask)
                .filter(CronTask.class::isInstance)
                .map(task -> ((CronTask) task).getExpression())
                .toList();
    }
}
