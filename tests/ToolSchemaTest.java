package app.madar.phone;
import com.google.gson.*;
import java.util.*;
public final class ToolSchemaTest {
    private static int count;
    private static void ok(boolean x){if(!x)throw new AssertionError("check "+count);count++;}
    public static void main(String[] args){
        JsonArray definitions=ToolExecutor.definitions();ok(definitions.size()==8);
        Set<String> names=new HashSet<>();
        for(JsonElement e:definitions){
            JsonObject def=e.getAsJsonObject();ok("function".equals(def.get("type").getAsString()));
            JsonObject fn=def.getAsJsonObject("function");ok(names.add(fn.get("name").getAsString()));
            JsonObject p=fn.getAsJsonObject("parameters");ok("object".equals(p.get("type").getAsString()));
            ok(p.has("properties"));
        }
        for(String n:new String[]{"write_text","create_directory","open_app","open_url","unknown"})ok(ToolExecutor.requiresConfirmation(n));
        for(String n:new String[]{"list_files","read_text","list_apps","device_info"})ok(!ToolExecutor.requiresConfirmation(n));
        JsonObject w=new JsonObject();w.addProperty("path","notes.txt");w.addProperty("content","hello");w.addProperty("overwrite",false);
        String detail=ToolExecutor.describe("write_text",w);ok(detail.contains("notes.txt"));ok(detail.contains("hello"));
        boolean blocked=false;w.addProperty("path","../escape");try{ToolExecutor.describe("write_text",w);}catch(IllegalArgumentException e){blocked=true;}ok(blocked);
        System.out.println("ToolSchemaTest: "+count+" checks passed");
    }
}
