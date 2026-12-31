package app.madar.phone;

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
    private TextView status, subtitle, folderInfo;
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
        b.setTextColor(accent ? BG : INK); b.setMinHeight(dp(42)); b.setMinimumHeight(dp(42));
        b.setMinWidth(0); b.setMinimumWidth(0); b.setPadding(dp(12), dp(6), dp(12), dp(6));
        b.setBackground(background(accent ? MINT : CARD, 13, accent ? 0 : LINE)); return b;
    }
    private void weighted(LinearLayout row, View child, float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.setMarginEnd(dp(6)); row.addView(child, lp);
    }
    private void buildUi() {
        LinearLayout root = vertical(); root.setBackgroundColor(BG); root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.setPadding(dp(16), dp(12), dp(16), dp(8)); setContentView(root);
        LinearLayout brand = row();
        TextView logo = text("◎", 38, MINT); logo.setGravity(Gravity.CENTER);
        brand.addView(logo, new LinearLayout.LayoutParams(dp(50), dp(58)));
        LinearLayout title = vertical();
        TextView name = text("Madar", 27, INK); name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.addView(name); title.addView(text("Your assistant, on your phone", 12, MUTED));
        brand.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView version = text("PREVIEW\n0.1.1", 10, MINT); version.setGravity(Gravity.CENTER);
        version.setPadding(dp(10), dp(7), dp(10), dp(7)); version.setBackground(background(0xFF18372F, 12, 0));
        brand.addView(version); root.addView(brand);
        subtitle = text("", 12, MUTED); subtitle.setPadding(dp(3), dp(10), 0, dp(10)); root.addView(subtitle);
        LinearLayout bar = row();
        options = button("Settings", false); folder = button("Folder", false); fresh = button("New chat", false);
        weighted(bar, options, 1); weighted(bar, folder, 1); weighted(bar, fresh, 1.25f); root.addView(bar);
        options.setOnClickListener(v -> showSettings()); folder.setOnClickListener(v -> chooseFolder());
        fresh.setOnClickListener(v -> { session.clear(); history.removeAllViews(); renderedMessages = 0; welcome(); });
        LinearLayout toolRow = row(); toolRow.setPadding(dp(4), dp(9), dp(4), dp(5));
        tools = new Switch(this); tools.setText("Device tools  "); tools.setTextColor(INK); tools.setTextSize(13);
        toolRow.addView(tools, new LinearLayout.LayoutParams(0, -2, 1));
        TextView consent = text("Only with your permission", 11, MINT); toolRow.addView(consent); root.addView(toolRow);
        tools.setOnCheckedChangeListener((b, enabled) -> { if (enabled && !busy) confirmTools(); });
        folderInfo = text("", 11, MUTED); folderInfo.setMaxLines(2); root.addView(folderInfo);
        View divider = new View(this); divider.setBackgroundColor(LINE);
        LinearLayout.LayoutParams div = new LinearLayout.LayoutParams(-1, dp(1)); div.topMargin = dp(10);
        root.addView(divider, div);
        scroll = new ScrollView(this); scroll.setFillViewport(true); scroll.setClipToPadding(false);
        scroll.setPadding(0, dp(14), 0, dp(10));
        history = vertical(); scroll.addView(history, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        status = text("Ready", 11, MINT); status.setPadding(dp(3), dp(3), dp(3), dp(7)); root.addView(status);
        LinearLayout composer = row(); composer.setGravity(Gravity.BOTTOM);
        input = new EditText(this); input.setTextColor(INK); input.setHintTextColor(MUTED);
        input.setTextSize(15); input.setHint("Type a request…"); input.setMaxLines(5); input.setMinLines(1);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setBackground(background(CARD, 17, LINE)); input.setPadding(dp(14), dp(10), dp(14), dp(10));
        input.setContentDescription("Your message to Madar"); input.setSaveEnabled(false);
        input.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(12000) });
        LinearLayout.LayoutParams ed = new LinearLayout.LayoutParams(0, -2, 1); ed.setMarginEnd(dp(8)); composer.addView(input, ed);
        send = button("Send", true); send.setContentDescription("Send message"); composer.addView(send);
        stop = button("Stop", false); stop.setTextColor(GOLD); stop.setVisibility(View.GONE); composer.addView(stop);
        root.addView(composer); send.setOnClickListener(v -> send()); stop.setOnClickListener(v -> cancelRunning(true));
        TextView footer = text("Writes and app launches require approval • No root", 10, MUTED);
        footer.setPadding(0, dp(8), 0, 0); footer.setGravity(Gravity.CENTER); root.addView(footer);
    }
    private void welcome() {
        addBubble("Madar", "Hi. Let's get something done.\n\nChoose a provider in Settings for AI chat, or try local commands without an API key.\n\nFile access is limited to your selected folder. Launching an app does not grant control inside it.", MINT);
        LinearLayout suggestions = row();
        String[] labels = {"Device info", "Apps", "Files"};
        for (String label : labels) {
            Button b = button(label, false); b.setTextSize(11); weighted(suggestions, b, 1);
            b.setOnClickListener(v -> { input.setText(label); input.setSelection(input.length()); });
        }
        history.addView(suggestions);
    }
    private void refreshLabels() {
        subtitle.setText(config.displayName() + (config.model.isEmpty() ? "" : " · " + config.model));
        folderInfo.setText(settings.folderUri().isEmpty() ? "Files: No folder selected" : "Files: Folder selected • Tap Folder to change it");
        input.setHint("demo".equals(config.provider) ? "Try: Device info" : "Type a request…");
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
        options.setEnabled(!value); folder.setEnabled(!value); fresh.setEnabled(!value); tools.setEnabled(!value); input.setEnabled(!value);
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
            public void assistant(String s) { post(() -> addBubble("Madar", s, MINT)); }
            public void tool(String s) { post(() -> toolEntry(s)); }
            public boolean approve(String title, String detail, AtomicBoolean flag) throws Exception {
                return awaitApproval(title, detail, flag, id);
            }
        };
        worker.execute(() -> {
            try { session.run(selected, query, enabled, tree, new ToolExecutor(getApplicationContext(), tree, stopFlag), host, stopFlag); }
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
            + "Writing files, creating folders, and opening apps or links require approval each time. Tools cannot access private app files or control other apps.\n\n"
            + (local ? "The offline demo does not send requests to an AI provider."
                     : "Important: File contents and tool results are sent to your selected AI provider as part of the conversation. Only select a suitable folder.");
        new AlertDialog.Builder(this).setTitle("Enable device tools").setMessage(body)
            .setPositiveButton("Enable", (d,w) -> {})
            .setNegativeButton("Cancel", (d,w) -> tools.setChecked(false))
            .setOnCancelListener(d -> tools.setChecked(false)).show();
    }
    private void chooseFolder() {
        if (busy) return;
        String[] choices = settings.folderUri().isEmpty() ? new String[]{"Choose folder"} : new String[]{"Change folder", "Revoke folder access"};
        new AlertDialog.Builder(this).setTitle("Madar files").setItems(choices, (d,w) -> {
            if (w == 1) { releaseFolder(settings.folderUri()); settings.saveFolder(""); refreshLabels(); return; }
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
            try { startActivityForResult(intent, FOLDER_REQUEST); }
            catch(ActivityNotFoundException e) { error("The Android folder picker is unavailable on this device."); }
        }).show();
    }
    private void releaseFolder(String value) {
        if(value.isEmpty()) return;
        try {
            Uri uri = Uri.parse(value);
            for (android.content.UriPermission p : getContentResolver().getPersistedUriPermissions()) {
                if (uri.equals(p.getUri())) {
                    int flags = (p.isReadPermission() ? Intent.FLAG_GRANT_READ_URI_PERMISSION : 0)
                        | (p.isWritePermission() ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0);
                    getContentResolver().releasePersistableUriPermission(uri, flags); break;
                }
            }
        } catch(Exception ignored) { /* Already revoked by the document provider. */ }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != FOLDER_REQUEST || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try {
            getContentResolver().takePersistableUriPermission(uri, flags);
            String old = settings.folderUri(); settings.saveFolder(uri.toString());
            if (!old.equals(uri.toString())) releaseFolder(old); refreshLabels();
            addBubble("Folder", "Folder access saved. Madar can only work with files inside it while tools are enabled.", MINT);
        } catch(Exception e) { error("Could not save folder access. Choose an available folder in the Android picker."); }
    }
    private void error(String message) { new AlertDialog.Builder(this).setTitle("Madar").setMessage(message).setPositiveButton("OK", null).show(); }
    private EditText field(String hint, String value, boolean secret) {
        EditText e = new EditText(this); e.setSingleLine(true); e.setTextSize(14); e.setTextColor(INK); e.setHintTextColor(MUTED);
        e.setHint(hint); e.setText(value); e.setPadding(dp(12), dp(10), dp(12), dp(10));
        e.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); e.setTextDirection(View.TEXT_DIRECTION_LTR);
        e.setInputType(InputType.TYPE_CLASS_TEXT | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD));
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if (secret) e.setSaveEnabled(false);
        e.setBackground(background(BG, 10, LINE)); return e;
    }
    private void labeled(LinearLayout box, String label, View field) {
        TextView name = text(label, 12, MUTED); name.setPadding(0, dp(12), 0, dp(5)); box.addView(name);
        box.addView(field, new LinearLayout.LayoutParams(-1, -2));
    }
    private void showSettings() {
        if(busy) return;
        String[] ids = {"demo", "openai", "claude", "gemini", "custom"};
        String[] labels = {"Offline demo · No API key", "OpenAI", "Claude", "Gemini", "OpenAI-compatible"};
        ScrollView sc = new ScrollView(this); LinearLayout box = vertical();
        box.setPadding(dp(22), dp(8), dp(22), dp(20)); box.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); sc.addView(box);
        Spinner provider = new Spinner(this); ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels);
        provider.setAdapter(adapter); labeled(box, "Provider", provider);
        EditText model = field("Model ID", config.model, false), endpoint = field("https://…/v1", config.baseUrl, false);
        // Never prepopulate the secret into an editable field; blank preserves the stored key.
        EditText key = field("New API key; leave blank to keep the saved key", "", true);
        labeled(box, "Model · Editable", model); labeled(box, "API base URL · HTTPS only", endpoint); labeled(box, "API key", key);
        CheckBox reveal = new CheckBox(this); reveal.setText("Show new API key"); reveal.setTextSize(12); box.addView(reveal);
        reveal.setOnCheckedChangeListener((b,v) -> { key.setTransformationMethod(v ? null : android.text.method.PasswordTransformationMethod.getInstance()); key.setSelection(key.length()); });
        TextView note = text("A ChatGPT or Claude subscription does not include API credit. You need a provider API key; charges apply to your provider account.\n\nDefault model names are editable. Test the connection with your own key. Chat stays in memory and is cleared when the app closes.", 12, MUTED);
        note.setPadding(0, dp(14), 0, dp(10)); box.addView(note);
        TextView privacy = text("Your API key is encrypted using Android Keystore. Your conversation and tool results are sent to your chosen API endpoint. Use a trusted endpoint.", 12, GOLD); box.addView(privacy);
        Button wipe = button("Delete all saved API keys", false);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-1,-2); wp.topMargin=dp(14); box.addView(wipe,wp);
        int selected=0; for(int i=0;i<ids.length;i++) if(ids[i].equals(config.provider)) selected=i;
        provider.setSelection(selected);
        final String[] loaded = {null};
        provider.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> p) {}
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if(ids[pos].equals(loaded[0])) return;
                loaded[0] = ids[pos]; Config profile = settings.profile(ids[pos]);
                model.setText(profile.model); endpoint.setText(profile.baseUrl); key.setText("");
                boolean active = !ids[pos].equals("demo"); model.setEnabled(active); endpoint.setEnabled(active); key.setEnabled(active);
                if (!settings.lastError().isEmpty()) note.setText(settings.lastError() + "\nThe old key was not deleted. Enter a new key or delete saved keys.");
            }
        });
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Madar settings").setView(sc)
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create();
        wipe.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Delete API keys?")
            .setMessage("All provider API keys will be deleted from Madar. Your provider accounts will not change.")
            .setPositiveButton("Delete", (d,w) -> {
                try { settings.clearSecrets(); config=settings.current(); key.setText(""); refreshLabels(); session.clear(); tools.setChecked(false);
                    Toast.makeText(this,"API keys deleted",Toast.LENGTH_SHORT).show(); }
                catch(Exception e) { error(AgentSession.safeError(e)); }
            }).setNegativeButton("Cancel",null).show());
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                String id = ids[provider.getSelectedItemPosition()]; Config old = settings.profile(id);
                String newKey = key.getText().toString().trim();
                String address = endpoint.getText().toString().trim();
                if (!old.apiKey.isEmpty() && newKey.isEmpty() && !sameOrigin(old.baseUrl, address)) {
                    error("The API endpoint changed to a different origin. Enter your key manually to confirm sending it to the new endpoint."); return;
                }
                Config next = new Config(id, newKey.isEmpty() ? old.apiKey : newKey,
                    model.getText().toString().trim(), address);
                settings.save(next); config=settings.current(); tools.setChecked(false); session.clear();
                history.removeAllViews(); renderedMessages=0; refreshLabels(); welcome(); key.setText(""); dialog.dismiss();
            } catch(Exception e) { error(AgentSession.safeError(e)); }
        }));
        dialog.setOnDismissListener(d -> key.setText("")); dialog.show();
    }
    private static String redact(String value, String secret) {
        return secret == null || secret.isEmpty() ? value : value.replace(secret, "[API key hidden]");
    }
    private static boolean sameOrigin(String left, String right) {
        try {
            java.net.URI a = new java.net.URI(left), b = new java.net.URI(right);
            int ap = a.getPort() == -1 ? 443 : a.getPort(), bp = b.getPort() == -1 ? 443 : b.getPort();
            return "https".equalsIgnoreCase(b.getScheme()) && a.getHost() != null
                && a.getHost().equalsIgnoreCase(b.getHost()) && ap == bp;
        } catch (Exception ignored) { return false; }
    }
    @Override protected void onResume() { super.onResume(); resumed=true; }
    @Override protected void onPause() { resumed=false; super.onPause(); }
    @Override protected void onStop() { cancelRunning(false); super.onStop(); }
    @Override protected void onDestroy() {
        alive=false; cancelled.set(true); session.cancel(); dismissApproval(); worker.shutdownNow(); ui.removeCallbacksAndMessages(null); super.onDestroy();
    }
}
