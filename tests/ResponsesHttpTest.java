package app.eduo.phone;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;

/** Scripted HTTPS fixtures only; opening an unscripted connection fails this test. */
public final class ResponsesHttpTest {
    private static final String KEY = "fixture-secret-key";
    private static final String BASE = "https://fixture.invalid/gateway/v1";
    private static final String MIGRATION =
            "The /v1/chat/completions endpoint is disabled; migrate to /v1/responses.";
    private static final Deque<Step> pending = new ArrayDeque<>();
    private static final List<FakeConnection> opened = new ArrayList<>();
    private static int checks;

    private interface Action { void run() throws Exception; }

    private static final class Step {
        final int status;
        final String body;
        Runnable beforeStatus;
        IOException failure;

        Step(int status, String body) { this.status = status; this.body = body; }
        Step beforeStatus(Runnable action) { beforeStatus = action; return this; }
        Step failure(String message) { failure = new IOException(message); return this; }
    }

    private static final class FakeConnection extends HttpsURLConnection {
        final Step step;
        final ByteArrayOutputStream submitted = new ByteArrayOutputStream();
        final Map<String, String> headers = new LinkedHashMap<>();
        boolean disconnected;

        FakeConnection(URL url, Step step) { super(url); this.step = step; }
        @Override public void connect() { connected = true; }
        @Override public void disconnect() { disconnected = true; connected = false; }
        @Override public boolean usingProxy() { return false; }
        @Override public String getCipherSuite() { return "fixture"; }
        @Override public Certificate[] getLocalCertificates() { return null; }
        @Override public Certificate[] getServerCertificates() { return new Certificate[0]; }
        @Override public void setRequestProperty(String name, String value) { headers.put(name, value); }
        @Override public String getRequestProperty(String name) { return headers.get(name); }
        @Override public OutputStream getOutputStream() { return submitted; }
        @Override public int getResponseCode() throws IOException {
            if (step.beforeStatus != null) step.beforeStatus.run();
            if (step.failure != null) throw step.failure;
            return step.status;
        }
        @Override public InputStream getInputStream() { return stream(); }
        @Override public InputStream getErrorStream() { return stream(); }
        @Override public String getHeaderField(String name) {
            return "Location".equalsIgnoreCase(name) ? "https://other.invalid/responses" : null;
        }
        private InputStream stream() {
            return new ByteArrayInputStream(step.body.getBytes(StandardCharsets.UTF_8));
        }
        JsonObject payload() {
            return obj(new String(submitted.toByteArray(), StandardCharsets.UTF_8));
        }
    }

    private static void ok(boolean value, String message) {
        if (!value) throw new AssertionError(message + " (check " + checks + ")");
        checks++;
    }
    private static JsonObject obj(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }
    private static JsonArray messages() {
        return JsonParser.parseString("[{\"role\":\"system\",\"content\":\"Be helpful\"},"
                + "{\"role\":\"user\",\"content\":\"Inspect the folder\"}]").getAsJsonArray();
    }
    private static JsonArray tools() {
        return JsonParser.parseString("[{\"type\":\"function\",\"function\":{\"name\":\"inspect_folder\","
                + "\"description\":\"Inspect a folder\",\"parameters\":{\"type\":\"object\","
                + "\"properties\":{\"path\":{\"type\":\"string\"}},\"required\":[\"path\"],"
                + "\"additionalProperties\":false}}}]").getAsJsonArray();
    }
    private static Config config(String provider, String base, String mode) {
        return new Config(provider, KEY, "fixture-model", base).withApiType(mode);
    }
    private static Step complete(String text) {
        JsonObject block = new JsonObject();
        block.addProperty("type", "output_text"); block.addProperty("text", text);
        JsonArray content = new JsonArray(); content.add(block);
        JsonObject message = new JsonObject();
        message.addProperty("type", "message"); message.addProperty("role", "assistant");
        message.addProperty("status", "completed"); message.add("content", content);
        JsonArray output = new JsonArray(); output.add(message);
        JsonObject result = new JsonObject();
        result.addProperty("status", "completed"); result.add("output", output);
        return new Step(200, result.toString());
    }
    private static Step chat(String text) {
        JsonObject message = new JsonObject(); message.addProperty("content", text);
        JsonObject choice = new JsonObject();
        choice.addProperty("finish_reason", "stop"); choice.add("message", message);
        JsonArray choices = new JsonArray(); choices.add(choice);
        JsonObject result = new JsonObject(); result.add("choices", choices);
        return new Step(200, result.toString());
    }
    private static Step error(int status, String message) {
        JsonObject detail = new JsonObject(); detail.addProperty("message", message);
        JsonObject result = new JsonObject(); result.add("error", detail);
        return new Step(status, result.toString());
    }
    private static void begin(Step... steps) {
        ok(pending.isEmpty(), "Previous script was consumed");
        opened.clear();
        for (Step step : steps) pending.addLast(step);
    }
    private static void finish(int count) {
        ok(opened.size() == count, "Expected " + count + " connection(s), got " + opened.size());
        ok(pending.isEmpty(), "All scripted responses were consumed");
        for (FakeConnection connection : opened)
            ok(connection.disconnected, "Every completed connection is disconnected");
    }
    private static IOException failure(Action action) throws Exception {
        try { action.run(); }
        catch (IOException expected) { checks++; return expected; }
        throw new AssertionError("Expected an IOException");
    }
    private static JsonObject request(AiClient client, Config cfg) throws Exception {
        return client.request(cfg, messages(), tools(), new AtomicBoolean());
    }
    private static void path(int index, String expected) {
        ok(opened.get(index).getURL().toString().equals(expected), "Request URL: " + expected);
    }
    private static JsonObject findItem(JsonArray input, String type) {
        for (JsonElement element : input) {
            JsonObject item = element.getAsJsonObject();
            if (item.has("type") && type.equals(item.get("type").getAsString())) return item;
        }
        throw new AssertionError("Missing input item: " + type);
    }

