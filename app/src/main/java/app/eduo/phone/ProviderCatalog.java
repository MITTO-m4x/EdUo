package app.eduo.phone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Editable public API presets, not a live availability or SDK-integration claim. */
public final class ProviderCatalog {
    public static final class Provider {
        public final String id, name, protocol, baseUrl, defaultModel, notes;
        public final boolean requiresKey, supportsTools;
        public final String[] suggestedModels;

        private Provider(String id, String name, String protocol, String baseUrl,
                         String defaultModel, boolean requiresKey, boolean supportsTools,
                         String notes, String... suggestedModels) {
            this.id = id;
            this.name = name;
            this.protocol = protocol;
            this.baseUrl = baseUrl;
            this.defaultModel = defaultModel;
            this.requiresKey = requiresKey;
            this.supportsTools = supportsTools;
            this.notes = notes;
            this.suggestedModels = suggestedModels.clone();
        }

        private Provider copy() {
            return new Provider(id, name, protocol, baseUrl, defaultModel,
                    requiresKey, supportsTools, notes, suggestedModels);
        }
    }

    private static final String AVAILABILITY =
            " Suggested models are not verified. Availability and tools vary by account and model.";
    private static final Provider[] PRESETS = {
            preset("demo", "Offline demo", "demo", "", "", false, true,
                    "Offline demonstration; no API key or network request."),
            preset("openai", "OpenAI", "openai", "https://api.openai.com/v1", "gpt-4.1-mini", true, true, "OpenAI public API."),
            preset("claude", "Claude", "claude", "https://api.anthropic.com/v1", "claude-haiku-4-5", true, true, "Anthropic Messages API."),
            preset("gemini", "Gemini", "gemini", "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash", true, true, "Google Gemini REST API."),
            preset("openrouter", "OpenRouter", "openai", "https://openrouter.ai/api/v1", "openai/gpt-4.1-mini", true, true, "OpenAI-compatible API; routing affects capabilities."),
            preset("groq", "Groq", "openai", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", true, true, "OpenAI-compatible API."),
            preset("deepseek", "DeepSeek", "openai", "https://api.deepseek.com/v1", "deepseek-chat", true, true, "OpenAI-compatible API."),
            preset("mistral", "Mistral", "openai", "https://api.mistral.ai/v1", "mistral-small-latest", true, true, "OpenAI-compatible API."),
            preset("xai", "xAI", "openai", "https://api.x.ai/v1", "grok-3-mini", true, true, "OpenAI-compatible API."),
            preset("together", "Together AI", "openai", "https://api.together.xyz/v1", "meta-llama/Llama-3.3-70B-Instruct-Turbo", true, true, "OpenAI-compatible API."),
            preset("fireworks", "Fireworks AI", "openai", "https://api.fireworks.ai/inference/v1", "accounts/fireworks/models/llama-v3p3-70b-instruct", true, true, "OpenAI-compatible API."),
            preset("cerebras", "Cerebras", "openai", "https://api.cerebras.ai/v1", "llama-3.3-70b", true, true, "OpenAI-compatible API."),
            preset("perplexity", "Perplexity", "openai", "https://api.perplexity.ai", "sonar", true, false, "Chat-only in this app; agent tools are not exposed."),
            preset("nvidia", "NVIDIA NIM", "openai", "https://integrate.api.nvidia.com/v1", "meta/llama-3.3-70b-instruct", true, true, "OpenAI-compatible API."),
            // Keep the original custom profile's default endpoint for stored-profile compatibility.
            preset("custom", "OpenAI-compatible", "openai", "https://api.openai.com/v1", "", false, true, "Enter your own endpoint and model; API key is optional."),
            preset("custom2", "OpenAI-compatible 2", "openai", "https://example.com/v1", "", false, true, "Enter your own endpoint and model; API key is optional."),
            preset("custom_claude", "Custom Claude-compatible", "claude", "https://example.com/v1", "", false, true, "Enter your own Messages-compatible endpoint and model; API key is optional."),
            preset("custom_gemini", "Custom Gemini-compatible", "gemini", "https://example.com/v1beta", "", false, true, "Enter your own Gemini-compatible endpoint and model; API key is optional.")
    };

    private ProviderCatalog() { }

    private static Provider preset(String id, String name, String protocol, String url,
                                   String model, boolean key, boolean tools, String notes) {
        return new Provider(id, name, protocol, url, model, key, tools, notes + AVAILABILITY,
                model.isEmpty() ? new String[0] : new String[]{model});
    }

    /** The list and each provider are detached snapshots of the catalog. */
    public static List<Provider> all() {
        List<Provider> result = new ArrayList<>(PRESETS.length);
        for (Provider provider : PRESETS) result.add(provider.copy());
        return Collections.unmodifiableList(result);
    }

    public static Provider get(String id) {
        String normalized = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
        for (Provider provider : PRESETS) {
            if (provider.id.equals(normalized)) return provider.copy();
        }
        throw new IllegalArgumentException("Unknown provider.");
    }

    public static String[] ids() {
        String[] values = new String[PRESETS.length];
        for (int i = 0; i < values.length; i++) values[i] = PRESETS[i].id;
        return values;
    }

    public static String[] names() {
        String[] values = new String[PRESETS.length];
        for (int i = 0; i < values.length; i++) values[i] = PRESETS[i].name;
        return values;
    }
}
