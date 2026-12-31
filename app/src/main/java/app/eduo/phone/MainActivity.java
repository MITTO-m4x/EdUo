package app.eduo.phone;

import android.app.*;
import android.os.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class MainActivity extends Activity {
    private static final int BG = 0xFF0C111B, CARD = 0xFF151E2C, INK = 0xFFEAF0F6,
        MUTED = 0xFFA0AEC2, MINT = 0xFF83E8C0, LINE = 0xFF29374A, GOLD = 0xFFF8DDA2;
    private static final int FOLDER_REQUEST = 100;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AgentSession session = new AgentSession();
    private SettingsStore settings;
    private Config config;
    private LinearLayout history;
    private ScrollView scroll;
    private TextView status, subtitle, folderInfo, toolInfo, settingsInfo;
    private FrameLayout pages;
    private final View[] pageViews = new View[3];
    private final Button[] tabButtons = new Button[3];
    private final java.util.List<Button> idleControls = new java.util.ArrayList<>();
    private Button revokeFolder;
    private int selectedTab;
    private boolean changingTools;
    private EditText input;
    private Button send, stop, options, folder, fresh;
    private Switch tools;
    private volatile boolean alive = true, resumed, busy;
    private volatile AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile Approval pending;
    private long taskId;
    private int renderedMessages;
    private static final class Approval {
        final CountDownLatch latch = new CountDownLatch(1);
        volatile boolean allowed;
        volatile AlertDialog dialog;
        void finish(boolean value) { allowed = value; latch.countDown(); }
    }
    @Override protected void attachBaseContext(Context base) {
        Configuration localeCfg = new Configuration(base.getResources().getConfiguration());
        localeCfg.setLocale(Locale.ENGLISH);
        localeCfg.setLayoutDirection(Locale.ENGLISH);
        super.attachBaseContext(base.createConfigurationContext(localeCfg));
    }
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        settings = new SettingsStore(this); config = settings.current();
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        buildUi(); refreshLabels(); welcome();
        if (!settings.lastError().isEmpty()) addBubble("Storage", settings.lastError(), GOLD);
    }
    private int dp(float value) { return (int)(value * getResources().getDisplayMetrics().density + .5f); }
    private GradientDrawable background(int color, int radius, int border) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(radius));
        if (border != 0) g.setStroke(dp(1), border); return g;
    }
    private TextView text(String value, int size, int color) {
        TextView t = new TextView(this); t.setText(value); t.setTextColor(color); t.setTextSize(size);
        t.setFontFeatureSettings("kern"); t.setLineSpacing(dp(3), 1f); return t;
    }
    private LinearLayout vertical() {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); return box;
    }
    private LinearLayout row() {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL); return box;
    }
    private Button button(String label, boolean accent) {
        Button b = new Button(this); b.setText(label); b.setTextSize(13); b.setAllCaps(false);
        b.setTextColor(accent ? BG : INK); b.setMinHeight(dp(48)); b.setMinimumHeight(dp(48));
        b.setMinWidth(0); b.setMinimumWidth(0); b.setPadding(dp(12), dp(6), dp(12), dp(6));
        b.setBackground(background(accent ? MINT : CARD, 13, accent ? 0 : LINE)); return b;
    }
    private void weighted(LinearLayout row, View child, float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.setMarginEnd(dp(6)); row.addView(child, lp);
    }
    private LinearLayout card(LinearLayout parent, String title, String detail) {
        LinearLayout box = vertical(); box.setPadding(dp(16), dp(15), dp(16), dp(15));
        box.setBackground(background(CARD, 20, LINE));
        TextView heading = text(title, 18, INK); heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        box.addView(heading);
        if (!detail.isEmpty()) {
            TextView note = text(detail, 13, MUTED); note.setPadding(0, dp(6), 0, dp(10)); box.addView(note);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(12);
        parent.addView(box, lp); return box;
    }
    private Button action(LinearLayout parent, String label, Runnable listener) {
        Button b = button(label, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(8);
        parent.addView(b, lp); b.setOnClickListener(v -> { if (!busy) listener.run(); });
        idleControls.add(b); return b;
    }
    private LinearLayout page(int index) {
        ScrollView container = new ScrollView(this); container.setFillViewport(true);
        container.setClipToPadding(false); container.setPadding(0, dp(8), 0, dp(8));
        LinearLayout body = vertical(); container.addView(body, new ScrollView.LayoutParams(-1, -2));
        pageViews[index] = container; pages.addView(container, new FrameLayout.LayoutParams(-1, -1)); return body;
    }
    private void buildUi() {
        LinearLayout root = vertical(); root.setBackgroundColor(BG); root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.setPadding(dp(16), dp(12), dp(16), dp(8)); setContentView(root);
        LinearLayout brand = row();
        TextView logo = text("E", 28, BG); logo.setGravity(Gravity.CENTER); logo.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        logo.setBackground(background(MINT, 16, 0));
        brand.addView(logo, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout title = vertical(); title.setPadding(dp(12), 0, dp(6), 0);
        TextView name = text("EdUo", 27, INK); name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.addView(name); title.addView(text("A little help. More possibilities.", 11, MUTED));
        brand.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView version = text("0.3.0", 11, MINT); version.setPadding(dp(10), dp(7), dp(10), dp(7));
        version.setBackground(background(0xFF18372F, 12, 0)); brand.addView(version); root.addView(brand);
        subtitle = text("", 12, MUTED); subtitle.setSingleLine(true);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        subtitle.setPadding(dp(3), dp(12), 0, dp(10)); root.addView(subtitle);
        pages = new FrameLayout(this); root.addView(pages, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout chat = vertical(); pageViews[0] = chat;
        pages.addView(chat, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout chatHeader = row();
        TextView heading = text("Your workspace", 19, INK); heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        chatHeader.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        fresh = button("New chat", false); idleControls.add(fresh); chatHeader.addView(fresh); chat.addView(chatHeader);
        fresh.setOnClickListener(v -> { if (!busy) { session.clear(); history.removeAllViews(); renderedMessages = 0; welcome(); } });
        scroll = new ScrollView(this); scroll.setFillViewport(true); scroll.setClipToPadding(false);
        scroll.setPadding(0, dp(14), 0, dp(10)); history = vertical();
        scroll.addView(history, new ScrollView.LayoutParams(-1, -2));
        chat.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout composer = row(); composer.setGravity(Gravity.BOTTOM);
        input = new EditText(this); input.setTextColor(INK); input.setHintTextColor(MUTED);
        input.setTextSize(15); input.setHint("Type a request…"); input.setMaxLines(5); input.setMinLines(1);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setBackground(background(CARD, 18, LINE)); input.setPadding(dp(14), dp(12), dp(14), dp(12));
        input.setContentDescription("Your message to EdUo"); input.setSaveEnabled(false);
        input.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(12000) });
        LinearLayout.LayoutParams ed = new LinearLayout.LayoutParams(0, -2, 1); ed.setMarginEnd(dp(8)); composer.addView(input, ed);
        send = button("Send", true); send.setContentDescription("Send message"); composer.addView(send);
        chat.addView(composer); send.setOnClickListener(v -> send());

        LinearLayout permissions = page(1);
        LinearLayout access = card(permissions, "Folder access", "Choose the folder EdUo can use. You can change or revoke access at any time.");
        folderInfo = text("", 14, MINT); access.addView(folderInfo);
        folder = action(access, "Folder", () -> chooseFolder());
        revokeFolder = action(access, "Revoke access", () -> revokeFolderAccess());
        action(access, "Refresh status", () -> refreshLabels());
        LinearLayout device = card(permissions, "Device tools", "Enable tools for this session after reviewing what they can do.");
        tools = new Switch(this); tools.setText("Device tools"); tools.setTextColor(INK); tools.setTextSize(15);
        tools.setMinHeight(dp(48)); device.addView(tools);
        toolInfo = text("", 12, MUTED); device.addView(toolInfo);
        tools.setOnCheckedChangeListener((b, enabled) -> {
            if (changingTools) return;
            if (enabled) { setToolsEnabled(false); if (!busy) confirmTools(); }
            else refreshToolStatus();
        });
        action(device, "Configure tool access", () -> showSettings("AGENT"));
        LinearLayout system = card(permissions, "Android permissions", "Folder access is granted by Android's folder picker. Internet access is available without a permission prompt.");
        action(system, "Open app settings", () -> {
            try { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }
            catch (ActivityNotFoundException e) { error("Android app settings are unavailable on this device."); }
        });

        LinearLayout settingsPage = page(2);
        LinearLayout connection = card(settingsPage, "Make EdUo yours", "Connect your provider, choose a model and fine-tune how your assistant works.");
        settingsInfo = text("", 14, MINT); connection.addView(settingsInfo);
        options = action(connection, "Settings", () -> showSettings());
        action(connection, "Providers", () -> showSettings("PROVIDERS"));
        action(connection, "Models", () -> showSettings("MODELS"));
        action(connection, "Agent controls", () -> showSettings("AGENT"));
        action(connection, "Privacy and saved keys", () -> showSettings("PRIVACY"));
        LinearLayout about = card(settingsPage, "EdUo 0.3.0", "Your providers. Your settings. Your permission.");
        action(about, "About EdUo", () -> showSettings("ABOUT"));

        LinearLayout taskBar = row(); taskBar.setPadding(0, dp(8), 0, dp(8));
        status = text("Ready", 12, MINT); taskBar.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        stop = button("Stop", false); stop.setTextColor(GOLD); stop.setVisibility(View.GONE);
        stop.setOnClickListener(v -> cancelRunning(true)); taskBar.addView(stop); root.addView(taskBar);
        LinearLayout navigation = row(); navigation.setPadding(dp(4), dp(4), dp(4), dp(4));
        navigation.setBackground(background(CARD, 18, LINE));
        String[] labels = {"Chat", "Permissions", "Settings"};
        for (int i = 0; i < labels.length; i++) {
            final int target = i; Button tab = button(labels[i], false); tab.setTextSize(12);
            tab.setContentDescription(labels[i] + " tab"); tabButtons[i] = tab; weighted(navigation, tab, 1);
            tab.setOnClickListener(v -> selectTab(target));
        }
        root.addView(navigation); selectTab(0);
    }
    private void selectTab(int index) {
        selectedTab = index;
        for (int i = 0; i < pageViews.length; i++) {
            boolean active = i == index; pageViews[i].setVisibility(active ? View.VISIBLE : View.GONE);
            tabButtons[i].setTextColor(active ? BG : MUTED);
            tabButtons[i].setBackground(background(active ? MINT : CARD, 14, 0));
            tabButtons[i].setSelected(active);
        }
        if (index != 0) {
            InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
        refreshLabels();
    }
    private void setToolsEnabled(boolean enabled) {
        changingTools = true; tools.setChecked(enabled); changingTools = false; refreshToolStatus();
    }
    private void refreshToolStatus() {
        if (toolInfo != null) toolInfo.setText(tools.isChecked()
            ? "Enabled for this session. Tool category limits still apply."
            : "Disabled. Enable to let EdUo request device tools.");
    }
    private void welcome() {
        addBubble("EdUo", "Your phone, connected to the models you choose.\n\nUse the Settings tab to connect a provider and choose a model. Open Permissions to grant folder access and enable device tools. The offline demo works without an API key.\n\nFile access stays inside your selected folder. Opening an app does not grant control inside it.", MINT);
        LinearLayout suggestions = row();
        String[] labels = "demo".equals(config.provider)
            ? new String[]{"Device info", "Apps", "Files"}
            : new String[]{"Plan my day", "Explain a topic", "Help with a task"};
        for (String label : labels) {
            Button b = button(label, false); b.setTextSize(11); weighted(suggestions, b, 1);
            b.setOnClickListener(v -> { input.setText(label); input.setSelection(input.length()); });
        }
        history.addView(suggestions);
    }
    private void refreshLabels() {
        subtitle.setText(config.displayName() + (config.model.isEmpty() ? "" : " · " + config.model));
        FolderAccess.State access = FolderAccess.inspect(this, settings.folderUri());
        folderInfo.setText(access.summary());
        folderInfo.setTextColor(access.read ? MINT : GOLD);
        folder.setText(access.selected ? "Change folder" : "Folder");
        revokeFolder.setEnabled(!busy && access.selected);
        settingsInfo.setText(config.displayName() + (config.model.isEmpty() ? "" : "\n" + config.model));
        input.setHint("demo".equals(config.provider) ? "Try: Device info" : "Type a request…");
        refreshToolStatus();
    }
    private void addBubble(String who, String message, int accent) {
        if (!alive) return;
        // Bound rendered text separately from the provider transcript.
        if (++renderedMessages > 90) {
            while (history.getChildCount() > 60) history.removeViewAt(0); renderedMessages = 60;
        }
        LinearLayout bubble = vertical(); bubble.setPadding(dp(14), dp(11), dp(14), dp(12));
        bubble.setBackground(background("You".equals(who) ? 0xFF1B302F : CARD, 17, 0));
        TextView by = text(who, 11, accent); by.setTypeface(Typeface.DEFAULT, Typeface.BOLD); bubble.addView(by);
        String visible = message.length() > 36000 ? message.substring(0, 36000) + "\n[Display truncated]" : message;
        TextView body = text(visible, 15, INK); body.setTextIsSelectable(true); body.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        body.setSaveEnabled(false); body.setPadding(0, dp(5), 0, 0); bubble.addView(body);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(10);
        history.addView(bubble, lp); scroll.post(() -> { if (alive) scroll.fullScroll(View.FOCUS_DOWN); });
    }
    private void toolEntry(String message) {
        TextView t = text("↳ " + message, 11, MUTED); t.setPadding(dp(10), dp(3), dp(10), dp(8)); history.addView(t);
    }
    private void setBusy(boolean value) {
        busy = value; send.setVisibility(value ? View.GONE : View.VISIBLE); stop.setVisibility(value ? View.VISIBLE : View.GONE);
        for (Button control : idleControls) control.setEnabled(!value);
        tools.setEnabled(!value); input.setEnabled(!value); refreshLabels();
        status.setText(value ? "Starting…" : "Ready");
    }
    private void send() {
        if (busy || !alive) return;
        String query = input.getText().toString().trim(); if (query.isEmpty()) return;
        final Config selected = config;
        if (!"demo".equals(selected.provider)) {
            try { selected.validate(); } catch(Exception e) { error(AgentSession.safeError(e)); showSettings(); return; }
        }
        final boolean enabled = tools.isChecked(); final String tree = settings.folderUri();
        final long id = ++taskId; final AtomicBoolean stopFlag = new AtomicBoolean(false); cancelled = stopFlag;
        input.setText(""); addBubble("You", query, GOLD); setBusy(true);
        InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        final AgentSession.Host host = new AgentSession.Host() {
            private void post(Runnable action) { ui.post(() -> { if (alive && id == taskId) action.run(); }); }
            public void status(String s) { post(() -> status.setText(s)); }
            public void assistant(String s) { post(() -> addBubble("EdUo", s, MINT)); }
            public void tool(String s) { post(() -> toolEntry(s)); }
            public boolean approve(String title, String detail, AtomicBoolean flag) throws Exception {
                return awaitApproval(title, detail, flag, id);
            }
        };
        worker.execute(() -> {
            try { session.run(selected, query, enabled, tree, new ToolExecutor(getApplicationContext(), tree, stopFlag), host, stopFlag, settings.agentSettings()); }
            catch(Exception e) {
                String why = stopFlag.get() ? "Task stopped. Actions completed before stopping are not automatically undone."
                        : redact(AgentSession.safeError(e), selected.apiKey);
                ui.post(() -> { if (alive && id == taskId) addBubble("Status", why, GOLD); });
            } finally {
                ui.post(() -> { if (alive && id == taskId) { dismissApproval(); setBusy(false); } });
            }
        });
    }
    private boolean awaitApproval(String title, String detail, AtomicBoolean flag, long id) throws Exception {
        if (flag.get() || !alive) return false;
        Approval approval = new Approval(); pending = approval;
        ui.post(() -> {
            if (!alive || !resumed || flag.get() || id != taskId || isFinishing()) { approval.finish(false); return; }
            ScrollView sc = new ScrollView(this); TextView description = text(detail, 14, INK);
            description.setTextIsSelectable(true); description.setPadding(dp(22), dp(12), dp(22), dp(12));
            description.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG); sc.addView(description);
            approval.dialog = new AlertDialog.Builder(this).setTitle(title).setView(sc)
                .setPositiveButton("Allow once", (d,w) -> approval.finish(!flag.get() && resumed))
                .setNegativeButton("Deny", (d,w) -> approval.finish(false)).create();
            approval.dialog.setOnCancelListener(d -> approval.finish(false)); approval.dialog.show();
            Window win = approval.dialog.getWindow(); if(win != null) win.setLayout(-1, dp(450));
        });
        try {
            // Cancellation wakes the latch through cancelRunning; timeout is fail-closed.
            boolean answered = approval.latch.await(120, TimeUnit.SECONDS);
            return answered && approval.allowed && !flag.get() && alive;
        } finally {
            ui.post(() -> { if (approval.dialog != null) approval.dialog.dismiss(); if (pending == approval) pending = null; });
        }
    }
    private void dismissApproval() {
        Approval a = pending; pending = null;
        if (a != null) { a.finish(false); if(a.dialog != null) a.dialog.dismiss(); }
    }
    private void cancelRunning(boolean explicit) {
        if (!busy) return;
        cancelled.set(true); session.cancel(); dismissApproval();
        status.setText(explicit ? "Stopping…" : "Stopped in background…");
    }
    private void confirmTools() {
        boolean local = "demo".equals(config.provider);
        String body = "Tools can read text files in your selected folder and list apps and device information.\n\n"
            + "Writing files, creating folders, and opening apps or links require approval each time.\n\n"
            + (local ? "The offline demo does not send requests to a provider."
                     : "File contents and tool results are sent to your selected provider as part of the conversation. Only select a suitable folder.");
        new AlertDialog.Builder(this).setTitle("Enable device tools").setMessage(body)
            .setPositiveButton("Enable", (d,w) -> { if (!busy && resumed) setToolsEnabled(true); })
            .setNegativeButton("Cancel", null).show();
    }
    private void chooseFolder() {
        if (busy) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try { startActivityForResult(intent, FOLDER_REQUEST); }
        catch(ActivityNotFoundException e) { error("The Android folder picker is unavailable on this device."); }
    }
    private void revokeFolderAccess() {
        if (busy || settings.folderUri().isEmpty()) return;
        new AlertDialog.Builder(this).setTitle("Revoke folder access?")
            .setMessage("EdUo will stop using this folder. Files already created will stay in place.")
            .setNegativeButton("Cancel", null).setPositiveButton("Revoke", (d,w) -> {
                if (busy) return;
                try {
                    FolderAccess.release(this, settings.folderUri()); settings.saveFolder("");
                    refreshLabels(); Toast.makeText(this, "Folder access revoked", Toast.LENGTH_SHORT).show();
                } catch (Exception e) { error("Folder access could not be fully revoked. Review Android app settings and try again."); refreshLabels(); }
            }).show();
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 101 && result == RESULT_OK) {
            config = settings.current(); tools.setChecked(false); session.clear();
            history.removeAllViews(); renderedMessages = 0; refreshLabels(); welcome();
            if (!settings.lastError().isEmpty()) addBubble("Storage", settings.lastError(), GOLD);
            return;
        }
        if (request != FOLDER_REQUEST || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try {
            FolderAccess.validate(uri, flags);
            String old = settings.folderUri();
            getContentResolver().takePersistableUriPermission(uri, flags);
            FolderAccess.State access = FolderAccess.inspect(this, uri.toString());
            if (!access.read) throw new SecurityException("No persisted read access");
            settings.saveFolder(uri.toString());
            if (!old.equals(uri.toString())) {
                try { FolderAccess.release(this, old); }
                catch (RuntimeException ex) { error("New folder selected. Android could not revoke the previous folder permission; review app settings."); }
            }
            refreshLabels();
            addBubble("Folder", access.write ? "Folder access saved for reading and writing." : "Read-only folder access saved. Writing is unavailable for this folder.", MINT);
        } catch(Exception e) { error("Could not save folder access. Choose a readable folder in the Android picker."); refreshLabels(); }
    }
    private void error(String message) { new AlertDialog.Builder(this).setTitle("EdUo").setMessage(message).setPositiveButton("OK", null).show(); }
    private void showSettings() { showSettings("PROVIDERS"); }
    private void showSettings(String section) {
        if (busy) return;
        startActivityForResult(new Intent(this, SettingsActivity.class).putExtra("tab", section), 101);
    }
    private static String redact(String value, String secret) {
        return secret == null || secret.isEmpty() ? value : value.replace(secret, "[API key hidden]");
    }
    @Override protected void onResume() {
        super.onResume(); resumed = true; if (settings != null && folderInfo != null) refreshLabels();
    }
    @Override public void onBackPressed() {
        if (selectedTab != 0) { selectTab(0); return; }
        super.onBackPressed();
    }
    @Override protected void onPause() { resumed=false; super.onPause(); }
    @Override protected void onStop() { cancelRunning(false); super.onStop(); }
    @Override protected void onDestroy() {
        alive=false; cancelled.set(true); session.cancel(); dismissApproval(); worker.shutdownNow(); ui.removeCallbacksAndMessages(null); super.onDestroy();
    }
}
