package app.eduo.phone;

import java.net.URI;
import java.net.URISyntaxException;

/** Immutable, editable provider configuration. No Android dependencies. */
public final class Config {
    public final String provider;
    public final String apiKey;
    public final String model;
    public final String baseUrl;
    public final int maxOutputTokens;
    public final int connectTimeoutSeconds;
    public final int readTimeoutSeconds;
    public final Double temperature;
    public final String systemPrompt;

    public Config(String provider, String apiKey, String model, String baseUrl) {
        this(provider, apiKey, model, baseUrl, 4096, 20, 60, null, "");
    }

    public Config(String provider, String apiKey, String model, String baseUrl,
                  int maxOutputTokens, int connectTimeoutSeconds, int readTimeoutSeconds,
                  Double temperature, String systemPrompt) {
        this.provider = ProviderCatalog.get(provider).id;
        this.apiKey = clean(apiKey);
        this.model = clean(model);
        this.baseUrl = clean(baseUrl);
        this.maxOutputTokens = maxOutputTokens;
        this.connectTimeoutSeconds = connectTimeoutSeconds;
        this.readTimeoutSeconds = readTimeoutSeconds;
        this.temperature = temperature;
        this.systemPrompt = systemPrompt == null ? "" : systemPrompt;
    }

    /** Defaults are editable suggestions, not a live model-availability check. */
    public static Config defaults(String provider) {
        ProviderCatalog.Provider preset = ProviderCatalog.get(provider);
        return new Config(preset.id, "", preset.defaultModel, preset.baseUrl);
    }

    public String displayName() { return ProviderCatalog.get(provider).name; }
    public String protocol() { return ProviderCatalog.get(provider).protocol; }
    public boolean supportsTools() { return ProviderCatalog.get(provider).supportsTools; }

    /** Validates a configuration before making a real provider request. */
    public void validate() throws IllegalArgumentException {
        validateForStorage();
        if ("demo".equals(provider)) return;
        if (ProviderCatalog.get(provider).requiresKey && apiKey.isEmpty()) {
            throw new IllegalArgumentException("Enter an API key for " + displayName() + ".");
        }
        if (model.isEmpty()) throw new IllegalArgumentException("Enter a model name.");
    }

    // Profiles may be incomplete while being edited; keys never enter metadata JSON.
    void validateForStorage() throws IllegalArgumentException {
        ProviderCatalog.get(provider);
        if (apiKey.length() > 4096) throw new IllegalArgumentException("The API key is too long.");
        if (model.length() > 512) throw new IllegalArgumentException("The model name is too long.");
        if (maxOutputTokens < 256 || maxOutputTokens > 65536) {
            throw new IllegalArgumentException("Output tokens must be between 256 and 65536.");
        }
        if (connectTimeoutSeconds < 5 || connectTimeoutSeconds > 120) {
            throw new IllegalArgumentException("Connection timeout must be between 5 and 120 seconds.");
        }
        if (readTimeoutSeconds < 10 || readTimeoutSeconds > 300) {
            throw new IllegalArgumentException("Read timeout must be between 10 and 300 seconds.");
        }
        if (temperature != null && (temperature.isNaN() || temperature.isInfinite()
                || temperature < 0 || temperature > 2)) {
            throw new IllegalArgumentException("Temperature must be between 0 and 2, or omitted.");
        }
        if (systemPrompt.length() > 12000) {
            throw new IllegalArgumentException("The system prompt must not exceed 12000 characters.");
        }
        if (hasWhitespaceOrControl(model)) {
            throw new IllegalArgumentException("The model name must not contain whitespace.");
        }
        if (hasWhitespaceOrControl(apiKey)) {
            throw new IllegalArgumentException("The API key must not contain whitespace.");
        }
        if ("demo".equals(provider)) return;
        if (baseUrl.isEmpty() || hasWhitespaceOrControl(baseUrl)) {
            throw new IllegalArgumentException("Enter an HTTPS API base URL.");
        }
        try {
            URI uri = new URI(baseUrl);
            int port = uri.getPort();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.isOpaque()
                    || uri.getHost() == null || uri.getHost().isEmpty()
                    || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null
                    || (port != -1 && (port < 1 || port > 65535))
                    || containsControl(uri.getPath())) {
                throw new IllegalArgumentException(
                        "Use an HTTPS base URL without credentials, query, fragment, or controls.");
            }
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Enter a valid HTTPS API base URL.");
        }
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }

    private static boolean containsControl(String value) {
        if (value == null) return false;
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) return true;
        }
        return false;
    }

    private static boolean hasWhitespaceOrControl(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)
                    || Character.isISOControl(c)) return true;
        }
        return false;
    }
}
