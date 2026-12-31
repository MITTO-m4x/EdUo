package app.madar.phone;
import com.google.gson.*;
import java.util.concurrent.atomic.AtomicBoolean;
public final class AgentSessionTest {
    private static int count;
    private static void ok(boolean v){if(!v)throw new AssertionError("check "+count);count++;}
    private static void bad(String json, JsonArray defs){boolean caught=false;try{AgentSession.validateBatch(JsonParser.parseString(json).getAsJsonArray(),defs);}catch(RuntimeException e){caught=true;}ok(caught);}
    private static final class Host implements AgentSession.Host {
        String last="";
        public void status(String s){}
        public void assistant(String s){last=s;}
        public void tool(String s){}
        public boolean approve(String t,String d,AtomicBoolean s){throw new AssertionError("must not request approval");}
    }
    public static void main(String[] args) throws Exception {
        JsonArray defs=JsonParser.parseString("[{\"type\":\"function\",\"function\":{\"name\":\"read_text\"}}]").getAsJsonArray();
        String call="{\"id\":\"1\",\"function\":{\"name\":\"read_text\",\"arguments\":\"{\\\"path\\\":\\\"a.txt\\\"}\"}}";
        AgentSession.validateBatch(JsonParser.parseString("["+call+"]").getAsJsonArray(),defs);count++;
        bad("[null]",defs); bad("[7]",defs); bad("[{\"id\":\"a\",\"function\":null}]",defs);
        bad("["+call+","+call+"]",defs);
        bad("["+call+",{\"id\":\"2\",\"function\":null}]",defs);
        bad("[{\"id\":\"a\",\"function\":{\"name\":\"unknown\",\"arguments\":\"{}\"}}]",defs);
        bad("[{\"id\":\"a\",\"function\":{\"name\":\"read_text\",\"arguments\":{}}}]",defs);
        bad("[{\"id\":\"a\",\"function\":{\"name\":\"read_text\",\"arguments\":\"[]\"}}]",defs);
        bad("[{\"id\":\"\",\"function\":{\"name\":\"read_text\",\"arguments\":\"{}\"}}]",defs);
        JsonArray tooMany=new JsonArray();
        for(int i=0;i<9;i++){JsonObject c=JsonParser.parseString(call).getAsJsonObject();c.addProperty("id",String.valueOf(i));tooMany.add(c);}
        bad(tooMany.toString(),defs);
        bad("[{\"id\":\"a\",\"function\":{\"name\":\"read_text\",\"arguments\":\"null\"}}]",defs);
        ok(AgentSession.failure("no").get("ok").getAsBoolean()==false);
        ok(AgentSession.safeError(new Exception()).equals("Exception"));
        Host host=new Host();
        DemoAgent.run("hello",false,null,host,new AtomicBoolean(false));ok(host.last.contains("offline demo"));
        DemoAgent.run("Files",false,null,host,new AtomicBoolean(false));ok(host.last.contains("Device tools"));
        boolean stopped=false;try{DemoAgent.run("Apps",true,null,host,new AtomicBoolean(true));}catch(java.io.InterruptedIOException e){stopped=true;}ok(stopped);
        JsonObject parsed=DemoAgent.parseCommand("rEaD Notes.TXT");
        ok(parsed.get("name").getAsString().equals("read_text") && parsed.getAsJsonObject("arguments").get("path").getAsString().equals("Notes.TXT"));
        parsed=DemoAgent.parseCommand("WrItE Notes.TXT | First NOTE");
        ok(parsed.getAsJsonObject("arguments").get("path").getAsString().equals("Notes.TXT") && parsed.getAsJsonObject("arguments").get("content").getAsString().equals("First NOTE") && !parsed.getAsJsonObject("arguments").get("overwrite").getAsBoolean());
        ok(DemoAgent.parseCommand("Write notes.txt|First note")==null && DemoAgent.parseCommand("Write | First note")==null);
        parsed=DemoAgent.parseCommand("oPeN URL https://example.com/CasePath");
        ok(parsed.get("name").getAsString().equals("open_url") && parsed.getAsJsonObject("arguments").get("url").getAsString().equals("https://example.com/CasePath"));
        parsed=DemoAgent.parseCommand("OPEN APP com.Example.App");
        ok(parsed.get("name").getAsString().equals("open_app") && parsed.getAsJsonObject("arguments").get("package_name").getAsString().equals("com.Example.App"));
        ok(DemoAgent.parseCommand("mKdIr Work").getAsJsonObject("arguments").get("path").getAsString().equals("Work"));
        ok(DemoAgent.parseCommand("dEvIcE InFo").get("name").getAsString().equals("device_info"));
        System.out.println("AgentSessionTest: "+count+" checks passed");
    }
}
