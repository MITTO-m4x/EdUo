package app.eduo.phone;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;

/** GET-only, bounded provider model discovery. A client permits one request at a time. */
public final class ModelCatalogClient {
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_MODELS = 1000;
    private static final int MAX_PAGES = 4;
    private static final int MAX_ID = 512;
    private static final int MAX_TEXT = 240;
    private static final int MAX_TOKEN = 8192;
    private final Object lock = new Object();
    private boolean running;
    private AtomicBoolean activeCancelled;
    private HttpsURLConnection activeConnection;

    public static final class Model {
        public final String id;
        public final String name;
        public final String description;

        public Model(String id, String name, String description) {
            this.id = id;
            this.name = name;
            this.description = description;
        }
    }

    /** Cancels the current request, including a blocked connection, without affecting later calls. */
    public void cancel() {
        HttpsURLConnection connection;
        synchronized (lock) {
            if (activeCancelled != null) activeCancelled.set(true);
            connection = activeConnection;
        }
        if (connection != null) connection.disconnect();
    }

    public List<Model> fetch(Config cfg, AtomicBoolean cancelled) throws Exception {
        AtomicBoolean flag = cancelled == null ? new AtomicBoolean() : cancelled;
        synchronized (lock) {
            if (running) throw new IllegalStateException("Model discovery is already active.");
            running = true;
            activeCancelled = flag;
        }
        try {
            checkCancelled(flag);
            if (cfg == null) throw new IllegalArgumentException("Missing provider configuration.");
            cfg.validateForStorage();
            String protocol = cfg.protocol();
            if ("demo".equals(protocol)) throw new IOException("Offline demo has no remote model catalog.");
            if (!"openai".equals(protocol) && !"claude".equals(protocol)
                    && !"gemini".equals(protocol)) {
                throw new IOException("Unsupported model catalog protocol.");
            }
            if (ProviderCatalog.get(cfg.provider).requiresKey && cfg.apiKey.isEmpty()) {
                throw new IllegalArgumentException("Enter an API key before fetching models.");
            }
            String base = validatedBase(cfg.apiBaseUrl());
            Map<String, Model> models = new LinkedHashMap<>();
            String token = "";
            for (int page = 0; page < MAX_PAGES; page++) {
                checkCancelled(flag);
                String endpoint = base + "/models";
                if ("gemini".equals(protocol)) {
                    endpoint += "?pageSize=1000";
                    if (!token.isEmpty()) endpoint += "&pageToken=" + encode(token);
                } else if ("claude".equals(protocol)) {
                    endpoint += "?limit=1000";
                    if (!token.isEmpty()) endpoint += "&after_id=" + encode(token);
                }
                JsonObject root = request(cfg, protocol, endpoint, flag);
                for (Model model : parse(protocol, root)) {
                    if (!models.containsKey(model.id)) models.put(model.id, model);
                    if (models.size() == MAX_MODELS) break;
                }
                checkCancelled(flag);
                if (models.size() == MAX_MODELS || "openai".equals(protocol)) break;
                String next = "";
                if ("gemini".equals(protocol)) next = string(root, "nextPageToken");
                else if (bool(root, "has_more")) next = string(root, "last_id");
                if (next.isEmpty() || next.equals(token)) break;
                if (next.length() > MAX_TOKEN) throw new IOException("Model pagination token is too long.");
                token = next;
            }
            checkCancelled(flag);
            return immutableSorted(models);
        } catch (Exception error) {
            if (flag.get() || Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("Model discovery cancelled.");
            }
            String key = cfg == null ? "" : cfg.apiKey;
            throw new IOException(safeError(error.getMessage(), key));
        } finally {
            synchronized (lock) {
                activeConnection = null;
                activeCancelled = null;
                running = false;
            }
        }
    }

