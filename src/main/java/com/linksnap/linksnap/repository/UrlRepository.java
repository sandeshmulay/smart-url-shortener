
package com.linksnap.linksnap.repository;

import com.linksnap.linksnap.entity.ShortUrl;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface UrlRepository extends JpaRepository<ShortUrl, Long> {

    Optional<ShortUrl> findByShortCode(String shortCode);

    /**
     * Increments the click counter inside the database, so concurrent redirects
     * cannot overwrite each other's increments.
     *
     * @return the number of rows updated (0 if the link no longer exists)
     */
    @Transactional
    @Modifying
    @Query("update ShortUrl s set s.clickCount = s.clickCount + 1 where s.id = :id")
    int incrementClickCount(@Param("id") Long id);
}
