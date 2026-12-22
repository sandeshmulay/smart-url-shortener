package com.linksnap.linksnap.analytics;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface ClickEventRepository extends JpaRepository<ClickEvent, Long> {

    /**
     * Deletes at most {@code limit} events that happened before {@code cutoff}, in its own
     * short transaction, so a large cleanup never holds locks or a transaction for long.
     *
     * @return the number of events deleted; fewer than {@code limit} means none are left
     */
    @Transactional
    @Modifying
    @Query(value = "delete from click_events where id in "
            + "(select id from click_events where clicked_at < :cutoff limit :limit)", nativeQuery = true)
    int deleteBatchOlderThan(@Param("cutoff") Instant cutoff, @Param("limit") int limit);
}
