package app.eduo.phone;

import com.google.gson.*;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Native provider adapters. Canonical history is OpenAI-shaped; opaque blocks stay local. */
public final class AiClient {
    private static final int MAX_RESPONSE = 2 * 1024 * 1024;
    private final Object lock = new Object();
    private HttpsURLConnection active;
    private AtomicBoolean activeFlag;
    private final Set<String> responseEndpoints = new HashSet<>();

    private static final class ApiFailure extends IOException {
        final int status;
        final String response;
        ApiFailure(int status, String response, String key) {
            super(apiError(status, response, key)); this.status = status; this.response = response;
        }
    }

    public void cancel() {
        HttpsURLConnection connection;
        synchronized (lock) {
            if (activeFlag != null) activeFlag.set(true);
            connection = active;
        }
        if (connection != null) connection.disconnect();
    }

    public JsonObject request(Config cfg, JsonArray messages, JsonArray tools,
                              AtomicBoolean cancelled) throws Exception {
        if (cancelled == null) throw new IllegalArgumentException("Cancellation flag required");
        check(cancelled);
        if ("demo".equals(cfg.provider)) return assistant("Offline demo is ready. Try a device command.", new JsonArray());
        cfg.validate();
        boolean compatible = "openai".equals(cfg.protocol());
        boolean automatic = compatible && "auto".equals(cfg.apiType);
        String endpointKey = cfg.provider + "\n" + cfg.apiBaseUrl();
        boolean remembered;
        synchronized (lock) { remembered = automatic && responseEndpoints.contains(endpointKey); }
        Config selected = remembered ? cfg.withApiType("responses") : cfg;
        try { return requestOnce(selected, messages, tools, cancelled); }
        catch (ApiFailure failure) {
            if (!automatic || selected.usesResponses() || !requiresResponses(failure.status, failure.response)) throw failure;
            check(cancelled);
            JsonObject reply = requestOnce(cfg.withApiType("responses"), messages, tools, cancelled);
            synchronized (lock) { responseEndpoints.add(endpointKey); }
            return reply;
        }
    }

    private JsonObject requestOnce(Config cfg, JsonArray messages, JsonArray tools, AtomicBoolean cancelled) throws Exception {
        check(cancelled);
        JsonObject payload = buildPayload(cfg, messages, tools);
        byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
        String base = cfg.apiBaseUrl();
        String suffix = "claude".equals(cfg.protocol()) ? "/messages"
                : "gemini".equals(cfg.protocol()) ? "/models/" + modelSegment(cfg.model) + ":generateContent"
                : cfg.usesResponses() ? "/responses" : "/chat/completions";
        HttpsURLConnection connection = (HttpsURLConnection)new URL(base + suffix).openConnection();
        synchronized (lock) {
            check(cancelled); activeFlag = cancelled; active = connection;
        }
        try {
            connection.setRequestMethod("POST");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(cfg.connectTimeoutSeconds * 1000); connection.setReadTimeout(cfg.readTimeoutSeconds * 1000);
            connection.setDoOutput(true); connection.setUseCaches(false);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Accept-Encoding", "identity");
            if ("claude".equals(cfg.protocol())) {
                connection.setRequestProperty("x-api-key", cfg.apiKey);
                connection.setRequestProperty("anthropic-version", "2023-06-01");
            } else if ("gemini".equals(cfg.protocol())) connection.setRequestProperty("x-goog-api-key", cfg.apiKey);
            else if (!cfg.apiKey.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + cfg.apiKey);
            connection.setFixedLengthStreamingMode(body.length);
            check(cancelled);
            try (OutputStream out = connection.getOutputStream()) { out.write(body); }
            check(cancelled);
            int status = connection.getResponseCode();
            if (status >= 300 && status < 400) throw new IOException("API redirect refused; check the base URL.");
            InputStream stream = status >= 200 && status < 300 ? connection.getInputStream() : connection.getErrorStream();
            String response = read(stream, cancelled);
            check(cancelled);
            if (status < 200 || status >= 300) throw new ApiFailure(status, response, cfg.apiKey);
            JsonElement parsed;
            try { parsed = JsonParser.parseString(response); }
            catch (RuntimeException e) { throw new IOException("API returned invalid JSON."); }
            if (!parsed.isJsonObject()) throw new IOException("API returned an unexpected response.");
            return cfg.usesResponses() ? ResponsesCodec.parseResponse(parsed.getAsJsonObject())
                    : parseResponse(cfg.provider, parsed.getAsJsonObject());
        } catch (ApiFailure e) {
            check(cancelled); throw e;
        } catch (IOException e) {
            check(cancelled);
            throw new IOException(scrub(e.getMessage(), cfg.apiKey));
        } finally {
            Arrays.fill(body, (byte)0);
            synchronized (lock) {
                if (active == connection) { active = null; activeFlag = null; }
            }
            connection.disconnect();
        }
    }

