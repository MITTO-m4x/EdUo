package app.eduo.phone;
public final class ConfigTest {
    private static int count;
    private static void ok(boolean value) { if (!value) throw new AssertionError("check "+count); count++; }
    private static void bad(Runnable call) { boolean rejected=false; try{call.run();}catch(IllegalArgumentException e){rejected=true;} ok(rejected); }
    public static void main(String[] args) {
        Config demo=Config.defaults("demo"); demo.validate(); ok(demo.apiKey.isEmpty());
        ok(Config.defaults("openai").model.equals("gpt-4.1-mini"));
        ok(Config.defaults("claude").baseUrl.equals("https://api.anthropic.com/v1"));
        ok(Config.defaults("gemini").baseUrl.contains("googleapis.com/v1beta"));
        new Config("custom","","local-model","https://example.com/v1").validate(); count++;
        new Config("openai","test-key","model","https://api.openai.com/v1").validate(); count++;
        bad(()->Config.defaults("openai").validate());
        bad(()->new Config("custom","","","https://example.com/v1").validate());
        for(String url:new String[]{"http://example.com/v1","https://me:pass@example.com/v1","https://example.com/v1?key=x","https://example.com/v1#x","file:///etc/passwd","https://example.com:70000/v1","https://exa mple.com/v1","//example.com/v1",""})
            bad(()->new Config("custom","","m",url).validate());
        bad(()->new Config("openai","line\r\nheader","model","https://example.com/v1").validate());
        bad(()->new Config("openai","key","model name","https://example.com/v1").validate());
        bad(()->new Config("unknown","","", ""));
        ok(new Config(" OPENAI "," key "," model ","https://example.com").provider.equals("openai"));
        Config compatible = new Config("custom","","m","https://example.com/v1/responses/");
        ok(compatible.apiType.equals("auto") && compatible.usesResponses());
        ok(compatible.apiBaseUrl().equals("https://example.com/v1"));
        ok(!compatible.withApiType("chat_completions").usesResponses());
        Config explicit = new Config("custom","","m","https://example.com/v1/chat/completions").withApiType("responses");
        explicit.validate(); count++;
        ok(explicit.usesResponses() && explicit.apiBaseUrl().equals("https://example.com/v1"));
        ok(new Config("custom","","m","https://responses").apiBaseUrl().equals("https://responses"));
        ok(!new Config("custom","","m","https://responses").usesResponses());
        bad(()->compatible.withApiType("invalid").validate());
        bad(()->new Config("claude","key","m","https://example.com/v1").withApiType("responses").validate());
        System.out.println("ConfigTest: "+count+" checks passed");
    }
}
