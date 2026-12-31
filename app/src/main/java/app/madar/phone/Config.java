package app.madar.phone;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/** Immutable, editable provider configuration. No Android dependencies. */
public final class Config {
    public final String provider;
    public final String apiKey;
    public final String model;
    public final String baseUrl;

    public Config(String provider, String apiKey, String model, String baseUrl) {
        this.provider = normalizeProvider(provider);
        this.apiKey = clean(apiKey);
        this.model = clean(model);
        this.baseUrl = clean(baseUrl);
    }

    /** Defaults are editable suggestions, not a live model-availability check. */
    public static Config defaults(String provider) {
        String normalized = normalizeProvider(provider);
        switch (normalized) {
            case "openai":
                return new Config(normalized, "", "gpt-4.1-mini", "https://api.openai.com/v1");
            case "claude":
                return new Config(normalized, "", "claude-haiku-4-5", "https://api.anthropic.com/v1");
            case "gemini":
                return new Config(normalized, "", "gemini-2.5-flash",
                        "https://generativelanguage.googleapis.com/v1beta");
            case "custom":
                return new Config(normalized, "", "", "https://api.openai.com/v1");
            default:
                return new Config("demo", "", "", "");
        }
    }

    public String displayName() {
        switch (provider) {
            case "openai": return "OpenAI";
            case "claude": return "Claude";
            case "gemini": return "Gemini";
            case "custom": return "OpenAI-compatible";
            default: return "Offline demo";
        }
    }

    /** Validates a configuration before making a real provider request. */
    public void validate() throws IllegalArgumentException {
        validateForStorage();
        if ("demo".equals(provider)) {
            return;
        }
        if (!"custom".equals(provider) && apiKey.isEmpty()) {
            throw new IllegalArgumentException("Enter an API key for " + displayName() + ".");
        }
        if (model.isEmpty()) {
            throw new IllegalArgumentException("Enter a model name.");
        }
    }

    // Profiles may be incomplete while being edited; keys never enter metadata JSON.
    void validateForStorage() throws IllegalArgumentException {
        if ("demo".equals(provider)) {
            return;
        }
        if (hasWhitespaceOrControl(model)) {
            throw new IllegalArgumentException("The model name must not contain whitespace.");
        }
        if (hasWhitespaceOrControl(apiKey)) {
            throw new IllegalArgumentException("The API key must not contain whitespace.");
        }
        if (baseUrl.isEmpty() || hasWhitespaceOrControl(baseUrl)) {
            throw new IllegalArgumentException("Enter an HTTPS API base URL.");
        }
        try {
            URI uri = new URI(baseUrl);
            int port = uri.getPort();
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || uri.isOpaque()
                    || uri.getHost() == null
                    || uri.getHost().isEmpty()
                    || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null
                    || uri.getRawFragment() != null
                    || (port != -1 && (port < 1 || port > 65535))) {
                throw new IllegalArgumentException(
                        "Use an HTTPS base URL without credentials, query, or fragment.");
            }
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Enter a valid HTTPS API base URL.");
        }
    }

    private static String normalizeProvider(String provider) {
        String value = clean(provider).toLowerCase(Locale.ROOT);
        switch (value) {
            case "demo":
            case "openai":
            case "claude":
            case "gemini":
            case "custom":
                return value;
            default:
                throw new IllegalArgumentException("Unknown provider.");
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean hasWhitespaceOrControl(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)
                    || Character.isISOControl(c)) {
                return true;
            }
        }
        return false;
    }
}