    private static void directResponsesAndTools() throws Exception {
        begin(complete("Hello from Responses"));
        Config cfg = config("custom", BASE, "responses");
        JsonObject result = request(new AiClient(), cfg);
        ok(result.get("content").getAsString().equals("Hello from Responses"), "Responses text is canonical");
        finish(1); path(0, BASE + "/responses");
        FakeConnection connection = opened.get(0);
        ok(connection.getRequestMethod().equals("POST"), "Responses uses POST");
        ok(("Bearer " + KEY).equals(connection.headers.get("Authorization")), "Bearer credential header");
        ok("application/json; charset=utf-8".equals(connection.headers.get("Content-Type")), "JSON request header");
        ok("application/json".equals(connection.headers.get("Accept")), "JSON response header");
        ok("identity".equals(connection.headers.get("Accept-Encoding")), "Uncompressed response header");
        ok(!connection.getInstanceFollowRedirects(), "Redirects are disabled");
        ok(connection.getConnectTimeout() == 20000 && connection.getReadTimeout() == 60000, "Configured timeouts");
        JsonObject payload = connection.payload();
        ok(payload.get("model").getAsString().equals("fixture-model"), "Responses model");
        ok(payload.get("max_output_tokens").getAsInt() == cfg.maxOutputTokens, "Responses output limit");
        ok(payload.has("input") && payload.getAsJsonArray("input").size() >= 1, "Responses input array");
        ok(!payload.has("messages") && !payload.has("max_tokens") && !payload.has("max_completion_tokens"), "Responses payload fields");
        ok(payload.has("store") && !payload.get("store").getAsBoolean(), "Responses storage is disabled");
        JsonObject definition = payload.getAsJsonArray("tools").get(0).getAsJsonObject();
        ok(definition.get("type").getAsString().equals("function"), "Function tool type");
        ok(definition.get("name").getAsString().equals("inspect_folder"), "Flattened function name");
        ok(definition.has("parameters") && !definition.has("function"), "Flattened function schema");

        String called = "{\"status\":\"completed\",\"output\":["
                + "{\"type\":\"message\",\"role\":\"assistant\",\"status\":\"completed\","
                + "\"content\":[{\"type\":\"output_text\",\"text\":\"Checking the folder\"}]},"
                + "{\"id\":\"fc_provider_item\",\"type\":\"function_call\",\"status\":\"completed\","
                + "\"call_id\":\"call_canonical\",\"name\":\"inspect_folder\",\"arguments\":\"{\\\"path\\\":\\\".\\\"}\"}]}";
        begin(new Step(200, called), complete("Folder inspected"));
        AiClient client = new AiClient();
        JsonArray history = messages();
        JsonObject reply = client.request(cfg, history, tools(), new AtomicBoolean());
        ok(reply.get("content").getAsString().equals("Checking the folder"), "Message text accompanies a tool call");
        JsonObject call = reply.getAsJsonArray("tool_calls").get(0).getAsJsonObject();
        ok(call.get("id").getAsString().equals("call_canonical"), "Function call uses call_id rather than item id");
        ok(call.getAsJsonObject("function").get("name").getAsString().equals("inspect_folder"), "Canonical function name");
        ok(obj(call.getAsJsonObject("function").get("arguments").getAsString()).get("path").getAsString().equals("."), "Canonical function arguments");
        history.add(reply);
        JsonObject output = new JsonObject();
        output.addProperty("role", "tool"); output.addProperty("tool_call_id", "call_canonical");
        output.addProperty("name", "inspect_folder"); output.addProperty("content", "{\"files\":2}");
        history.add(output);
        JsonObject finalReply = client.request(cfg, history, tools(), new AtomicBoolean());
        ok(finalReply.get("content").getAsString().equals("Folder inspected"), "Tool round completes");
        finish(2); path(0, BASE + "/responses"); path(1, BASE + "/responses");
        JsonObject followup = opened.get(1).payload();
        JsonObject replayCall = findItem(followup.getAsJsonArray("input"), "function_call");
        ok(replayCall.get("call_id").getAsString().equals("call_canonical"), "Replayed call retains correlation");
        JsonObject replayOutput = findItem(followup.getAsJsonArray("input"), "function_call_output");
        ok(replayOutput.get("call_id").getAsString().equals("call_canonical"), "Tool output retains correlation");
        ok(replayOutput.get("output").getAsString().equals("{\"files\":2}"), "Tool output remains text");
        ok(!followup.toString().contains("_responses_output"), "Local replay metadata is not serialized as a field");
        ok(!followup.get("store").getAsBoolean(), "Tool followup also disables storage");
    }

