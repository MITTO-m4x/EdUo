package app.eduo.phone;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.util.HashSet;
import java.util.Set;

/** Converts local chat history to stateless Responses requests and back. */
final class ResponsesCodec {
    private static final int MAX_ID = 1024;
    private static final int MAX_ARGUMENTS = 180000;
    private static final int MAX_TEXT = 2 * 1024 * 1024;
    private static final int MAX_ITEMS = 256;
    private static final int MAX_CALLS = 8;

    private ResponsesCodec() { }

    static JsonObject buildPayload(Config cfg, JsonArray canonicalMessages, JsonArray canonicalTools) {
        if (cfg == null || canonicalMessages == null || canonicalMessages.size() == 0)
            throw new IllegalArgumentException("Messages required");
        try {
            JsonObject body = new JsonObject();
            body.addProperty("model", cfg.model);
            body.addProperty("max_output_tokens", cfg.maxOutputTokens);
            if (cfg.temperature != null) body.addProperty("temperature", cfg.temperature);
            body.addProperty("store", false);
            body.addProperty("stream", false);
            JsonArray include = new JsonArray();
            include.add("reasoning.encrypted_content");
            body.add("include", include);
            JsonArray input = new JsonArray();
            Set<String> callIds = new HashSet<>();
            for (JsonElement value : canonicalMessages) {
                JsonObject message = object(value);
                String role = string(message, "role");
                if ("assistant".equals(role) && message.has("_responses_output")) {
                    Parsed nativeReply = parseOutput(array(message.get("_responses_output")));
                    for (JsonElement call : nativeReply.calls)
                        unique(callIds, string(call.getAsJsonObject(), "id"));
                    for (JsonElement item : nativeReply.output) input.add(item.deepCopy());
                    continue;
                }
                if ("tool".equals(role)) {
                    JsonObject result = new JsonObject();
                    result.addProperty("type", "function_call_output");
                    result.addProperty("call_id", id(message, "tool_call_id"));
                    result.addProperty("output", content(message));
                    input.add(result);
                } else if ("system".equals(role) || "developer".equals(role) || "user".equals(role)) {
                    input.add(inputMessage(role, content(message)));
                } else if ("assistant".equals(role)) {
                    String text = content(message);
                    if (!text.isEmpty()) input.add(inputMessage(role, text));
                    if (message.has("tool_calls") && !message.get("tool_calls").isJsonNull()) {
                        JsonArray calls = array(message.get("tool_calls"));
                        if (calls.size() > MAX_CALLS) throw malformed();
                        for (JsonElement entry : calls) {
                            JsonObject call = object(entry);
                            if (!"function".equals(string(call, "type"))) throw malformed();
                            JsonObject fn = object(call.get("function"));
                            String callId = id(call, "id");
                            unique(callIds, callId);
                            JsonObject nativeCall = new JsonObject();
                            nativeCall.addProperty("type", "function_call");
                            nativeCall.addProperty("call_id", callId);
                            nativeCall.addProperty("name", name(fn));
                            nativeCall.addProperty("arguments", arguments(fn));
                            input.add(nativeCall);
                        }
                    }
                } else throw malformed();
            }
            if (input.size() == 0) throw malformed();
            body.add("input", input);
            if (canonicalTools != null && cfg.supportsTools() && canonicalTools.size() > 0) {
                JsonArray definitions = new JsonArray();
                Set<String> names = new HashSet<>();
                for (JsonElement value : canonicalTools) {
                    JsonObject tool = object(value);
                    if (!"function".equals(string(tool, "type"))) throw malformed();
                    JsonObject fn = object(tool.get("function"));
                    String functionName = name(fn);
                    unique(names, functionName);
                    JsonObject definition = new JsonObject();
                    definition.addProperty("type", "function");
                    definition.addProperty("name", functionName);
                    if (fn.has("description")) definition.addProperty("description", string(fn, "description"));
                    if (fn.has("parameters")) definition.add("parameters", object(fn.get("parameters")).deepCopy());
                    // The app's schemas intentionally have optional properties.
                    definition.addProperty("strict", false);
                    definitions.add(definition);
                }
                body.add("tools", definitions);
                body.addProperty("tool_choice", "auto");
            }
            return body;
        } catch (IOException | IllegalStateException | NullPointerException e) {
            throw new IllegalArgumentException("Conversation contains invalid Responses history or tools.");
        }
    }