    static JsonObject buildPayload(Config cfg, JsonArray messages, JsonArray tools) {
        if (messages == null || messages.size() == 0) throw new IllegalArgumentException("Messages required");
        JsonArray available = tools == null || !cfg.supportsTools() ? new JsonArray() : tools;
        if (cfg.usesResponses()) return ResponsesCodec.buildPayload(cfg, messages, available);
        switch (cfg.protocol()) {
            case "claude": return claudePayload(cfg, messages, available);
            case "gemini": return geminiPayload(cfg, messages, available);
            case "openai": case "custom": return openaiPayload(cfg, messages, available);
            default: throw new IllegalArgumentException("Unsupported API provider");
        }
    }

    static JsonObject parseResponse(String provider, JsonObject response) throws IOException {
        try {
            if (!"custom".equals(provider)) provider = ProviderCatalog.get(provider).protocol;
            if (response.has("error")) throw new IOException("The provider returned an API error.");
            switch (provider) {
                case "claude": return parseClaude(response);
                case "gemini": return parseGemini(response);
                case "openai": case "custom": return parseOpenai(response);
                default: throw new IOException("Unsupported API provider.");
            }
        } catch (IllegalArgumentException | IllegalStateException | NullPointerException e) {
            throw new IOException("API response is missing required fields.");
        }
    }

    private static JsonObject openaiPayload(Config cfg, JsonArray messages, JsonArray tools) {
        JsonObject body = new JsonObject(); body.addProperty("model", cfg.model);
        body.addProperty("openai".equals(cfg.provider) ? "max_completion_tokens" : "max_tokens", cfg.maxOutputTokens);
        if (cfg.temperature != null) body.addProperty("temperature", cfg.temperature);
        JsonArray mapped = new JsonArray();
        for (JsonElement e : messages) {
            JsonObject m = e.getAsJsonObject(), copy = new JsonObject();
            for (String field : new String[]{"role", "content", "tool_calls", "tool_call_id", "name"})
                if (m.has(field)) copy.add(field, m.get(field).deepCopy());
            // An empty tool_calls property is invalid on some compatible servers.
            if (copy.has("tool_calls") && copy.getAsJsonArray("tool_calls").size() == 0) copy.remove("tool_calls");
            mapped.add(copy);
        }
        body.add("messages", mapped);
        if (tools.size() > 0) { body.add("tools", tools.deepCopy()); body.addProperty("tool_choice", "auto"); }
        return body;
    }

    private static JsonObject claudePayload(Config cfg, JsonArray messages, JsonArray tools) {
        JsonObject body = new JsonObject(); body.addProperty("model", cfg.model); body.addProperty("max_tokens", cfg.maxOutputTokens);
        if (cfg.temperature != null) body.addProperty("temperature", cfg.temperature);
        JsonArray mapped = new JsonArray(); StringBuilder system = new StringBuilder();
        for (JsonElement value : messages) {
            JsonObject m = value.getAsJsonObject(); String role = str(m, "role");
            if ("system".equals(role)) { append(system, str(m,"content")); continue; }
            JsonArray blocks = new JsonArray();
            if ("tool".equals(role)) {
                JsonObject result = new JsonObject(); result.addProperty("type", "tool_result");
                result.addProperty("tool_use_id", required(m,"tool_call_id"));
                result.addProperty("content", str(m,"content"));
                try {
                    JsonElement output = JsonParser.parseString(str(m,"content"));
                    if (output.isJsonObject() && output.getAsJsonObject().has("ok")
                            && !output.getAsJsonObject().get("ok").getAsBoolean()) result.addProperty("is_error", true);
                } catch(RuntimeException ignored) { }
                blocks.add(result); role = "user";
            } else if ("assistant".equals(role) && m.has("_provider_content")
                    && m.get("_provider_content").isJsonArray()) {
                blocks = m.getAsJsonArray("_provider_content").deepCopy();
            } else {
                String content = str(m,"content");
                if (!content.isEmpty()) blocks.add(claudeText(content));
                if ("assistant".equals(role) && m.has("tool_calls")) {
                    for (JsonElement c : m.getAsJsonArray("tool_calls")) {
                        JsonObject call=c.getAsJsonObject(), fn=call.getAsJsonObject("function");
                        JsonObject b=new JsonObject(); b.addProperty("type","tool_use");
                        b.addProperty("id", required(call,"id")); b.addProperty("name",required(fn,"name"));
                        b.add("input",arguments(fn)); blocks.add(b);
                    }
                }
            }
            if (!"assistant".equals(role) && !"user".equals(role)) throw new IllegalArgumentException("Unsupported role");
            if (blocks.size() > 0) merge(mapped,role,"content",blocks);
        }
        if (system.length()>0) body.addProperty("system",system.toString());
        body.add("messages",mapped);
        if(tools.size()>0) {
            JsonArray defs=new JsonArray();
            for(JsonElement e:tools) {
                JsonObject fn=e.getAsJsonObject().getAsJsonObject("function"), def=new JsonObject();
                def.addProperty("name",required(fn,"name"));def.addProperty("description",str(fn,"description"));
                def.add("input_schema",fn.get("parameters").deepCopy());defs.add(def);
            }
            body.add("tools",defs);
        }
        return body;
    }