    private static void completeEndpointUrls() throws Exception {
        String[] bases = { BASE + "/responses", BASE + "/responses/" };
        for (String base : bases) {
            begin(complete("full endpoint"));
            request(new AiClient(), config("custom", base, "auto"));
            finish(1); path(0, BASE + "/responses");
        }
        begin(chat("full chat endpoint"));
        request(new AiClient(), config("custom", BASE + "/chat/completions/", "chat_completions"));
        finish(1); path(0, BASE + "/chat/completions");
        begin(complete("explicit Responses endpoint"));
        request(new AiClient(), config("custom", BASE + "/chat/completions", "responses"));
        finish(1); path(0, BASE + "/responses");
        begin(chat("explicit Chat endpoint"));
        request(new AiClient(), config("custom", BASE + "/responses", "chat_completions"));
        finish(1); path(0, BASE + "/chat/completions");
    }

    private static void autoMigrationAndPreference() throws Exception {
        String chinese = "\u672c\u7ad9\u5df2\u505c\u7528 /v1/chat/completions \u63a5\u53e3\uff0c\u8bf7\u6539\u7528 /v1/responses";
        begin(error(400, chinese), complete("upgraded"), complete("remembered"));
        AiClient client = new AiClient();
        Config cfg = config("custom", BASE, "auto");
        ok(request(client, cfg).get("content").getAsString().equals("upgraded"), "Explicit migration retries successfully");
        Config sameBase = new Config("custom", KEY, "another-model", BASE + "/chat/completions/").withApiType("auto");
        ok(request(client, sameBase).get("content").getAsString().equals("remembered"), "Successful preference applies to the canonical base");
        finish(3);
        path(0, BASE + "/chat/completions"); path(1, BASE + "/responses"); path(2, BASE + "/responses");
        ok(opened.get(0).payload().has("messages"), "Auto first attempts Chat Completions");
        ok(opened.get(1).payload().has("input"), "Migration rebuilds a Responses payload");
        for (FakeConnection connection : opened)
            ok(("Bearer " + KEY).equals(connection.headers.get("Authorization")), "Retry preserves authorization on the same host");

        begin(chat("new client"));
        request(new AiClient(), cfg);
        finish(1); path(0, BASE + "/chat/completions");
        begin(chat("different provider"));
        request(client, config("custom2", BASE, "auto"));
        finish(1); path(0, BASE + "/chat/completions");
        begin(chat("different base"));
        request(client, config("custom", BASE + "/different", "auto"));
        finish(1); path(0, BASE + "/different/chat/completions");
        begin(chat("explicit chat"));
        request(client, config("custom", BASE, "chat_completions"));
        finish(1); path(0, BASE + "/chat/completions");

        begin(error(400, MIGRATION + " Use https://other.invalid/v1/responses instead."), complete("same host"));
        request(new AiClient(), cfg);
        finish(2); path(0, BASE + "/chat/completions"); path(1, BASE + "/responses");
    }

