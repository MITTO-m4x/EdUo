package app.madar.phone;

import com.google.gson.*;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.io.InterruptedIOException;

/** Deterministic offline commands, not a pretend local LLM. */
public final class DemoAgent {
    private DemoAgent() {}
    static JsonObject parseCommand(String input) {
        String cmd = input.trim(), lower = cmd.toLowerCase(Locale.ROOT), name = null;
        JsonObject args = new JsonObject();
        if (lower.equals("device info") || lower.equals("device")) name = "device_info";
        else if (lower.equals("apps")) name = "list_apps";
        else if (lower.equals("files")) {
            name = "list_files"; args.addProperty("path", "");
        } else if (lower.startsWith("read ")) {
            name = "read_text"; args.addProperty("path", cmd.substring("read ".length()).trim());
        } else if (lower.startsWith("open app ")) {
            name = "open_app"; args.addProperty("package_name", cmd.substring("open app ".length()).trim());
        } else if (lower.startsWith("open url ")) {
            name = "open_url"; args.addProperty("url", cmd.substring("open url ".length()).trim());
        } else if (lower.startsWith("mkdir ")) {
            name = "create_directory"; args.addProperty("path", cmd.substring("mkdir ".length()).trim());
        } else if (lower.startsWith("write ") && cmd.indexOf(" | ") >= "write ".length()) {
            int split = cmd.indexOf(" | ");
            name = "write_text"; args.addProperty("path", cmd.substring("write ".length(), split).trim());
            args.addProperty("content", cmd.substring(split + " | ".length())); args.addProperty("overwrite", false);
        }
        if (name == null) return null;
        JsonObject command = new JsonObject();
        command.addProperty("name", name); command.add("arguments", args); return command;
    }
    public static void run(String input, boolean enabled, ToolExecutor executor,
                           AgentSession.Host host, AtomicBoolean stop) throws Exception {
        if (stop.get()) throw new InterruptedIOException("Request stopped.");
        JsonObject command = parseCommand(input);
        if (command == null) {
            host.assistant("This is an offline demo with fixed commands, not an AI model.\n\n"
                + "Enable Device tools, then try:\n• Device info\n• Apps\n• Files\n• Read notes.txt\n"
                + "• Write notes.txt | First note\n• Mkdir work\n• Open app com.android.settings\n"
                + "• Open URL https://example.com\n\nFor natural-language chat and tasks, choose a provider in Settings and enter an API key.");
            return;
        }
        if (!enabled) {
            host.assistant("Enable Device tools first. For file access, also select a folder with the Folder button."); return;
        }
        if (executor == null) throw new IllegalStateException("Device tools are unavailable.");
        String name = command.get("name").getAsString();
        JsonObject args = command.getAsJsonObject("arguments");
        if (ToolExecutor.requiresConfirmation(name)
                && !host.approve("Allow this action?", ToolExecutor.describe(name, args), stop)) {
            host.tool(name + " · Denied"); host.assistant("The action was cancelled without running."); return;
        }
        if (stop.get()) throw new InterruptedIOException("Request stopped.");
        host.status("Running: " + name);
        JsonObject result = executor.execute(name, args);
        boolean ok = !result.has("ok") || result.get("ok").getAsBoolean();
        host.tool(name + (ok ? " · Done" : " · Incomplete"));
        host.assistant(new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(result));
    }
}
