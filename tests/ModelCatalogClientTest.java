package app.eduo.phone;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Local fixtures only: discovery tests never send a provider request. */
public final class ModelCatalogClientTest {
    private static int checks;
    private static void ok(boolean value) {
        if (!value) throw new AssertionError("ModelCatalogClient check " + checks);
        checks++;
    }
    private static JsonObject obj(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }
    private static String repeat(char c, int count) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < count; i++) result.append(c);
        return result.toString();
    }
    private static void immutable(List<ModelCatalogClient.Model> models) {
        boolean rejected = false;
        try { models.clear(); } catch (UnsupportedOperationException expected) { rejected = true; }
        ok(rejected);
    }
    public static void main(String[] args) throws Exception {
        List<ModelCatalogClient.Model> openai = ModelCatalogClient.parse("openai", obj(
                "{\"data\":[{\"id\":\"z-model\",\"description\":\"line\\nnext\\u0000end\"},"
                + "{\"id\":\"A-model\",\"name\":\"Readable\"},{\"id\":\"z-model\",\"name\":\"duplicate\"},"
                + "{\"id\":\"bad model\"},{\"id\":\"bad\\tmodel\"},{\"id\":\"bad\\u0000model\"},"
                + "{\"id\":\"bad\\u00a0model\"},{\"id\":\"bad\\u200bmodel\"},{\"id\":\"\"},"
                + "{\"id\":42},{\"id\":null},null,[],{\"name\":\"missing\"}]}"));
        ok(openai.size() == 2);
        ok(openai.get(0).id.equals("A-model"));
        ok(openai.get(0).name.equals("Readable"));
        ok(openai.get(1).name.equals("z-model"));
        ok(openai.get(1).description.equals("line next end"));
        immutable(openai);

        List<ModelCatalogClient.Model> claude = ModelCatalogClient.parse("claude", obj(
                "{\"data\":[{\"id\":\"claude-z\",\"display_name\":\"Claude Z\"},"
                + "{\"id\":\"claude-a\",\"name\":\"not display_name\"},"
                + "{\"id\":\"claude-z\",\"display_name\":\"ignored duplicate\"}],"
                + "\"has_more\":true,\"last_id\":\"claude-z\"}"));
        ok(claude.size() == 2);
        ok(claude.get(0).id.equals("claude-a"));
        ok(claude.get(0).name.equals("claude-a"));
        ok(claude.get(1).name.equals("Claude Z"));
        immutable(claude);

        List<ModelCatalogClient.Model> gemini = ModelCatalogClient.parse("gemini", obj(
                "{\"models\":[{\"name\":\"models/gemini-z\",\"displayName\":\"Gemini Z\","
                + "\"supportedGenerationMethods\":[\"countTokens\",\"generateContent\"]},"
                + "{\"name\":\"models/gemini-a\"},{\"name\":\"models/gemini-z\"},"
                + "{\"name\":\"models/embedding-only\",\"supportedGenerationMethods\":[\"embedContent\"]},"
                + "{\"name\":\"models/empty-methods\",\"supportedGenerationMethods\":[]},"
                + "{\"name\":\"models/\"},{\"name\":\"models/bad model\"}],"
                + "\"nextPageToken\":\"do-not-use-as-an-endpoint\"}"));
        ok(gemini.size() == 2);
        ok(gemini.get(0).id.equals("gemini-a"));
        ok(gemini.get(1).name.equals("Gemini Z"));
        immutable(gemini);

        JsonObject bounded = new JsonObject();
        JsonArray entries = new JsonArray();
        JsonObject exactId = new JsonObject();
        exactId.addProperty("id", repeat('x', 512));
        exactId.addProperty("name", repeat('n', 500));
        exactId.addProperty("description", repeat('d', 500));
        entries.add(exactId);
        JsonObject longId = new JsonObject();
        longId.addProperty("id", repeat('y', 513));
        entries.add(longId);
        bounded.add("data", entries);
        List<ModelCatalogClient.Model> bounds = ModelCatalogClient.parse("openai", bounded);
        ok(bounds.size() == 1);
        ok(bounds.get(0).id.length() == 512);
        ok(bounds.get(0).name.length() == 240);
        ok(bounds.get(0).description.length() == 240);
        ok(ModelCatalogClient.parse("compatible", bounded).size() == 1);
        ok(ModelCatalogClient.parse("custom", bounded).size() == 1);

        JsonObject many = new JsonObject();
        JsonArray data = new JsonArray();
        for (int i = 0; i < 1100; i++) {
            JsonObject model = new JsonObject();
            model.addProperty("id", "model-" + i);
            data.add(model);
            data.add(model.deepCopy());
        }
        many.add("data", data);
        List<ModelCatalogClient.Model> capped = ModelCatalogClient.parse("openai", many);
        ok(capped.size() == 1000);
        immutable(capped);
        boolean malformed = false;
        try { ModelCatalogClient.parse("openai", obj("{\"data\":{}}")); }
        catch (IllegalArgumentException expected) { malformed = true; }
        ok(malformed);
        boolean unsupported = false;
        try { ModelCatalogClient.parse("demo", obj("{}")); }
        catch (IllegalArgumentException expected) { unsupported = true; }
        ok(unsupported);
        ok(ModelCatalogClient.parse("gemini", obj("{\"models\":[]}")).isEmpty());

        ModelCatalogClient client = new ModelCatalogClient();
        client.cancel(); // No request is a safe no-op.
        boolean cancelled = false;
        try { client.fetch(null, new AtomicBoolean(true)); }
        catch (InterruptedIOException expected) { cancelled = true; }
        ok(cancelled);
        boolean offline = false;
        try { client.fetch(Config.defaults("demo"), new AtomicBoolean()); }
        catch (Exception expected) {
            offline = expected.getMessage().contains("Offline demo");
        }
        ok(offline);
        boolean noKey = false;
        try { client.fetch(new Config("openai", "", "", "https://api.openai.com/v1"), new AtomicBoolean()); }
        catch (Exception expected) { noKey = expected.getMessage().contains("API key"); }
        ok(noKey);
        System.out.println("ModelCatalogClientTest: " + checks + " checks passed");
    }
}
