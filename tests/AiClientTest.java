package app.madar.phone;

import com.google.gson.*;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AiClientTest {
    private static int checks;
    private static void ok(boolean b){if(!b)throw new AssertionError("check "+checks);checks++;}
    private static JsonObject obj(String s){return JsonParser.parseString(s).getAsJsonObject();}
    private static JsonArray array(String s){return JsonParser.parseString(s).getAsJsonArray();}
    private static Config config(String p){Config c=Config.defaults(p);return new Config(p,"test-api-key",c.model,c.baseUrl);}
    private static void rejects(String provider,String response){boolean caught=false;try{AiClient.parseResponse(provider,obj(response));}catch(Exception e){caught=true;}ok(caught);}
    private static JsonObject toolResult(String id,String name,String value){JsonObject m=new JsonObject();m.addProperty("role","tool");m.addProperty("tool_call_id",id);m.addProperty("name",name);m.addProperty("content",value);return m;}
    public static void main(String[] args)throws Exception{
        JsonArray messages=array("[{\"role\":\"system\",\"content\":\"Be helpful\"},{\"role\":\"user\",\"content\":\"Hi\"}]");
        JsonArray tools=ToolExecutor.definitions();
        JsonObject openai=AiClient.buildPayload(config("openai"),messages,tools);
        ok(openai.get("model").getAsString().equals("gpt-4.1-mini"));
        ok(openai.has("max_completion_tokens"));ok(!openai.has("max_tokens"));
        ok(openai.getAsJsonArray("messages").size()==2);ok(openai.getAsJsonArray("tools").size()==8);
        Config custom=new Config("custom","","m","https://example.com/v1");
        ok(AiClient.buildPayload(custom,messages,new JsonArray()).has("max_tokens"));
        ok(!AiClient.buildPayload(custom,messages,new JsonArray()).has("tools"));
        JsonObject text=AiClient.parseResponse("openai",obj("{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"hello\"}}]}"));
        ok(text.get("content").getAsString().equals("hello"));
        String callResponse="{\"choices\":[{\"finish_reason\":\"tool_calls\",\"message\":{\"content\":null,\"tool_calls\":[{\"id\":\"call1\",\"type\":\"function\",\"function\":{\"name\":\"read_text\",\"arguments\":\"{\\\"path\\\":\\\"a.txt\\\"}\"}}]}}]}";
        JsonObject tool=AiClient.parseResponse("openai",obj(callResponse));
        ok(tool.getAsJsonArray("tool_calls").size()==1);
        ok(tool.getAsJsonArray("tool_calls").get(0).getAsJsonObject().get("id").getAsString().equals("call1"));
        AgentSession.validateBatch(tool.getAsJsonArray("tool_calls"),tools);checks++;
        rejects("openai","{\"choices\":[]}");
        rejects("openai","{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"partial\"}}]}");
        rejects("openai","{\"choices\":[{\"finish_reason\":\"content_filter\",\"message\":{\"content\":\"x\"}}]}");
        rejects("openai","{\"choices\":[{\"message\":{\"content\":null}}]}");
        rejects("openai","{\"error\":{\"message\":\"do not echo me\"}}");

        JsonObject claude=AiClient.buildPayload(config("claude"),messages,tools);
        ok(claude.get("system").getAsString().equals("Be helpful"));ok(claude.getAsJsonArray("messages").size()==1);
        ok(claude.getAsJsonArray("tools").get(0).getAsJsonObject().has("input_schema"));
        JsonObject cresponse=obj("{\"stop_reason\":\"tool_use\",\"content\":[{\"type\":\"thinking\",\"thinking\":\"opaque data\",\"signature\":\"abc\"},{\"type\":\"text\",\"text\":\"Checking\"},{\"type\":\"tool_use\",\"id\":\"c1\",\"name\":\"device_info\",\"input\":{}}]}");
        JsonObject c=AiClient.parseResponse("claude",cresponse);
        ok(c.get("content").getAsString().equals("Checking"));ok(!c.get("content").getAsString().contains("opaque"));
        ok(c.getAsJsonArray("_provider_content").equals(cresponse.getAsJsonArray("content")));
        JsonArray chistory=messages.deepCopy();chistory.add(c);chistory.add(toolResult("c1","device_info","{\"ok\":true}"));chistory.add(toolResult("c2","read_text","{\"ok\":false,\"error\":\"denied\"}"));
        JsonObject cnext=AiClient.buildPayload(config("claude"),chistory,tools);
        JsonArray cm=cnext.getAsJsonArray("messages");ok(cm.size()==3);
        ok(cm.get(1).getAsJsonObject().getAsJsonArray("content").equals(cresponse.getAsJsonArray("content")));
        ok(cm.get(2).getAsJsonObject().getAsJsonArray("content").size()==2);
        ok(cm.get(2).getAsJsonObject().getAsJsonArray("content").get(1).getAsJsonObject().get("is_error").getAsBoolean());
        rejects("claude","{\"stop_reason\":\"max_tokens\",\"content\":[{\"type\":\"text\",\"text\":\"partial\"}]}");
        rejects("claude","{\"content\":[]}");

        JsonObject gemini=AiClient.buildPayload(config("gemini"),messages,tools);
        ok(gemini.getAsJsonArray("contents").size()==1);ok(gemini.has("systemInstruction"));ok(!gemini.has("model"));
        JsonArray declarations=gemini.getAsJsonArray("tools").get(0).getAsJsonObject().getAsJsonArray("functionDeclarations");
        ok(!declarations.get(7).getAsJsonObject().has("parameters"));
        ok(declarations.get(2).getAsJsonObject().getAsJsonObject("parameters").getAsJsonArray("required").size()==2);
        JsonObject readSchema=gemini.getAsJsonArray("tools").get(0).getAsJsonObject().getAsJsonArray("functionDeclarations").get(1).getAsJsonObject().getAsJsonObject("parameters");
        ok(!readSchema.has("additionalProperties"));ok(!readSchema.getAsJsonObject("properties").getAsJsonObject("max_chars").has("default"));
        JsonObject gresponse=obj("{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"opaque thought\",\"thought\":true},{\"functionCall\":{\"name\":\"device_info\",\"args\":{},\"id\":\"native123\"},\"thoughtSignature\":\"keep-original\"}]}}]}");
        JsonObject g=AiClient.parseResponse("gemini",gresponse);
        ok(g.get("content").getAsString().isEmpty());ok(g.getAsJsonArray("tool_calls").size()==1);
        ok(g.getAsJsonArray("tool_calls").get(0).getAsJsonObject().get("id").getAsString().equals("native:native123"));
        JsonArray ghistory=messages.deepCopy();ghistory.add(g);ghistory.add(toolResult("native:native123","device_info","{\"ok\":true}"));
        JsonObject gnext=AiClient.buildPayload(config("gemini"),ghistory,tools);JsonArray contents=gnext.getAsJsonArray("contents");
        ok(contents.size()==3);ok(contents.get(1).equals(g.get("_provider_content")));
        JsonObject fr=contents.get(2).getAsJsonObject().getAsJsonArray("parts").get(0).getAsJsonObject().getAsJsonObject("functionResponse");
        ok(fr.get("name").getAsString().equals("device_info"));ok(fr.get("id").getAsString().equals("native123"));
        ok(fr.getAsJsonObject("response").get("ok").getAsBoolean());
        rejects("gemini","{\"candidates\":[]}");
        rejects("gemini","{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\",\"content\":{\"parts\":[{\"text\":\"partial\"}]}}]}");
        rejects("gemini","{\"candidates\":[{\"finishReason\":\"SAFETY\"}]}");
        rejects("gemini","{\"candidates\":[{\"content\":{\"parts\":[]}}]}");
        JsonArray metadata=messages.deepCopy();JsonObject assistant=obj("{\"role\":\"assistant\",\"content\":\"hi\",\"_provider_content\":{\"private\":\"metadata\"}}");metadata.add(assistant);
        ok(!AiClient.buildPayload(config("openai"),metadata,new JsonArray()).toString().contains("_provider_content"));
        boolean stopped=false;try{new AiClient().request(config("openai"),messages,tools,new AtomicBoolean(true));}catch(java.io.InterruptedIOException e){stopped=true;}ok(stopped);
        System.out.println("AiClientTest: "+checks+" checks passed");
    }
}