    private static JsonObject geminiPayload(Config cfg, JsonArray messages, JsonArray tools) {
        JsonObject body=new JsonObject();JsonArray contents=new JsonArray();StringBuilder system=new StringBuilder();
        Map<String,String> toolNames=new HashMap<>();
        for(JsonElement e:messages) {
            JsonObject m=e.getAsJsonObject();String role=str(m,"role");
            if("system".equals(role)){append(system,str(m,"content"));continue;}
            if("assistant".equals(role)&&m.has("tool_calls"))for(JsonElement c:m.getAsJsonArray("tool_calls")) {
                JsonObject call=c.getAsJsonObject();toolNames.put(str(call,"id"),required(call.getAsJsonObject("function"),"name"));
            }
            if("assistant".equals(role)&&m.has("_provider_content")&&m.get("_provider_content").isJsonObject()) {
                contents.add(m.get("_provider_content").deepCopy());continue;
            }
            JsonArray parts=new JsonArray();
            if("tool".equals(role)) {
                String name=str(m,"name");if(name.isEmpty())name=toolNames.get(str(m,"tool_call_id"));
                if(name==null||name.isEmpty())throw new IllegalArgumentException("Missing function result name");
                JsonObject response;
                try {
                    JsonElement parsed=JsonParser.parseString(str(m,"content"));
                    if(parsed.isJsonObject())response=parsed.getAsJsonObject();
                    else {response=new JsonObject();response.add("result",parsed);}
                } catch(RuntimeException ex){response=new JsonObject();response.addProperty("result",str(m,"content"));}
                JsonObject fn=new JsonObject();fn.addProperty("name",name);fn.add("response",response);
                // Gemini can supply ids in functionCall. Echo the native id when present.
                String id=str(m,"tool_call_id");
                if(id.startsWith("native:"))fn.addProperty("id",id.substring(7));
                JsonObject p=new JsonObject();p.add("functionResponse",fn);parts.add(p);role="user";
            } else {
                String text=str(m,"content");if(!text.isEmpty())parts.add(geminiText(text));
                if("assistant".equals(role)&&m.has("tool_calls"))for(JsonElement e2:m.getAsJsonArray("tool_calls")) {
                    JsonObject call=e2.getAsJsonObject(),fn=call.getAsJsonObject("function");
                    JsonObject f=new JsonObject();f.addProperty("name",required(fn,"name"));f.add("args",arguments(fn));
                    JsonObject p=new JsonObject();p.add("functionCall",f);parts.add(p);
                }
                role="assistant".equals(role)?"model":"user";
            }
            if(parts.size()>0)merge(contents,role,"parts",parts);
        }
        if(system.length()>0){JsonArray p=new JsonArray();p.add(geminiText(system.toString()));JsonObject s=new JsonObject();s.add("parts",p);body.add("systemInstruction",s);}
        body.add("contents",contents);
        JsonObject generation=new JsonObject();generation.addProperty("maxOutputTokens",cfg.maxOutputTokens);
        if (cfg.temperature != null) generation.addProperty("temperature",cfg.temperature);
        body.add("generationConfig",generation);
        if(tools.size()>0){
            JsonArray declarations=new JsonArray();
            for(JsonElement e:tools){JsonObject f=e.getAsJsonObject().getAsJsonObject("function"),d=new JsonObject();
                d.addProperty("name",required(f,"name"));d.addProperty("description",str(f,"description"));
                JsonObject schema=geminiSchema(f.getAsJsonObject("parameters"));
                if(schema.has("properties")&&schema.getAsJsonObject("properties").size()>0)d.add("parameters",schema);
                declarations.add(d);}
            JsonObject group=new JsonObject();group.add("functionDeclarations",declarations);JsonArray groups=new JsonArray();groups.add(group);body.add("tools",groups);
        }
        return body;
    }

