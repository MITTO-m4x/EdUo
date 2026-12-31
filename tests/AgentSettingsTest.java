package app.eduo.phone;

public final class AgentSettingsTest {
    private static int checks;
    private static final String[] TOOLS = {"list_files", "read_text", "write_text", "create_directory",
            "list_apps", "open_app", "open_url", "device_info"};
    private static void ok(boolean value) {
        if (!value) throw new AssertionError("check " + checks);
        checks++;
    }
    private static void bad(Runnable action) {
        boolean rejected = false;
        try { action.run(); } catch (IllegalArgumentException e) { rejected = true; }
        ok(rejected);
    }
    private static AgentSettings settings(int rounds, int calls, int context) {
        return new AgentSettings(rounds, calls, context, true, true, true, true, true, false);
    }

    public static void main(String[] args) {
        AgentSettings defaults = AgentSettings.defaults();
        defaults.validate(); checks++;
        ok(defaults.maxRounds == 10 && defaults.maxToolCalls == 24 && defaults.maxContextChars == 180000);
        ok(defaults.fileRead && defaults.fileWrite && defaults.apps && defaults.browser
                && defaults.deviceInfo && !defaults.confirmReads);
        for (String tool : TOOLS) ok(defaults.allows(tool));
        for (String tool : new String[]{"write_text", "create_directory", "open_app", "open_url"}) {
            ok(defaults.needsConfirmation(tool));
        }
        for (String tool : new String[]{"list_files", "read_text", "list_apps", "device_info"}) {
            ok(!defaults.needsConfirmation(tool));
        }
        AgentSettings disabled = new AgentSettings(10, 24, 180000, false, false, false, false, false, true);
        for (String tool : TOOLS) ok(!disabled.allows(tool) && disabled.needsConfirmation(tool));
        AgentSettings read = new AgentSettings(10, 24, 180000, true, false, false, false, false, false);
        ok(read.allows("list_files") && read.allows("read_text") && !read.allows("write_text")
                && !read.allows("create_directory") && !read.allows("list_apps"));
        AgentSettings write = new AgentSettings(10, 24, 180000, false, true, false, false, false, false);
        ok(write.allows("write_text") && write.allows("create_directory") && !write.allows("read_text"));
        AgentSettings apps = new AgentSettings(10, 24, 180000, false, false, true, false, false, false);
        ok(apps.allows("list_apps") && apps.allows("open_app") && !apps.allows("open_url"));
        AgentSettings browser = new AgentSettings(10, 24, 180000, false, false, false, true, false, false);
        ok(browser.allows("open_url") && !browser.allows("open_app"));
        AgentSettings device = new AgentSettings(10, 24, 180000, false, false, false, false, true, false);
        ok(device.allows("device_info") && !device.allows("list_apps"));
        for (String tool : new String[]{null, "", "READ_TEXT", "read_text ", "delete_file", "unknown"}) {
            ok(!defaults.allows(tool) && defaults.needsConfirmation(tool));
        }
        settings(1, 1, 32000).validate(); checks++;
        settings(20, 48, 300000).validate(); checks++;
        bad(() -> settings(0, 24, 180000).validate());
        bad(() -> settings(21, 24, 180000).validate());
        bad(() -> settings(10, 0, 180000).validate());
        bad(() -> settings(10, 49, 180000).validate());
        bad(() -> settings(10, 24, 31999).validate());
        bad(() -> settings(10, 24, 300001).validate());
        System.out.println("AgentSettingsTest: " + checks + " checks passed");
    }
}
