package com.linksnap.linksnap.analytics;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * One real click on a short link. Holds no IP address, full URL or raw user agent: see
 * {@code V5__create_click_events.sql}.
 *
 * <p>The link is referenced by id only, not as an association, so writing an event never
 * loads the link; the database deletes a link's events with it.
 */
@Entity
@Table(name = "click_events")
public class ClickEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long shortUrlId;

    @Column(nullable = false)
    private Instant clickedAt;

    /** Host name of the referring page, or null for a direct visit (no or unusable Referer). */
    @Column(length = 255)
    private @Nullable String referrerDomain;

    @Column(nullable = false, length = 32)
    private String browser;

    @Column(nullable = false, length = 16)
    private String deviceType;

    @Column(nullable = false, length = 32)
    private String os;

    /** ISO 3166-1 alpha-2 code, or null when unknown. */
    @Column(length = 2)
    private @Nullable String countryCode;

    protected ClickEvent() {
    }

    public ClickEvent(Long shortUrlId, Instant clickedAt, @Nullable String referrerDomain,
                      UserAgentParser.Client client, @Nullable String countryCode) {
        this.shortUrlId = shortUrlId;
        this.clickedAt = clickedAt;
        this.referrerDomain = referrerDomain;
        this.browser = client.browser();
        this.deviceType = client.deviceType();
        this.os = client.os();
        this.countryCode = countryCode;
    }

    public Long getId() {
        return id;
    }

    public Long getShortUrlId() {
        return shortUrlId;
    }

    public Instant getClickedAt() {
        return clickedAt;
    }

    public @Nullable String getReferrerDomain() {
        return referrerDomain;
    }

    public String getBrowser() {
        return browser;
    }

    public String getDeviceType() {
        return deviceType;
    }

    public String getOs() {
        return os;
    }

    public @Nullable String getCountryCode() {
        return countryCode;
    }
}