    private static JsonObject geminiSchema(JsonObject schema){
        JsonObject out=new JsonObject();
        for(String k:new String[]{"type","description","enum","required","nullable"})if(schema.has(k))out.add(k,schema.get(k).deepCopy());
        if(schema.has("properties")){
            JsonObject props=new JsonObject();for(Map.Entry<String,JsonElement> e:schema.getAsJsonObject("properties").entrySet())
                props.add(e.getKey(),geminiSchema(e.getValue().getAsJsonObject()));out.add("properties",props);
        }
        if(schema.has("items"))out.add("items",geminiSchema(schema.getAsJsonObject("items")));
        return out;
    }

    private static JsonObject parseOpenai(JsonObject response)throws IOException{
        JsonArray choices=response.getAsJsonArray("choices");
        if(choices==null||choices.size()==0)throw new IOException("API returned no response candidates.");
        JsonObject first=choices.get(0).getAsJsonObject();String finish=str(first,"finish_reason");
        if("length".equals(finish)||"content_filter".equals(finish))throw new IOException("Provider response was truncated or filtered; no tools were executed.");
        JsonObject m=first.getAsJsonObject("message");String content=str(m,"content");
        if(content.isEmpty()&&!str(m,"refusal").isEmpty())content=str(m,"refusal");
        JsonArray calls=new JsonArray();
        if(m.has("tool_calls")&&!m.get("tool_calls").isJsonNull())for(JsonElement e:m.getAsJsonArray("tool_calls")){
            JsonObject c=e.getAsJsonObject(),f=c.getAsJsonObject("function");
            if(!"function".equals(str(c,"type")))throw new IOException("Unsupported tool call type.");
            calls.add(call(required(c,"id"),required(f,"name"),arguments(f)));
        }
        return checkedAssistant(content,calls);
    }
    private static JsonObject parseClaude(JsonObject response)throws IOException{
        String stop=str(response,"stop_reason");
        if("max_tokens".equals(stop))throw new IOException("Claude response was truncated; no tools were executed.");
        JsonArray blocks=response.getAsJsonArray("content");if(blocks==null)throw new IOException("Claude returned no content.");
        JsonArray calls=new JsonArray();StringBuilder text=new StringBuilder();
        for(JsonElement e:blocks){JsonObject b=e.getAsJsonObject();String type=str(b,"type");
            if("text".equals(type))append(text,str(b,"text"));
            else if("tool_use".equals(type)){
                if(!b.has("input")||!b.get("input").isJsonObject())throw new IOException("Claude returned invalid tool arguments.");
                calls.add(call(required(b,"id"),required(b,"name"),b.getAsJsonObject("input")));
            }
        }
        if("refusal".equals(stop)&&calls.size()>0)throw new IOException("Claude declined this tool request.");
        JsonObject out=checkedAssistant(text.toString(),calls);out.add("_provider_content",blocks.deepCopy());return out;
    }
    private static JsonObject parseGemini(JsonObject response)throws IOException{
        JsonArray candidates=response.getAsJsonArray("candidates");
        if(candidates==null||candidates.size()==0)throw new IOException("Gemini returned no candidates; check model and safety response.");
        JsonObject candidate=candidates.get(0).getAsJsonObject();String finish=str(candidate,"finishReason");
        if(!finish.isEmpty()&&!"STOP".equals(finish))throw new IOException("Gemini response did not complete ("+finish+"); no tools were executed.");
        JsonObject content=candidate.getAsJsonObject("content");JsonArray parts=content.getAsJsonArray("parts");
        JsonArray calls=new JsonArray();StringBuilder text=new StringBuilder();int index=0;
        for(JsonElement e:parts){JsonObject p=e.getAsJsonObject();
            boolean thought=p.has("thought")&&p.get("thought").getAsBoolean();
            if(p.has("text")&&!thought)append(text,str(p,"text"));
            if(p.has("functionCall")){
                JsonObject f=p.getAsJsonObject("functionCall");JsonObject args=f.has("args")?f.getAsJsonObject("args"):new JsonObject();
                String id=str(f,"id");id=id.isEmpty()?"gemini-"+UUID.randomUUID()+"-"+(index++):"native:"+id;
                calls.add(call(id,required(f,"name"),args));
            }
        }
        JsonObject out=checkedAssistant(text.toString(),calls);out.add("_provider_content",content.deepCopy());return out;
    }
    private static JsonObject checkedAssistant(String text,JsonArray calls)throws IOException{
        if(text.trim().isEmpty()&&calls.size()==0)throw new IOException("Provider returned an empty response.");return assistant(text,calls);
    }
    private static JsonObject assistant(String text,JsonArray calls){JsonObject m=new JsonObject();m.addProperty("role","assistant");m.addProperty("content",text);if(calls.size()>0)m.add("tool_calls",calls);return m;}
    private static JsonObject call(String id,String name,JsonObject args){JsonObject c=new JsonObject(),f=new JsonObject();c.addProperty("id",id);c.addProperty("type","function");f.addProperty("name",name);f.addProperty("arguments",args.toString());c.add("function",f);return c;}
    private static JsonObject arguments(JsonObject fn){JsonElement e=fn.get("arguments");if(e==null||!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isString())throw new IllegalArgumentException("Missing tool arguments");JsonElement parsed=JsonParser.parseString(e.getAsString());if(!parsed.isJsonObject())throw new IllegalArgumentException("Tool arguments must be an object");return parsed.getAsJsonObject();}
    private static JsonObject claudeText(String text){JsonObject b=new JsonObject();b.addProperty("type","text");b.addProperty("text",text);return b;}
    private static JsonObject geminiText(String text){JsonObject b=new JsonObject();b.addProperty("text",text);return b;}
    private static void merge(JsonArray into,String role,String field,JsonArray values){
        if(into.size()>0){JsonObject last=into.get(into.size()-1).getAsJsonObject();if(role.equals(str(last,"role"))){for(JsonElement v:values)last.getAsJsonArray(field).add(v.deepCopy());return;}}
        JsonObject m=new JsonObject();m.addProperty("role",role);m.add(field,values.deepCopy());into.add(m);
    }
    private static void append(StringBuilder b,String s){if(s.isEmpty())return;if(b.length()>0)b.append('\n');b.append(s);}
    private static String str(JsonObject o,String k){JsonElement v=o.get(k);if(v==null||v.isJsonNull())return "";if(!v.isJsonPrimitive()||!v.getAsJsonPrimitive().isString())throw new IllegalArgumentException("Expected text field "+k);return v.getAsString();}
    private static String required(JsonObject o,String k){String s=str(o,k);if(s.isEmpty())throw new IllegalArgumentException("Missing field "+k);return s;}
    private static String modelSegment(String value)throws UnsupportedEncodingException{String model=value.startsWith("models/")?value.substring(7):value;return URLEncoder.encode(model,"UTF-8").replace("+","%20");}
    private static void check(AtomicBoolean stop)throws InterruptedIOException{if(stop.get()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Network request stopped.");}
    private static String read(InputStream stream,AtomicBoolean stop)throws IOException{
        if(stream==null)return "";
        try(InputStream in=stream;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] chunk=new byte[8192];int n;while((n=in.read(chunk))!=-1){check(stop);if(out.size()+n>MAX_RESPONSE)throw new IOException("API response exceeds 2 MiB.");out.write(chunk,0,n);}return new String(out.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    private static String apiError(int status,String response,String key){
        if (requiresResponses(status, response))
            return "API HTTP 400: This endpoint requires Responses API. Choose Responses in Settings > Providers > API format.";
        String detail="";
        try{JsonObject root=JsonParser.parseString(response).getAsJsonObject();JsonElement error=root.get("error");
            if(error!=null&&error.isJsonObject())detail=str(error.getAsJsonObject(),"message");
        }catch(RuntimeException ignored){}
        return "API HTTP "+status+(detail.isEmpty()?". Check API key, model, quota and base URL.":": "+scrub(detail,key));
    }
    /** Retry only an explicit endpoint retirement, never an authentication or transient failure. */
    static boolean requiresResponses(int status, String response) {
        if (status != 400 || response == null) return false;
        try {
            JsonObject root = JsonParser.parseString(response).getAsJsonObject();
            JsonElement error = root.get("error");
            if (error == null || !error.isJsonObject()) return false;
            String message = str(error.getAsJsonObject(), "message").toLowerCase(Locale.ROOT);
            if (!message.contains("/chat/completions") || !message.contains("/responses")) return false;
            return message.contains("disabled") || message.contains("discontinued")
                || message.contains("deprecated") || message.contains("no longer")
                || message.contains("not supported") || message.contains("removed")
                || message.contains("replaced") || message.contains("migrate")
                || message.contains("\u5df2\u505c\u7528");
        } catch (RuntimeException ignored) { return false; }
    }
    private static String scrub(String value,String key){
        if(value==null||value.isEmpty())return "Network request failed. Check your connection.";
        if(key!=null&&!key.isEmpty())value=value.replace(key,"[redacted]");
        value=value.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]","");return value.length()>500?value.substring(0,500):value;
    }
}
