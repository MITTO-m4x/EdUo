package app.eduo.phone;

import com.google.gson.*;
import java.io.IOException;

/** Offline fixtures only: replay tokens are deliberately opaque test data. */
public final class ResponsesCodecTest {
    private static int checks;

    private static void ok(boolean condition) {
        if (!condition) throw new AssertionError("Responses codec check " + checks);
        checks++;
    }

    private static JsonObject obj(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
    private static JsonArray array(String json) { return JsonParser.parseString(json).getAsJsonArray(); }
    private static Config config() {
        return new Config("openai", "opaque-key-fixture", "test-model", "https://opaque-profile.example/v1",
                1234, 30, 90, null, "opaque-owner-setting");
    }
    private static JsonArray history() {
        return array("[{\"role\":\"system\",\"content\":\"Follow local rules.\",\"_profile\":\"opaque-profile-fixture\"},"
                + "{\"role\":\"user\",\"content\":\"Hello\",\"_provider_content\":{\"ignored\":true}}]");
    }
    private static JsonObject response(JsonObject... items) {
        JsonObject response = new JsonObject();
        response.addProperty("status", "completed");
        JsonArray output = new JsonArray();
        for (JsonObject item : items) output.add(item);
        response.add("output", output);
        return response;
    }
    private static JsonObject message(String id, String text) {
        JsonObject item = obj("{\"type\":\"message\",\"role\":\"assistant\",\"status\":\"completed\",\"content\":[]}");
        item.addProperty("id", id);
        JsonObject block = new JsonObject();
        block.addProperty("type", "output_text"); block.addProperty("text", text);
        block.add("annotations", new JsonArray());
        item.getAsJsonArray("content").add(block);
        return item;
    }
    private static JsonObject call(String itemId, String callId, String name, String arguments) {
        JsonObject item = new JsonObject();
        item.addProperty("type", "function_call");
        if (itemId != null) item.addProperty("id", itemId);
        item.addProperty("call_id", callId); item.addProperty("name", name);
        item.addProperty("arguments", arguments);
        return item;
    }
    private static JsonObject reasoning(String id, String encrypted) {
        JsonObject item = obj("{\"type\":\"reasoning\",\"status\":\"completed\","
                + "\"summary\":[{\"type\":\"summary_text\",\"text\":\"opaque-summary-fixture\"}],"
                + "\"content\":[{\"type\":\"reasoning_text\",\"text\":\"opaque-content-fixture\"}]}");
        item.addProperty("id", id);
        if (encrypted != null) item.addProperty("encrypted_content", encrypted);
        return item;
    }
    private static JsonObject tool(String id, String text) {
        JsonObject tool = new JsonObject();
        tool.addProperty("role", "tool"); tool.addProperty("tool_call_id", id);
        tool.addProperty("content", text); tool.addProperty("name", "device_info");
        tool.addProperty("_profile", "opaque-tool-profile");
        return tool;
    }
    private static JsonObject rejects(JsonObject response) {
        try {
            ResponsesCodec.parseResponse(response);
            throw new AssertionError("Accepted invalid Responses fixture");
        } catch (IOException expected) {
            ok(expected.getMessage() != null && !expected.getMessage().contains("opaque-error-fixture"));
        }
        return response;
    }
    private static void rejectsBuild(JsonArray messages, JsonArray tools) {
        try {
            ResponsesCodec.buildPayload(config(), messages, tools);
            throw new AssertionError("Accepted invalid Responses history fixture");
        } catch (IllegalArgumentException expected) { checks++; }
    }
    private static String repeat(char value, int count) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < count; i++) out.append(value);
        return out.toString();
    }
    private static JsonObject firstCall(JsonObject reply) {
        return reply.getAsJsonArray("tool_calls").get(0).getAsJsonObject();
    }

    public static void main(String[] args) throws Exception {
        payloadFixtures();
        replayFixtures();
        responseFixtures();
        malformedFixtures();
        malformedHistoryFixtures();
        System.out.println("ResponsesCodecTest: " + checks + " checks passed");
    }

    private static void payloadFixtures() {
        JsonArray messages = history(), tools = ToolExecutor.definitions();
        JsonArray originalMessages = messages.deepCopy(), originalTools = tools.deepCopy();
        JsonObject body = ResponsesCodec.buildPayload(config(), messages, tools);
        ok(body.get("model").getAsString().equals("test-model"));
        ok(body.get("max_output_tokens").getAsInt() == 1234);
        ok(!body.get("store").getAsBoolean() && !body.get("stream").getAsBoolean());
        ok(body.getAsJsonArray("include").equals(array("[\"reasoning.encrypted_content\"]")));
        ok(!body.has("temperature") && !body.has("messages") && !body.has("max_tokens")
                && !body.has("max_completion_tokens") && !body.has("previous_response_id"));
        JsonArray input = body.getAsJsonArray("input");
        ok(input.size() == 2);
        ok(input.get(0).getAsJsonObject().get("role").getAsString().equals("system"));
        ok(input.get(0).getAsJsonObject().get("content").getAsString().equals("Follow local rules."));
        ok(input.get(1).getAsJsonObject().get("content").getAsString().equals("Hello"));
        String wire = body.toString();
        for (String forbidden : new String[]{"opaque-key-fixture", "opaque-profile.example", "opaque-owner-setting",
                "opaque-profile-fixture", "_provider_content", "apiKey", "baseUrl", "connectTimeout", "readTimeout"})
            ok(!wire.contains(forbidden));
        JsonArray flattened = body.getAsJsonArray("tools");
        ok(flattened.size() == tools.size());
        for (int i = 0; i < tools.size(); i++) {
            JsonObject def = flattened.get(i).getAsJsonObject();
            JsonObject source = tools.get(i).getAsJsonObject().getAsJsonObject("function");
            ok(def.get("type").getAsString().equals("function") && !def.has("function"));
            ok(def.get("name").equals(source.get("name")) && def.get("description").equals(source.get("description")));
            ok(!def.get("strict").getAsBoolean() && def.get("parameters").equals(source.get("parameters")));
        }
        ok(body.get("tool_choice").getAsString().equals("auto"));
        ok(messages.equals(originalMessages) && tools.equals(originalTools));
        input.get(0).getAsJsonObject().addProperty("content", "changed");
        flattened.get(0).getAsJsonObject().getAsJsonObject("parameters").addProperty("changed", true);
        ok(messages.equals(originalMessages) && tools.equals(originalTools));

        Config warm = new Config("openai", "k", "m", "https://example.com/v1", 512, 20, 60, 0.3, "");
        JsonObject noTools = ResponsesCodec.buildPayload(warm, history(), null);
        ok(noTools.get("temperature").getAsDouble() == 0.3 && !noTools.has("tools") && !noTools.has("tool_choice"));
        JsonArray optional = array("[{\"type\":\"function\",\"function\":{\"name\":\"sample\",\"strict\":true,"
                + "\"parameters\":{\"type\":\"object\",\"properties\":{\"required_field\":{\"type\":\"string\"},"
                + "\"optional_field\":{\"type\":\"number\",\"default\":1}},\"required\":[\"required_field\"]}}}]");
        JsonObject def = ResponsesCodec.buildPayload(config(), history(), optional).getAsJsonArray("tools").get(0).getAsJsonObject();
        ok(!def.get("strict").getAsBoolean());
        ok(def.getAsJsonObject("parameters").getAsJsonArray("required").size() == 1);
        ok(!def.getAsJsonObject("parameters").has("additionalProperties"));
        ok(optional.get(0).getAsJsonObject().getAsJsonObject("function").get("strict").getAsBoolean());

        JsonArray old = history();
        old.add(obj("{\"role\":\"assistant\",\"content\":\"Checking\",\"_provider_content\":[\"ignored\"],"
                + "\"tool_calls\":[{\"id\":\"old_call\",\"type\":\"function\",\"function\":{\"name\":\"device_info\",\"arguments\":\"{}\"}}]}"));
        old.add(tool("old_call", "{\"ok\":true}"));
        old.add(obj("{\"role\":\"assistant\",\"content\":null,\"tool_calls\":[]}"));
        JsonArray legacy = ResponsesCodec.buildPayload(config(), old, new JsonArray()).getAsJsonArray("input");
        ok(legacy.size() == 5 && legacy.get(2).getAsJsonObject().get("content").getAsString().equals("Checking"));
        JsonObject oldCall = legacy.get(3).getAsJsonObject(), oldResult = legacy.get(4).getAsJsonObject();
        ok(oldCall.get("type").getAsString().equals("function_call") && !oldCall.has("id"));
        ok(oldCall.get("call_id").getAsString().equals("old_call") && oldCall.get("arguments").getAsString().equals("{}"));
        ok(oldResult.get("type").getAsString().equals("function_call_output")
                && oldResult.get("call_id").getAsString().equals("old_call")
                && oldResult.get("output").getAsString().equals("{\"ok\":true}"));
        ok(!legacy.toString().contains("opaque-tool-profile") && !legacy.toString().contains("_provider_content"));
    }

    private static void replayFixtures() throws Exception {
        JsonObject nativeMessage = message("msg_1", "Checking the device.");
        nativeMessage.addProperty("phase", "commentary");
        JsonObject roundOne = response(reasoning("rs_1", "opaque-encrypted-1"), nativeMessage,
                call("fc_item_1", "call_1", "device_info", "{}"));
        JsonObject original = roundOne.deepCopy();
        JsonObject assistantOne = ResponsesCodec.parseResponse(roundOne);
        ok(roundOne.equals(original));
        ok(assistantOne.get("role").getAsString().equals("assistant"));
        ok(assistantOne.get("content").getAsString().equals("Checking the device."));
        ok(firstCall(assistantOne).get("id").getAsString().equals("call_1"));
        ok(firstCall(assistantOne).getAsJsonObject("function").get("arguments").getAsString().equals("{}"));
        JsonArray replayOne = assistantOne.getAsJsonArray("_responses_output");
        ok(replayOne.size() == 3 && replayOne.get(1).equals(nativeMessage));
        ok(replayOne.get(0).getAsJsonObject().getAsJsonArray("summary").size() == 0);
        ok(!replayOne.get(0).getAsJsonObject().has("content"));
        ok(!assistantOne.toString().contains("opaque-summary-fixture")
                && !assistantOne.toString().contains("opaque-content-fixture"));
        ok(replayOne.get(0).getAsJsonObject().get("encrypted_content").getAsString().equals("opaque-encrypted-1"));
        roundOne.getAsJsonArray("output").get(1).getAsJsonObject().addProperty("id", "changed-source");
        ok(replayOne.get(1).getAsJsonObject().get("id").getAsString().equals("msg_1"));

        JsonArray messages = history();
        // Native metadata is authoritative, so canonical fields are never replayed twice.
        assistantOne.addProperty("content", "opaque-canonical-shadow");
        firstCall(assistantOne).getAsJsonObject("function").addProperty("arguments", "{\"shadow\":true}");
        messages.add(assistantOne); messages.add(tool("call_1", "{\"ok\":true}"));
        JsonObject assistantTwo = ResponsesCodec.parseResponse(response(reasoning("rs_2", "opaque-encrypted-2"),
                call("fc_item_2", "call_2", "read_text", "{\"path\":\"a.txt\",\"options\":[1,true,null,{\"mode\":\"r\"}]}"),
                call("fc_item_3", "call_3", "device_info", "{}")));
        messages.add(assistantTwo); messages.add(tool("call_2", "{\"ok\":true,\"text\":\"sample\"}"));
        messages.add(tool("call_3", "{\"ok\":false,\"error\":\"denied\"}"));
        messages.add(ResponsesCodec.parseResponse(response(message("msg_final", "Done."))));
        messages.add(obj("{\"role\":\"user\",\"content\":\"Continue\"}"));
        JsonArray originalHistory = messages.deepCopy();
        JsonArray replay = ResponsesCodec.buildPayload(config(), messages, ToolExecutor.definitions()).getAsJsonArray("input");
        ok(replay.size() == 13);
        ok(replay.get(2).getAsJsonObject().get("id").getAsString().equals("rs_1"));
        ok(replay.get(3).equals(original.getAsJsonArray("output").get(1)));
        ok(replay.get(4).getAsJsonObject().get("id").getAsString().equals("fc_item_1"));
        ok(replay.get(4).getAsJsonObject().get("call_id").getAsString().equals("call_1"));
        ok(replay.get(5).getAsJsonObject().get("call_id").getAsString().equals("call_1"));
        ok(replay.get(6).getAsJsonObject().get("id").getAsString().equals("rs_2"));
        ok(replay.get(7).getAsJsonObject().get("call_id").getAsString().equals("call_2"));
        ok(replay.get(8).getAsJsonObject().get("call_id").getAsString().equals("call_3"));
        ok(replay.get(9).getAsJsonObject().get("call_id").getAsString().equals("call_2"));
        ok(replay.get(10).getAsJsonObject().get("call_id").getAsString().equals("call_3"));
        ok(replay.get(11).getAsJsonObject().get("type").getAsString().equals("message"));
        ok(replay.get(12).getAsJsonObject().get("content").getAsString().equals("Continue"));
        ok(!replay.toString().contains("opaque-canonical-shadow") && !replay.toString().contains("shadow"));
        ok(messages.equals(originalHistory));
        replay.get(2).getAsJsonObject().addProperty("encrypted_content", "changed-payload");
        replay.get(3).getAsJsonObject().getAsJsonArray("content").get(0).getAsJsonObject().addProperty("text", "changed-payload");
        ok(messages.equals(originalHistory));
    }

    private static void responseFixtures() throws Exception {
        JsonObject plain = response(message("msg_plain", "Hello"));
        plain.add("error", JsonNull.INSTANCE); plain.add("incomplete_details", JsonNull.INSTANCE);
        JsonObject parsed = ResponsesCodec.parseResponse(plain);
        ok(parsed.get("content").getAsString().equals("Hello") && !parsed.has("tool_calls"));
        JsonObject multi = message("msg_multi", "First");
        multi.getAsJsonArray("content").add(obj("{\"type\":\"output_text\",\"text\":\"Second\"}"));
        ok(ResponsesCodec.parseResponse(response(multi, message("msg_next", "Third"))).get("content").getAsString().equals("First\nSecond\nThird"));
        JsonObject refusal = message("msg_refusal", "");
        refusal.add("content", array("[{\"type\":\"refusal\",\"refusal\":\"I cannot do that.\"}]"));
        ok(ResponsesCodec.parseResponse(response(refusal)).get("content").getAsString().equals("I cannot do that."));
        JsonObject noEncrypted = reasoning("rs_unencrypted", null);
        parsed = ResponsesCodec.parseResponse(response(noEncrypted, message("msg_visible", "Visible reply")));
        ok(parsed.getAsJsonArray("_responses_output").size() == 1);
        ok(parsed.get("content").getAsString().equals("Visible reply"));
        JsonObject onlyCall = ResponsesCodec.parseResponse(response(call(null, "call_no_item", "device_info", " { } \n")));
        ok(onlyCall.get("content").getAsString().isEmpty());
        ok(firstCall(onlyCall).get("id").getAsString().equals("call_no_item"));
        JsonObject boundary = ResponsesCodec.parseResponse(response(call("fc_boundary", repeat('i', 1024), repeat('n', 64), "{}")));
        ok(firstCall(boundary).get("id").getAsString().length() == 1024);
    }

    private static void malformedFixtures() {
        rejects(null);
        rejects(obj("{}")); rejects(obj("{\"status\":null,\"output\":[]}"));
        rejects(obj("{\"status\":1,\"output\":[]}"));
        for (String status : new String[]{"incomplete", "in_progress", "queued", "failed", "cancelled", "unknown"}) {
            JsonObject invalid = response(call("fc_status", "call_status", "device_info", "{}"));
            invalid.addProperty("status", status); rejects(invalid);
        }
        JsonObject invalid = response(message("msg_error", "opaque-error-fixture"));
        invalid.add("error", obj("{\"message\":\"opaque-error-fixture\"}")); rejects(invalid);
        invalid = response(call("fc_incomplete", "call_incomplete", "device_info", "{}"));
        invalid.add("incomplete_details", obj("{\"reason\":\"max_output_tokens\"}")); rejects(invalid);
        for (String shape : new String[]{"null", "{}", "1", "\"text\"", "[]", "[null]", "[[]]", "[1]"})
            rejects(obj("{\"status\":\"completed\",\"output\":" + shape + "}"));
        rejects(response(reasoning("rs_only", "opaque-encrypted-only")));
        rejects(response(message("msg_empty", " \n")));
        for (String type : new String[]{"web_search_call", "custom_tool_call", "computer_call", "function_call_output", "future_tool"}) {
            invalid = call("fc_unknown", "call_unknown", "device_info", "{}");
            invalid.addProperty("type", type);
            rejects(response(call("fc_first", "call_first", "device_info", "{}"), invalid));
        }
        for (String field : new String[]{"type", "call_id", "name", "arguments"}) {
            invalid = call("fc_missing", "call_missing", "device_info", "{}"); invalid.remove(field);
            rejects(response(invalid));
            invalid = call("fc_null", "call_null", "device_info", "{}"); invalid.add(field, JsonNull.INSTANCE);
            rejects(response(invalid));
        }
        for (String badId : new String[]{"", "bad id", "bad\nid", "bad\u0000id", repeat('i', 1025)}) {
            rejects(response(call("fc_badid", badId, "device_info", "{}")));
            invalid = call(badId, "call_baditem", "device_info", "{}"); rejects(response(invalid));
        }
        for (String badName : new String[]{"", "bad name", "bad.name", repeat('n', 65)})
            rejects(response(call("fc_badname", "call_badname", badName, "{}")));
        for (String badArgs : new String[]{"", " ", "null", "[]", "1", "\"string\"", "{", "{x:1}", "{'x':1}",
                "{\"x\":1,\"x\":2}", "{\"x\":NaN}", "{/*comment*/}", "{} {}", "{}trailing", "{\"x\":[1,]}",
                "{\"x\":\"" + repeat('x', 180000) + "\"}", "{\"x\":" + repeat('[', 66) + "0" + repeat(']', 66) + "}"})
            rejects(response(call("fc_badargs", "call_badargs", "device_info", badArgs)));
        invalid = call("fc_argshape", "call_argshape", "device_info", "{}"); invalid.add("arguments", obj("{}"));
        rejects(response(invalid));
        invalid = call("fc_number", "call_number", "device_info", "{}"); invalid.addProperty("call_id", 1);
        rejects(response(invalid));
        rejects(response(call("fc_dup1", "call_dup", "device_info", "{}"), call("fc_dup2", "call_dup", "device_info", "{}")));
        rejects(response(call("fc_dup", "call_dup1", "device_info", "{}"), call("fc_dup", "call_dup2", "device_info", "{}")));
        rejects(response(message("same_item", "Text"), call("same_item", "call_dup3", "device_info", "{}")));
        for (String status : new String[]{"in_progress", "incomplete", "failed"}) {
            invalid = call("fc_itemstatus", "call_itemstatus", "device_info", "{}"); invalid.addProperty("status", status);
            rejects(response(invalid));
            invalid = message("msg_itemstatus", "Text"); invalid.addProperty("status", status); rejects(response(invalid));
        }
        invalid = message("msg_nullstatus", "Text"); invalid.add("status", JsonNull.INSTANCE); rejects(response(invalid));
        for (String field : new String[]{"role", "content"}) {
            invalid = message("msg_missing", "Text"); invalid.remove(field); rejects(response(invalid));
        }
        invalid = message("msg_role", "Text"); invalid.addProperty("role", "user"); rejects(response(invalid));
        invalid = message("msg_shape", "Text"); invalid.add("content", obj("{}")); rejects(response(invalid));
        invalid = message("msg_emptyblocks", "Text"); invalid.add("content", new JsonArray()); rejects(response(invalid));
        for (String block : new String[]{"null", "1", "{}", "{\"type\":\"input_text\",\"text\":\"Text\"}",
                "{\"type\":\"output_text\",\"text\":null}", "{\"type\":\"output_text\",\"text\":1}",
                "{\"type\":\"refusal\",\"refusal\":\"\"}"}) {
            invalid = message("msg_badblock", "Text"); invalid.add("content", array("[" + block + "]")); rejects(response(invalid));
        }
        invalid = message("msg_mixedrefusal", "Text");
        invalid.add("content", array("[{\"type\":\"refusal\",\"refusal\":\"Declined\"}]"));
        rejects(response(call("fc_refusal", "call_refusal", "device_info", "{}"), invalid));
        invalid = reasoning("rs_badsummary", "opaque-encrypted"); invalid.addProperty("summary", "invalid");
        rejects(response(invalid, message("msg_summary", "Text")));
        invalid = reasoning("rs_badenc", "opaque-encrypted"); invalid.addProperty("encrypted_content", 4);
        rejects(response(invalid, message("msg_encrypted", "Text")));
        JsonObject tooMany = response();
        for (int i = 0; i < 9; i++) tooMany.getAsJsonArray("output").add(call("fc_many_" + i, "call_many_" + i, "device_info", "{}"));
        rejects(tooMany);
        tooMany = response();
        for (int i = 0; i < 257; i++) tooMany.getAsJsonArray("output").add(message("msg_many_" + i, "Text"));
        rejects(tooMany);
    }

    private static void malformedHistoryFixtures() {
        rejectsBuild(null, null); rejectsBuild(new JsonArray(), null);
        rejectsBuild(array("[null]"), null);
        rejectsBuild(array("[{\"role\":\"unknown\",\"content\":\"Text\"}]"), null);
        rejectsBuild(array("[{\"role\":\"user\",\"content\":[]}]"), null);
        rejectsBuild(array("[{\"role\":\"tool\",\"tool_call_id\":1,\"content\":\"Text\"}]"), null);
        for (String metadata : new String[]{"null", "{}", "[]", "[{\"type\":\"future_tool\"}]"})
            rejectsBuild(array("[{\"role\":\"assistant\",\"content\":\"Text\",\"_responses_output\":" + metadata + "}]"), null);
        rejectsBuild(array("[{\"role\":\"assistant\",\"content\":\"Text\",\"tool_calls\":{}}]"), null);
        rejectsBuild(array("[{\"role\":\"assistant\",\"content\":null,\"tool_calls\":["
                + "{\"type\":\"function\",\"id\":\"c\",\"function\":{\"name\":\"device_info\",\"arguments\":\"[]\"}}]}]"), null);
        for (String tools : new String[]{"[null]", "[{\"type\":\"custom\"}]", "[{\"type\":\"function\",\"function\":{\"name\":\"bad name\"}}]",
                "[{\"type\":\"function\",\"function\":{\"name\":\"sample\",\"parameters\":[]}}]",
                "[{\"type\":\"function\",\"function\":{\"name\":\"sample\"}},{\"type\":\"function\",\"function\":{\"name\":\"sample\"}}]"})
            rejectsBuild(history(), array(tools));
    }
}