    private JsonObject request(Config cfg, String protocol, String endpoint, AtomicBoolean flag)
            throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection) new URI(endpoint).toURL().openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(timeoutMillis(cfg.connectTimeoutSeconds));
            connection.setReadTimeout(timeoutMillis(cfg.readTimeoutSeconds));
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            if ("claude".equals(protocol)) {
                connection.setRequestProperty("x-api-key", cfg.apiKey);
                connection.setRequestProperty("anthropic-version", "2023-06-01");
            } else if ("gemini".equals(protocol)) {
                connection.setRequestProperty("x-goog-api-key", cfg.apiKey);
            } else if (!cfg.apiKey.isEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer " + cfg.apiKey);
            }
            synchronized (lock) {
                checkCancelled(flag);
                activeConnection = connection;
            }
            int status = connection.getResponseCode();
            checkCancelled(flag);
            if (status < 200 || status >= 300) {
                // Deliberately never echo a response body, Location, or server-controlled status text.
                InputStream error = connection.getErrorStream();
                if (error != null) error.close();
                throw new IOException("Model catalog returned HTTP " + status + ".");
            }
            if (connection.getContentLengthLong() > MAX_RESPONSE_BYTES) {
                throw new IOException("Model catalog response exceeds 2 MiB.");
            }
            byte[] bytes;
            try (InputStream input = connection.getInputStream();
                    ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    checkCancelled(flag);
                    if (output.size() > MAX_RESPONSE_BYTES - count) {
                        throw new IOException("Model catalog response exceeds 2 MiB.");
                    }
                    output.write(buffer, 0, count);
                }
                bytes = output.toByteArray();
            }
            checkCancelled(flag);
            try {
                JsonElement value = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
                if (!value.isJsonObject()) throw new IOException("Model catalog returned invalid JSON.");
                return value.getAsJsonObject();
            } catch (RuntimeException invalid) {
                throw new IOException("Model catalog returned invalid JSON.");
            }
        } finally {
            synchronized (lock) {
                if (activeConnection == connection) activeConnection = null;
            }
            connection.disconnect();
        }
    }

    /** Pure parser: validates provider IDs, keeps first duplicate, and never infers capabilities. */
    static List<Model> parse(String protocol, JsonObject root) {
        if (!"openai".equals(protocol) && !"claude".equals(protocol)
                && !"gemini".equals(protocol) && !"custom".equals(protocol)
                && !"compatible".equals(protocol)) {
            throw new IllegalArgumentException("Unsupported model catalog protocol.");
        }
        boolean gemini = "gemini".equals(protocol);
        Map<String, Model> models = new LinkedHashMap<>();
        JsonElement entries = root == null ? null : root.get(gemini ? "models" : "data");
        if (entries == null || !entries.isJsonArray()) {
            throw new IllegalArgumentException("Model catalog is missing its model list.");
        }
        for (JsonElement entry : entries.getAsJsonArray()) {
            if (!entry.isJsonObject()) continue;
            JsonObject model = entry.getAsJsonObject();
            if (gemini && model.has("supportedGenerationMethods")) {
                JsonElement methods = model.get("supportedGenerationMethods");
                if (methods.isJsonArray() && !containsGenerateContent(methods.getAsJsonArray())) continue;
            }
            String id = string(model, gemini ? "name" : "id");
            if (gemini && id.startsWith("models/")) id = id.substring("models/".length());
            if (!validId(id) || models.containsKey(id)) continue;
            String name = string(model, gemini ? "displayName"
                    : "claude".equals(protocol) ? "display_name" : "name");
            name = safeText(name);
            if (name.isEmpty()) name = id;
            String description = safeText(string(model, "description"));
            models.put(id, new Model(id, name, description));
            if (models.size() == MAX_MODELS) break;
        }
        return immutableSorted(models);
    }

    private static boolean containsGenerateContent(JsonArray methods) {
        for (JsonElement method : methods) {
            if (method.isJsonPrimitive() && method.getAsJsonPrimitive().isString()
                    && "generateContent".equals(method.getAsString())) return true;
        }
        return false;
    }

    private static List<Model> immutableSorted(Map<String, Model> models) {
        List<Model> result = new ArrayList<>(models.values());
        Collections.sort(result, new Comparator<Model>() {
            @Override public int compare(Model a, Model b) {
                int order = String.CASE_INSENSITIVE_ORDER.compare(a.id, b.id);
                return order == 0 ? a.id.compareTo(b.id) : order;
            }
        });
        return Collections.unmodifiableList(result);
    }

    private static boolean validId(String value) {
        if (value.isEmpty() || value.length() > MAX_ID) return false;
        for (int i = 0; i < value.length(); ) {
            int c = value.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c)
                    || Character.getType(c) == Character.FORMAT
                    || Character.getType(c) == Character.SURROGATE) return false;
        }
        return true;
    }

    private static String safeText(String value) {
        StringBuilder safe = new StringBuilder();
        for (int i = 0; i < value.length() && safe.length() < MAX_TEXT; ) {
            int c = value.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                    || Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                if (safe.length() > 0 && safe.charAt(safe.length() - 1) != ' ') safe.append(' ');
            } else if (Character.getType(c) != Character.SURROGATE
                    && safe.length() + Character.charCount(c) <= MAX_TEXT) {
                safe.appendCodePoint(c);
            }
        }
        return safe.toString().trim();
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : "";
    }

    private static boolean bool(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                && value.getAsBoolean();
    }

    private static int timeoutMillis(int seconds) {
        return Math.max(1, Math.min(300, seconds)) * 1000;
    }

    private static void checkCancelled(AtomicBoolean cancelled) throws InterruptedIOException {
        if (cancelled.get() || Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("Model discovery cancelled.");
        }
    }

    private static String encode(String token) throws Exception {
        return URLEncoder.encode(token, "UTF-8").replace("+", "%20");
    }

    private static String validatedBase(String base) throws Exception {
        URI uri = new URI(base);
        int port = uri.getPort();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.isOpaque() || uri.getHost() == null
                || uri.getHost().isEmpty() || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || port == 0 || port < -1 || port > 65535) {
            throw new IllegalArgumentException("Use an HTTPS API base URL without credentials, query, or fragment.");
        }
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base;
    }

    private static String safeError(String message, String key) {
        String value = message == null || message.isEmpty() ? "Model discovery failed." : message;
        if (key != null && !key.isEmpty()) value = value.replace(key, "[redacted]");
        value = safeText(value);
        return value.length() <= 400 ? value : value.substring(0, 400);
    }
}