    private static void prohibitedAndAmbiguousFallbacks() throws Exception {
        Config automatic = config("custom", BASE, "auto");
        for (int status : new int[]{401, 403, 429, 500}) {
            begin(error(status, MIGRATION));
            IOException error = failure(() -> request(new AiClient(), automatic));
            ok(error.getMessage().contains(Integer.toString(status)), "Failure includes HTTP status");
            finish(1); path(0, BASE + "/chat/completions");
        }
        begin(error(307, MIGRATION));
        failure(() -> request(new AiClient(), automatic));
        finish(1);
        ok(!opened.get(0).getInstanceFollowRedirects(), "Migration never enables redirects");
        begin(new Step(200, "").failure("Connection failed: " + KEY));
        IOException network = failure(() -> request(new AiClient(), automatic));
        ok(!network.getMessage().contains(KEY), "Network failures redact the credential");
        finish(1);

        String[] ambiguous = {
            "Invalid request; try /responses.",
            "The /chat/completions endpoint is disabled.",
            "Both /chat/completions and /responses are supported.",
            "Use /responses instead of /chat/completions for this optional feature.",
            "The model was not found."
        };
        for (String message : ambiguous) {
            begin(error(400, message));
            failure(() -> request(new AiClient(), automatic));
            finish(1);
        }
        String[] malformed = {
            MIGRATION,
            "{\"message\":\"" + MIGRATION + "\"}",
            "{\"error\":\"" + MIGRATION + "\"}",
            "{\"error\":{\"message\":true}}",
            "[{\"error\":{\"message\":\"" + MIGRATION + "\"}}]",
            "{\"error\":{\"message\":\"" + MIGRATION + "\"}} trailing"
        };
        for (String body : malformed) {
            begin(new Step(400, body));
            failure(() -> request(new AiClient(), automatic));
            finish(1);
        }
        begin(error(400, MIGRATION));
        failure(() -> request(new AiClient(), config("custom", BASE, "chat_completions")));
        finish(1); path(0, BASE + "/chat/completions");
        begin(error(400, "The /responses endpoint is disabled; migrate to /chat/completions."));
        failure(() -> request(new AiClient(), config("custom", BASE, "responses")));
        finish(1); path(0, BASE + "/responses");

        begin(error(400, MIGRATION), error(400, MIGRATION));
        failure(() -> request(new AiClient(), automatic));
        finish(2); path(1, BASE + "/responses");
    }

    private static void cancellationAndInvalidResponses() throws Exception {
        Config automatic = config("custom", BASE, "auto");
        begin();
        IOException stopped = failure(() -> new AiClient().request(automatic, messages(), tools(), new AtomicBoolean(true)));
        ok(stopped instanceof InterruptedIOException, "Precancelled request is interrupted");
        finish(0);

        AiClient cancelledClient = new AiClient();
        AtomicBoolean cancelled = new AtomicBoolean();
        begin(error(400, MIGRATION).beforeStatus(cancelledClient::cancel));
        stopped = failure(() -> cancelledClient.request(automatic, messages(), tools(), cancelled));
        ok(stopped instanceof InterruptedIOException && cancelled.get(), "Cancel interrupts before a migration retry");
        finish(1);

        AiClient secondClient = new AiClient();
        AtomicBoolean secondCancelled = new AtomicBoolean();
        begin(error(400, MIGRATION), complete("discard me").beforeStatus(secondClient::cancel));
        stopped = failure(() -> secondClient.request(automatic, messages(), tools(), secondCancelled));
        ok(stopped instanceof InterruptedIOException && secondCancelled.get(), "Cancel interrupts the Responses attempt");
        finish(2);

        String[] invalid = {
            "not JSON",
            "{\"status\":\"incomplete\",\"output\":[{\"type\":\"function_call\",\"call_id\":\"must-not-run\",\"name\":\"inspect_folder\",\"arguments\":\"{}\"}]}",
            "{\"status\":\"failed\",\"output\":[]}",
            "{\"status\":\"completed\",\"output\":[{\"type\":\"function_call\",\"id\":\"not-a-call-id\",\"name\":\"inspect_folder\",\"arguments\":\"{}\"}]}"
        };
        for (String body : invalid) {
            begin(new Step(200, body));
            failure(() -> request(new AiClient(), config("custom", BASE, "responses")));
            finish(1);
        }

        AiClient unlearned = new AiClient();
        begin(error(400, MIGRATION), new Step(200, invalid[1]));
        failure(() -> request(unlearned, automatic));
        finish(2);
        begin(chat("retry preference was not saved"));
        request(unlearned, automatic);
        finish(1); path(0, BASE + "/chat/completions");
    }

    public static void main(String[] args) throws Exception {
        URL.setURLStreamHandlerFactory(protocol -> {
            if (!"https".equals(protocol)) return null;
            return new URLStreamHandler() {
                @Override protected URLConnection openConnection(URL url) {
                    if (pending.isEmpty()) throw new AssertionError("Unscripted HTTPS request: " + url);
                    FakeConnection connection = new FakeConnection(url, pending.removeFirst());
                    opened.add(connection);
                    return connection;
                }
            };
        });
        directResponsesAndTools();
        completeEndpointUrls();
        autoMigrationAndPreference();
        prohibitedAndAmbiguousFallbacks();
        cancellationAndInvalidResponses();
        System.out.println("ResponsesHttpTest: " + checks + " checks passed");
    }
}
