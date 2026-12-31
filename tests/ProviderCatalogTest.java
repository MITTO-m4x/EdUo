package app.eduo.phone;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ProviderCatalogTest {
    private static int checks;
    private static void ok(boolean value) {
        if (!value) throw new AssertionError("check " + checks);
        checks++;
    }
    private static void bad(Runnable action) {
        boolean rejected = false;
        try { action.run(); } catch (IllegalArgumentException e) { rejected = true; }
        ok(rejected);
    }
    private static String repeat(char value, int count) {
        StringBuilder result = new StringBuilder(count);
        while (count-- > 0) result.append(value);
        return result.toString();
    }
    private static Config advanced(int output, int connect, int read, Double temperature, String prompt) {
        return new Config("custom", "", "model", "https://example.com/v1",
                output, connect, read, temperature, prompt);
    }

    public static void main(String[] args) {
        String[] expected = {"demo", "openai", "claude", "gemini", "openrouter", "groq",
                "deepseek", "mistral", "xai", "together", "fireworks", "cerebras",
                "perplexity", "nvidia", "custom", "custom2", "custom_claude", "custom_gemini"};
        List<ProviderCatalog.Provider> all = ProviderCatalog.all();
        String[] ids = ProviderCatalog.ids();
        String[] names = ProviderCatalog.names();
        ok(all.size() == expected.length && ids.length == expected.length && names.length == expected.length);
        Set<String> unique = new HashSet<>();
        for (int i = 0; i < expected.length; i++) {
            ProviderCatalog.Provider p = all.get(i);
            ok(expected[i].equals(ids[i]) && ids[i].equals(p.id));
            ok(names[i].equals(p.name) && unique.add(p.id));
            ok(p.notes.contains("Availability and tools vary") && p.notes.contains("not verified"));
            Config defaults = Config.defaults(p.id);
            defaults.validateForStorage();
            ok(defaults.provider.equals(p.id) && defaults.baseUrl.equals(p.baseUrl)
                    && defaults.model.equals(p.defaultModel));
            ok(defaults.protocol().equals(p.protocol) && defaults.supportsTools() == p.supportsTools);
            ok(defaults.displayName().equals(p.name));
            ok(defaults.maxOutputTokens == 4096 && defaults.connectTimeoutSeconds == 20
                    && defaults.readTimeoutSeconds == 60 && defaults.temperature == null
                    && defaults.systemPrompt.isEmpty());
            Config ready = new Config(p.id, p.requiresKey ? "test-key" : "",
                    "demo".equals(p.id) ? "" : p.defaultModel.isEmpty() ? "my-model" : p.defaultModel,
                    p.baseUrl);
            ready.validate(); checks++;
            if (p.requiresKey) bad(defaults::validate);
        }
        ok(Config.defaults("custom").baseUrl.equals("https://api.openai.com/v1"));
        ok(Config.defaults("openai").model.equals("gpt-4.1-mini"));
        ok(Config.defaults("claude").model.equals("claude-haiku-4-5"));
        ok(Config.defaults("gemini").model.equals("gemini-2.5-flash"));
        ok(!Config.defaults("perplexity").supportsTools());
        ok(ProviderCatalog.get("perplexity").notes.contains("Chat-only"));
        for (String id : new String[]{"custom", "custom2", "custom_claude", "custom_gemini"}) {
            ProviderCatalog.Provider p = ProviderCatalog.get(id);
            ok(!p.requiresKey && p.defaultModel.isEmpty());
            new Config(id, "", "model", p.baseUrl).validate(); checks++;
        }
        ok(Config.defaults("custom_claude").protocol().equals("claude"));
        ok(Config.defaults("custom_gemini").protocol().equals("gemini"));
        ok(Config.defaults("custom2").protocol().equals("openai"));
        bad(() -> ProviderCatalog.get(null));
        bad(() -> ProviderCatalog.get("unknown"));
        ok(ProviderCatalog.get(" OPENAI ").id.equals("openai"));
        ids[0] = "changed";
        names[0] = "changed";
        ok(ProviderCatalog.ids()[0].equals("demo") && ProviderCatalog.names()[0].equals("Offline demo"));
        ProviderCatalog.Provider copy = ProviderCatalog.get("openai");
        copy.suggestedModels[0] = "changed";
        ok(ProviderCatalog.get("openai").suggestedModels[0].equals("gpt-4.1-mini"));
        all.get(1).suggestedModels[0] = "changed";
        ok(ProviderCatalog.all().get(1).suggestedModels[0].equals("gpt-4.1-mini"));
        boolean immutable = false;
        try { all.clear(); } catch (UnsupportedOperationException e) { immutable = true; }
        ok(immutable);

        advanced(256, 5, 10, 0d, "").validate(); checks++;
        advanced(65536, 120, 300, 2d, repeat('p', 12000)).validate(); checks++;
        bad(() -> advanced(255, 20, 60, null, "").validate());
        bad(() -> advanced(65537, 20, 60, null, "").validate());
        bad(() -> advanced(4096, 4, 60, null, "").validate());
        bad(() -> advanced(4096, 121, 60, null, "").validate());
        bad(() -> advanced(4096, 20, 9, null, "").validate());
        bad(() -> advanced(4096, 20, 301, null, "").validate());
        for (Double value : new Double[]{-0.1, 2.1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            bad(() -> advanced(4096, 20, 60, value, "").validate());
        }
        bad(() -> advanced(4096, 20, 60, null, repeat('p', 12001)).validate());
        new Config("custom", repeat('k', 4096), repeat('m', 512), "https://example.com:443/v1").validate(); checks++;
        bad(() -> new Config("custom", repeat('k', 4097), "m", "https://example.com/v1").validate());
        bad(() -> new Config("custom", "", repeat('m', 513), "https://example.com/v1").validate());
        for (String url : new String[]{"http://example.com/v1", "https://me:pass@example.com/v1",
                "https://example.com/v1?key=x", "https://example.com/v1#x", "https://example.com:0/v1",
                "https://example.com:65536/v1", "https://example.com/v1%0A", "https://example.com/\n/path"}) {
            bad(() -> new Config("custom", "", "m", url).validate());
        }
        Config incomplete = new Config("openai", "", "", "https://api.openai.com/v1");
        incomplete.validateForStorage(); checks++;
        bad(incomplete::validate);
        ok(advanced(4096, 20, 60, null, "  instructions\n").systemPrompt.equals("  instructions\n"));
        System.out.println("ProviderCatalogTest: " + checks + " checks passed");
    }
}
