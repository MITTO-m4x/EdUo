package app.eduo.phone;

/** Immutable local limits and tool-category policy; no Android dependencies. */
public final class AgentSettings {
    public final int maxRounds, maxToolCalls, maxContextChars;
    public final boolean fileRead, fileWrite, apps, browser, deviceInfo, confirmReads;

    public AgentSettings(int maxRounds, int maxToolCalls, int maxContextChars,
                         boolean fileRead, boolean fileWrite, boolean apps,
                         boolean browser, boolean deviceInfo, boolean confirmReads) {
        this.maxRounds = maxRounds;
        this.maxToolCalls = maxToolCalls;
        this.maxContextChars = maxContextChars;
        this.fileRead = fileRead;
        this.fileWrite = fileWrite;
        this.apps = apps;
        this.browser = browser;
        this.deviceInfo = deviceInfo;
        this.confirmReads = confirmReads;
    }

    public static AgentSettings defaults() {
        return new AgentSettings(10, 24, 180000, true, true, true, true, true, false);
    }

    public void validate() {
        if (maxRounds < 1 || maxRounds > 20) {
            throw new IllegalArgumentException("Agent rounds must be between 1 and 20.");
        }
        if (maxToolCalls < 1 || maxToolCalls > 48) {
            throw new IllegalArgumentException("Tool calls must be between 1 and 48.");
        }
        if (maxContextChars < 32000 || maxContextChars > 300000) {
            throw new IllegalArgumentException("Context must be between 32000 and 300000 characters.");
        }
    }

    /** Exact tool names only; unknown names fail closed. */
    public boolean allows(String tool) {
        if (tool == null) return false;
        switch (tool) {
            case "list_files":
            case "read_text": return fileRead;
            case "write_text":
            case "create_directory": return fileWrite;
            case "list_apps":
            case "open_app": return apps;
            case "open_url": return browser;
            case "device_info": return deviceInfo;
            default: return false;
        }
    }

    public boolean needsConfirmation(String tool) {
        if (tool == null) return true;
        switch (tool) {
            case "list_files":
            case "read_text":
            case "list_apps":
            case "device_info": return confirmReads;
            // Writes, launches, and unknown names always require explicit approval.
            default: return true;
        }
    }
}
