package app.madar.phone;

import com.google.gson.*;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.io.InterruptedIOException;

/** Deterministic offline commands, not a pretend local LLM. */
public final class DemoAgent {
    private DemoAgent() {}
    public static void run(String input, boolean enabled, ToolExecutor executor,
                           AgentSession.Host host, AtomicBoolean stop) throws Exception {
        if (stop.get()) throw new InterruptedIOException("تم إيقاف الطلب");
        String cmd = input.trim(), name = null;
        JsonObject args = new JsonObject();
        if (cmd.equals("معلومات الجهاز") || cmd.equalsIgnoreCase("device")) name = "device_info";
        else if (cmd.equals("التطبيقات") || cmd.equalsIgnoreCase("apps")) name = "list_apps";
        else if (cmd.equals("الملفات") || cmd.equalsIgnoreCase("files")) {
            name = "list_files"; args.addProperty("path", "");
        } else if (cmd.startsWith("اقرأ ") || cmd.toLowerCase(Locale.ROOT).startsWith("read ")) {
            name = "read_text"; args.addProperty("path", cmd.substring(cmd.indexOf(' ') + 1).trim());
        } else if (cmd.startsWith("افتح تطبيق ")) {
            name = "open_app"; args.addProperty("package_name", cmd.substring("افتح تطبيق ".length()).trim());
        } else if (cmd.startsWith("افتح رابط ")) {
            name = "open_url"; args.addProperty("url", cmd.substring("افتح رابط ".length()).trim());
        } else if (cmd.startsWith("مجلد ")) {
            name = "create_directory"; args.addProperty("path", cmd.substring("مجلد ".length()).trim());
        } else if (cmd.startsWith("اكتب ") && cmd.contains(" | ")) {
            int split = cmd.indexOf(" | ");
            name = "write_text"; args.addProperty("path", cmd.substring(5, split).trim());
            args.addProperty("content", cmd.substring(split + 3)); args.addProperty("overwrite", false);
        }
        if (name == null) {
            host.assistant("ده وضع تجربة محلي بأوامر محددة، مش موديل ذكاء اصطناعي.\n\n"
                + "جرّب بعد تشغيل أدوات الجهاز:\n• معلومات الجهاز\n• التطبيقات\n• الملفات\n• اقرأ notes.txt\n"
                + "• اكتب notes.txt | أول ملاحظة\n• مجلد work\n• افتح تطبيق com.android.settings\n"
                + "• افتح رابط https://example.com\n\nللشات والمهام باللغة الطبيعية اختار مزوّد من الإعدادات وحط مفتاح API.");
            return;
        }
        if (!enabled) {
            host.assistant("شغّل «أدوات الجهاز» الأول. الوصول للملفات محتاج كمان تختار مجلد من زر «المجلد»."); return;
        }
        if (ToolExecutor.requiresConfirmation(name)
                && !host.approve("السماح بالعملية؟", ToolExecutor.describe(name, args), stop)) {
            host.tool(name + " · مرفوض"); host.assistant("العملية اتلغت من غير تنفيذ."); return;
        }
        if (stop.get()) throw new InterruptedIOException("تم إيقاف الطلب");
        host.status("تنفيذ: " + name);
        JsonObject result = executor.execute(name, args);
        boolean ok = !result.has("ok") || result.get("ok").getAsBoolean();
        host.tool(name + (ok ? " · تم" : " · لم يكتمل"));
        host.assistant(new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(result));
    }
}
