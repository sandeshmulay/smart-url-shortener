package com.linksnap.linksnap.analytics;

import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Tells automated visitors from people by their {@code User-Agent} header, so that only
 * people's clicks are counted. Bots are still redirected.
 *
 * <p>Treated as bots:
 * <ul>
 *   <li>requests without a user agent: every browser sends one</li>
 *   <li>search and AI crawlers, SEO tools and uptime monitors, which nearly all name
 *       themselves {@code ...bot}, {@code ...crawler}, {@code ...spider} or {@code Slurp}</li>
 *   <li>link-preview fetchers of chat and social apps, which open a link the moment it is
 *       posted: {@code facebookexternalhit}, {@code WhatsApp}, {@code Embedly},
 *       {@code SkypeUriPreview}, {@code Mastodon}, ...</li>
 *   <li>headless browsers and performance tools ({@code HeadlessChrome}, {@code Lighthouse})</li>
 *   <li>HTTP libraries and command-line clients ({@code curl}, {@code Wget},
 *       {@code python-requests}, Java, Go and Node clients, ...): scripts, not people
 *       clicking a link</li>
 * </ul>
 *
 * <p>In-app browsers (Facebook, Instagram, Pinterest, ...) are people and are counted:
 * the patterns name the apps' fetchers, not the apps. {@code bot} is not matched after
 * {@code cu}, so phones of the CUBOT brand count as people. User agents can be faked; this
 * filters honest automation, which is nearly all of it.
 */
public final class BotDetector {

    private static final Pattern BOT = Pattern.compile(String.join("|",
            // crawlers, SEO tools, monitors
            "(?<!cu)bot", "crawl", "spider", "slurp", "archiver", "uptime",
            "google-inspectiontool", "googleother", "google-read-aloud", "google-pagerenderer",
            "mediapartners-google", "apis-google", "feedfetcher",
            // link previews
            "facebookexternalhit", "facebookcatalog", "meta-externalagent", "meta-externalfetcher",
            "whatsapp", "embedly", "iframely", "outbrain", "flipboardproxy", "vkshare", "mastodon",
            "preview",
            // headless browsers and audit tools
            "headlesschrome", "phantomjs", "lighthouse", "pagespeed", "w3c_validator",
            // HTTP libraries and command-line clients
            "curl/", "wget/", "httpie/", "python", "aiohttp", "java/", "java-http-client", "okhttp",
            "apache-httpclient", "go-http-client", "axios/", "node-fetch", "undici",
            "libwww-perl", "guzzlehttp", "ruby", "faraday", "scrapy", "postmanruntime",
            "insomnia", "powershell"), Pattern.CASE_INSENSITIVE);

    private BotDetector() {
    }

    public static boolean isBot(@Nullable String userAgent) {
        return userAgent == null || userAgent.isBlank() || BOT.matcher(userAgent).find();
    }
}
