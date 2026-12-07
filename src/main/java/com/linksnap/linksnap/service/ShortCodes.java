package com.linksnap.linksnap.service;

import com.linksnap.linksnap.exception.InvalidFieldException;
import java.util.Locale;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;

/**
 * Rules for the path segment of a short link: generated codes and custom aliases.
 *
 * <p>The two never overlap. A generated code is always exactly {@value #GENERATED_LENGTH}
 * letters or digits, and an alias of that exact shape is refused, so an alias can never
 * take a code the generator might produce (or that it already produced), and a generated
 * code can never land on an alias.
 */
public final class ShortCodes {

    public static final String FIELD = "customAlias";

    static final String GENERATED_ALPHABET =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    static final int GENERATED_LENGTH = 6;

    public static final int ALIAS_MIN_LENGTH = 3;
    public static final int ALIAS_MAX_LENGTH = 30;

    public static final String ALIAS_FORMAT =
            "Custom alias must be 3 to 30 characters long and use only letters, digits, - and _";
    public static final String ALIAS_RESERVED =
            "This custom alias is reserved";
    public static final String ALIAS_LOOKS_GENERATED =
            "Custom alias must not look like a generated code (exactly 6 letters or digits): "
                    + "add a - or _, or use a different length";

    private static final Pattern ALIAS = Pattern.compile("[A-Za-z0-9_-]{" + ALIAS_MIN_LENGTH + "," + ALIAS_MAX_LENGTH + "}");

    private static final Pattern GENERATED_SHAPE = Pattern.compile("[A-Za-z0-9]{" + GENERATED_LENGTH + "}");

    /**
     * Paths the application uses or may use, and names that would mislead visitors. Compared
     * case-insensitively. Some contain characters aliases cannot have anyway; they are listed
     * so the intent is explicit if the alias rules are ever relaxed.
     */
    static final Set<String> RESERVED = Set.of(
            "api", "actuator", "admin", "administrator", "error", "health", "metrics", "status",
            "favicon.ico", "robots.txt", "sitemap.xml", "humans.txt", "security.txt", ".well-known",
            "login", "logout", "signin", "signup", "register", "account", "settings", "dashboard",
            "static", "assets", "public", "www", "app", "help", "about", "docs", "support",
            "swagger", "swagger-ui", "openapi", "v3", "graphql", "index", "null", "undefined");

    private ShortCodes() {
    }

    /** A random code of {@value #GENERATED_LENGTH} letters and digits. */
    static String generate(RandomGenerator random) {
        StringBuilder code = new StringBuilder(GENERATED_LENGTH);
        for (int i = 0; i < GENERATED_LENGTH; i++) {
            code.append(GENERATED_ALPHABET.charAt(random.nextInt(GENERATED_ALPHABET.length())));
        }
        return code.toString();
    }

    /** Whether {@code code} has the shape of a generated code. */
    static boolean hasGeneratedShape(String code) {
        return GENERATED_SHAPE.matcher(code).matches();
    }

    /**
     * Checks a requested custom alias and returns it unchanged.
     *
     * @throws InvalidFieldException on field {@value #FIELD} with the reason
     */
    public static String validateCustomAlias(String alias) {

        if (RESERVED.contains(alias.toLowerCase(Locale.ROOT))) {
            throw new InvalidFieldException(FIELD, ALIAS_RESERVED);
        }
        if (!ALIAS.matcher(alias).matches()) {
            throw new InvalidFieldException(FIELD, ALIAS_FORMAT);
        }
        if (hasGeneratedShape(alias)) {
            throw new InvalidFieldException(FIELD, ALIAS_LOOKS_GENERATED);
        }
        return alias;
    }
}