    static JsonObject parseResponse(JsonObject response) throws IOException {
        try {
            if (response == null || !"completed".equals(string(response, "status"))
                    || nonNull(response, "error") || nonNull(response, "incomplete_details"))
                throw new IOException("Responses API did not complete; no tools were executed.");
            Parsed parsed = parseOutput(array(response.get("output")));
            JsonObject assistant = new JsonObject();
            assistant.addProperty("role", "assistant");
            assistant.addProperty("content", parsed.text.toString());
            if (parsed.calls.size() > 0) assistant.add("tool_calls", parsed.calls);
            assistant.add("_responses_output", parsed.output);
            return assistant;
        } catch (IllegalArgumentException | IllegalStateException | NullPointerException e) {
            throw malformed();
        }
    }

    private static Parsed parseOutput(JsonArray output) throws IOException {
        if (output.size() == 0 || output.size() > MAX_ITEMS) throw malformed();
        Parsed parsed = new Parsed();
        Set<String> itemIds = new HashSet<>(), callIds = new HashSet<>();
        boolean refusal = false;
        for (JsonElement value : output) {
            JsonObject item = object(value);
            if (item.has("id")) unique(itemIds, id(item, "id"));
            if (item.has("status") && !"completed".equals(string(item, "status")))
                throw new IOException("Responses API returned an unfinished item; no tools were executed.");
            String type = string(item, "type");
            if ("message".equals(type)) {
                if (!"assistant".equals(string(item, "role"))) throw malformed();
                JsonArray blocks = array(item.get("content"));
                if (blocks.size() == 0) throw malformed();
                for (JsonElement blockValue : blocks) {
                    JsonObject block = object(blockValue);
                    String blockType = string(block, "type");
                    if ("output_text".equals(blockType)) append(parsed.text, string(block, "text"));
                    else if ("refusal".equals(blockType)) {
                        String text = string(block, "refusal");
                        if (text.trim().isEmpty()) throw malformed();
                        append(parsed.text, text);
                        refusal = true;
                    } else throw malformed();
                }
                parsed.output.add(item.deepCopy());
            } else if ("function_call".equals(type)) {
                String callId = id(item, "call_id");
                unique(callIds, callId);
                String functionName = name(item), raw = arguments(item);
                if (parsed.calls.size() >= MAX_CALLS) throw malformed();
                JsonObject fn = new JsonObject();
                fn.addProperty("name", functionName);
                fn.addProperty("arguments", raw);
                JsonObject call = new JsonObject();
                call.addProperty("id", callId);
                call.addProperty("type", "function");
                call.add("function", fn);
                parsed.calls.add(call);
                parsed.output.add(item.deepCopy());
            } else if ("reasoning".equals(type)) {
                validateReasoningText(item, "summary", "summary_text");
                validateReasoningText(item, "content", "reasoning_text");
                if (nonNull(item, "encrypted_content")) {
                    String encrypted = string(item, "encrypted_content");
                    if (encrypted.isEmpty() || encrypted.length() > MAX_TEXT) throw malformed();
                    JsonObject replay = new JsonObject();
                    replay.addProperty("type", "reasoning");
                    if (item.has("id")) replay.add("id", item.get("id").deepCopy());
                    if (item.has("status")) replay.add("status", item.get("status").deepCopy());
                    replay.add("summary", new JsonArray());
                    replay.addProperty("encrypted_content", encrypted);
                    parsed.output.add(replay);
                }
            } else {
                // Hosted tools and custom tools are outside this client's execution protocol.
                throw new IOException("Responses API returned an unsupported output type; no tools were executed.");
            }
        }
        if (refusal && parsed.calls.size() > 0)
            throw new IOException("Responses API declined the tool request; no tools were executed.");
        if (parsed.text.toString().trim().isEmpty() && parsed.calls.size() == 0)
            throw new IOException("Responses API returned an empty response.");
        return parsed;
    }

    private static void validateReasoningText(JsonObject item, String key, String type) throws IOException {
        if (!nonNull(item, key)) return;
        for (JsonElement value : array(item.get(key))) {
            JsonObject block = object(value);
            if (!type.equals(string(block, "type"))) throw malformed();
            string(block, "text");
        }
    }

    private static JsonObject inputMessage(String role, String text) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", text);
        return message;
    }

    private static String content(JsonObject message) throws IOException {
        return !nonNull(message, "content") ? "" : string(message, "content");
    }

    private static String name(JsonObject object) throws IOException {
        String name = string(object, "name");
        if (!name.matches("[A-Za-z0-9_-]{1,64}")) throw malformed();
        return name;
    }

    private static String id(JsonObject object, String key) throws IOException {
        String id = string(object, key);
        if (id.isEmpty() || id.length() > MAX_ID) throw malformed();
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c))
                throw malformed();
        }
        return id;
    }

    private static String arguments(JsonObject function) throws IOException {
        String raw = string(function, "arguments");
        if (raw.isEmpty() || raw.length() > MAX_ARGUMENTS) throw malformed();
        // JsonParser is lenient; use the strict reader before allowing execution.
        try (JsonReader reader = new JsonReader(new StringReader(raw))) {
            reader.setLenient(false);
            if (reader.peek() != JsonToken.BEGIN_OBJECT) throw malformed();
            readValue(reader, 0);
            if (reader.peek() != JsonToken.END_DOCUMENT) throw malformed();
        } catch (IllegalStateException | NumberFormatException e) {
            throw malformed();
        } catch (IOException e) {
            throw malformed();
        }
        return raw;
    }

    private static void readValue(JsonReader reader, int depth) throws IOException {
        if (depth > 64) throw malformed();
        switch (reader.peek()) {
            case BEGIN_OBJECT:
                reader.beginObject();
                Set<String> keys = new HashSet<>();
                while (reader.hasNext()) {
                    if (!keys.add(reader.nextName())) throw malformed();
                    readValue(reader, depth + 1);
                }
                reader.endObject();
                break;
            case BEGIN_ARRAY:
                reader.beginArray();
                while (reader.hasNext()) readValue(reader, depth + 1);
                reader.endArray();
                break;
            case STRING: case NUMBER: reader.nextString(); break;
            case BOOLEAN: reader.nextBoolean(); break;
            case NULL: reader.nextNull(); break;
            default: throw malformed();
        }
    }

    private static JsonObject object(JsonElement value) throws IOException {
        if (value == null || !value.isJsonObject()) throw malformed();
        return value.getAsJsonObject();
    }

    private static JsonArray array(JsonElement value) throws IOException {
        if (value == null || !value.isJsonArray()) throw malformed();
        return value.getAsJsonArray();
    }

    private static String string(JsonObject object, String key) throws IOException {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
            throw malformed();
        return value.getAsString();
    }

    private static boolean nonNull(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull();
    }

    private static void unique(Set<String> values, String value) throws IOException {
        if (!values.add(value)) throw malformed();
    }

    private static void append(StringBuilder text, String value) throws IOException {
        if (text.length() + value.length() > MAX_TEXT) throw malformed();
        if (!value.isEmpty()) {
            if (text.length() > 0) text.append('\n');
            text.append(value);
        }
    }

    private static IOException malformed() {
        return new IOException("Responses API returned malformed output; no tools were executed.");
    }

    private static final class Parsed {
        final StringBuilder text = new StringBuilder();
        final JsonArray calls = new JsonArray();
        final JsonArray output = new JsonArray();
    }
}
