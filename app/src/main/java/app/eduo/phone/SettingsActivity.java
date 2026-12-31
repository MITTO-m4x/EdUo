package app.eduo.phone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

/** Full-screen, explicit-save settings. No network operation runs on opening this page. */
public final class SettingsActivity extends Activity {
    private static final int BG = 0xFF080B10;
    private static final int PANEL = 0xFF10161D;
    private static final int TEXT = 0xFFF2F6FC;
    private static final int MUTED = 0xFF9AA7B6;
    private static final int ACCENT = 0xFFA9D8FF;
    private static final int BORDER = 0xFF25303C;
    private static final int EXPORT = 301;
    private static final String[] TABS = {"PROVIDERS", "MODELS", "AGENT", "PRIVACY", "ABOUT"};
    private static final String[] API_TYPES = {"auto", "chat_completions", "responses"};
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<LinearLayout> pages = new ArrayList<>();
    private final List<Button> tabs = new ArrayList<>();
    private final List<ModelCatalogClient.Model> models = new ArrayList<>();
    private final List<ModelCatalogClient.Model> visibleModels = new ArrayList<>();
    private final List<String> modelLabels = new ArrayList<>();
    private SettingsStore store;
    private String providerId;
    private Spinner providerSpinner, apiTypeSpinner;
    private LinearLayout apiTypeControls;
    private String formApiType = "auto";
    private EditText endpoint, model, key, maxTokens, temperature, connectTimeout, readTimeout;
    private EditText rounds, calls, contextChars, systemPrompt, search;
    private CheckBox useTemperature, fileRead, fileWrite, apps, browser, device, confirmReads;
    private TextView providerNotes, keyStatus, selectedModel, catalogStatus, error;
    private Button fetchButton;
    private ArrayAdapter<String> modelAdapter;
    private LinearLayout suggested;
    private boolean loading, dirty, agentDirty, alive, spinnerInternal;
    private int generation;
    private Future<?> fetchTask;
    private AtomicBoolean cancellation;
    private ModelCatalogClient catalogClient;

    @Override protected void attachBaseContext(Context base) {
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.setLocale(Locale.ENGLISH);
        cfg.setLayoutDirection(Locale.ENGLISH);
        super.attachBaseContext(base.createConfigurationContext(cfg));
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        alive = true;
        store = new SettingsStore(this);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        LinearLayout root = column();
        root.setBackgroundColor(BG);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        root.setSaveEnabled(false);
        root.setSaveFromParentEnabled(false);
        root.setPadding(dp(20), dp(12), dp(20), dp(12));
        LinearLayout header = row();
        Button back = button("‹ Back", false);
        back.setOnClickListener(v -> requestBack());
        header.addView(back);
        LinearLayout heading = column();
        heading.setPadding(dp(12), 0, 0, 0);
        heading.addView(text("Settings", 28, TEXT, true));
        heading.addView(text("EdUo / 0.5.0", 12, MUTED, false));
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header);
        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setClipToPadding(false);
        tabScroll.setPadding(0, dp(14), 0, dp(8));
        LinearLayout tabRow = row();
        for (int i = 0; i < TABS.length; i++) {
            final int index = i;
            String label = TABS[i].substring(0, 1) + TABS[i].substring(1).toLowerCase(Locale.ENGLISH);
            Button tab = button(label, false);
            tab.setTextSize(13);
            tab.setContentDescription(label + " settings tab");
            tab.setOnClickListener(v -> selectTab(index));
            tabs.add(tab);
            tabRow.addView(tab);
        }
        tabScroll.addView(tabRow);
        root.addView(tabScroll);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        LinearLayout content = column();
        scroll.addView(content);
        for (int i = 0; i < TABS.length; i++) {
            LinearLayout page = column();
            page.setPadding(0, dp(12), 0, dp(20));
            pages.add(page);
            content.addView(page, new LinearLayout.LayoutParams(-1, -2));
        }
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        buildProviders(pages.get(0));
        buildModels(pages.get(1));
        buildAgent(pages.get(2));
        buildPrivacy(pages.get(3));
        buildAbout(pages.get(4));
        error = text("", 13, Color.rgb(255, 183, 170), false);
        error.setVisibility(View.GONE);
        root.addView(error);
        LinearLayout footer = column();
        footer.setPadding(0, dp(12), 0, 0);
        Button save = button("Save changes", true);
        save.setOnClickListener(v -> save());
        footer.addView(save, new LinearLayout.LayoutParams(-1, dp(52)));
        TextView saveNote = text("Save to apply your settings.", 11, MUTED, false);
        saveNote.setGravity(Gravity.CENTER);
        saveNote.setPadding(0, dp(8), 0, 0);
        footer.addView(saveNote);
        root.addView(footer);
        setContentView(root);
        Config current = store.current();
        String startupError = store.lastError();
        loadProvider(current.provider);
        loadAgent(store.agentSettings());
        String initialTab = getIntent().getStringExtra("tab");
        int initial = 0;
        if (initialTab != null) for (int i = 0; i < TABS.length; i++) {
            if (TABS[i].equalsIgnoreCase(initialTab)) initial = i;
        }
        selectTab(initial);
        dirty = false;
        if (startupError != null && !startupError.isEmpty()) showError(startupError);
    }

    private void buildProviders(LinearLayout page) {
        intro(page, "Your provider, your connection", "Choose a saved profile. Nothing is contacted until you fetch models or send a message from the main screen.");
        LinearLayout card = card(page);
        label(card, "Provider profile");
        providerSpinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, ProviderCatalog.names());
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        providerSpinner.setAdapter(adapter);
        providerSpinner.setPopupBackgroundDrawable(shape(PANEL, 12));
        card.addView(providerSpinner, new LinearLayout.LayoutParams(-1, dp(52)));
        providerNotes = note(card, "");
        apiTypeControls = column();
        label(apiTypeControls, "API format");
        apiTypeSpinner = new Spinner(this);
        apiTypeSpinner.setContentDescription("API format");
        ArrayAdapter<String> formats = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item,
                new String[]{"Auto", "Chat Completions", "Responses"});
        formats.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        apiTypeSpinner.setAdapter(formats);
        apiTypeSpinner.setPopupBackgroundDrawable(shape(PANEL, 12));
        apiTypeControls.addView(apiTypeSpinner, new LinearLayout.LayoutParams(-1, dp(52)));
        note(apiTypeControls, "Choose Responses when your endpoint requires it. Auto starts with Chat Completions and switches only after an explicit endpoint-retirement error.");
        card.addView(apiTypeControls);
        apiTypeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(AdapterView<?> parent) { }
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (view instanceof TextView) ((TextView)view).setTextColor(TEXT);
                String selected = API_TYPES[position];
                if (loading || selected.equals(formApiType)) return;
                formApiType = selected; dirty = true;
            }
        });
        endpoint = field(card, "API base URL", "https://…", false, false);
        model = field(card, "Model ID", "Exact model identifier", false, false);
        key = field(card, "API key", "Leave empty to keep the saved key", false, false);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setSaveEnabled(false);
        key.setSaveFromParentEnabled(false);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        key.setAutofillHints((String[]) null);
        keyStatus = note(card, "");
        CheckBox reveal = check(card, "Show entered key", false);
        reveal.setOnCheckedChangeListener((b, checked) -> {
            int position = key.getSelectionStart();
            key.setInputType(InputType.TYPE_CLASS_TEXT | (checked ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            key.setTypeface(Typeface.MONOSPACE);
            key.setSelection(Math.max(0, Math.min(position, key.length())));
        });
        Button forget = button("Forget this provider’s saved key", false);
        forget.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Forget saved key?")
                .setMessage("Only the saved API key for " + provider().name + " will be removed. The endpoint and model remain.")
                .setNegativeButton("Cancel", null).setPositiveButton("Forget key", (d, w) -> {
                    try {
                        store.clearProviderKey(providerId);
                        setResult(RESULT_OK);
                        key.setText("");
                        refreshKeyStatus();
                        toast("Saved key removed");
                    } catch (Exception ex) { showError("Could not remove the saved key. Check device storage and try again."); }
                }).show());
        card.addView(forget);
        Button reset = button("Reset this form to provider defaults", false);
        reset.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Reset current form?")
                .setMessage("Use this provider’s suggested endpoint, model and generation settings. The saved API key is not deleted.")
                .setNegativeButton("Cancel", null).setPositiveButton("Reset form", (d, w) -> {
                    applyConfig(Config.defaults(providerId));
                    dirty = true;
                    refreshKeyStatus();
                }).show());
        page.addView(reset);
        note(page, "Incomplete profiles can be saved. A saved profile is not a connection test. API keys are never shown here after storage.");
        providerSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(AdapterView<?> parent) { }
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (view instanceof TextView) ((TextView) view).setTextColor(TEXT);
                String requested = ProviderCatalog.ids()[position];
                if (spinnerInternal || requested.equals(providerId)) return;
                if (dirty && providerId != null) {
                    final String previous = providerId;
                    new AlertDialog.Builder(SettingsActivity.this).setTitle("Switch provider profile?")
                            .setMessage("Unsaved provider edits will be replaced by the selected provider’s saved profile. Agent controls stay as entered.")
                            .setNegativeButton("Keep editing", (d, w) -> selectProviderSpinner(previous))
                            .setPositiveButton("Switch profile", (d, w) -> loadProvider(requested))
                            .setOnCancelListener(d -> selectProviderSpinner(previous)).show();
                } else loadProvider(requested);
            }
        });
        watch(endpoint, true);
        watch(model, false);
        watch(key, true);
    }

    private void buildModels(LinearLayout page) {
        intro(page, "Models & generation", "Suggestions are examples, not live availability. Model discovery is explicit, uses the current unsaved endpoint and key, and never sends a chat request.");
        LinearLayout catalog = card(page);
        selectedModel = text("", 17, ACCENT, true);
        catalog.addView(selectedModel);
        suggested = column();
        catalog.addView(suggested);
        fetchButton = button("Fetch models", true);
        fetchButton.setOnClickListener(v -> fetchModels());
        catalog.addView(fetchButton);
        catalogStatus = note(catalog, "Not fetched. Model capabilities are unknown until verified by the provider.");
        search = field(catalog, "Filter fetched models", "Search model ID or name", false, false);
        ListView list = new ListView(this);
        list.setBackgroundColor(PANEL);
        modelAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, modelLabels) {
            @Override public View getView(int position, View convert, ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convert, parent);
                view.setTextColor(TEXT);
                view.setTextSize(14);
                view.setMaxLines(3);
                return view;
            }
        };
        list.setAdapter(modelAdapter);
        list.setOnItemClickListener((parent, view, position, id) -> chooseModel(visibleModels.get(position).id));
        catalog.addView(list, new LinearLayout.LayoutParams(-1, dp(280)));
        search.addTextChangedListener(new SimpleWatcher() {
            @Override public void afterTextChanged(Editable s) { filterModels(); }
        });
        LinearLayout generation = card(page);
        label(generation, "Request controls");
        maxTokens = field(generation, "Maximum output tokens · 256–65,536", "4096", true, false);
        useTemperature = check(generation, "Set a custom temperature", false);
        temperature = field(generation, "Temperature (optional)", "Provider default when switched off", true, true);
        temperature.setEnabled(false);
        useTemperature.setOnCheckedChangeListener((b, enabled) -> {
            temperature.setEnabled(enabled);
            if (!loading) dirty = true;
        });
        note(generation, "Some reasoning models reject temperature. Leave it off to use the model’s own default. Token limits and supported features vary by model.");
        connectTimeout = field(generation, "Connection timeout · 5–120 seconds", "30", true, false);
        readTimeout = field(generation, "Response timeout · 10–300 seconds", "120", true, false);
        for (EditText field : new EditText[]{maxTokens, temperature, connectTimeout, readTimeout}) watch(field, false);
    }

    private void buildAgent(LinearLayout page) {
        intro(page, "Agent boundaries", "Control the agent’s budget and which tools it may request. Turning a tool off blocks its use; turning it on does not bypass confirmations or Android permissions.");
        LinearLayout budget = card(page);
        label(budget, "Run budget");
        rounds = field(budget, "Maximum reasoning rounds · 1–20", "10", true, false);
        calls = field(budget, "Maximum tool calls per run · 1–48", "24", true, false);
        contextChars = field(budget, "Maximum context characters · 32,000–300,000", "180000", true, false);
        LinearLayout tools = card(page);
        label(tools, "Tool permissions");
        fileRead = check(tools, "Read files in the selected folder", true);
        fileWrite = check(tools, "Request file writes in the selected folder", true);
        apps = check(tools, "Request opening installed apps", true);
        browser = check(tools, "Request opening web links", true);
        device = check(tools, "Read basic device information", true);
        confirmReads = check(tools, "Ask before reading files", false);
        note(tools, "File writes and app / browser launches always require confirmation. These mandatory checks cannot be disabled here. The main-screen launch toggle is independent.");
        LinearLayout promptCard = card(page);
        systemPrompt = field(promptCard, "Additional system instructions", "Optional guidance for this provider profile", false, false);
        systemPrompt.setSingleLine(false);
        systemPrompt.setMinLines(5);
        systemPrompt.setMaxLines(12);
        systemPrompt.setGravity(Gravity.TOP | Gravity.START);
        systemPrompt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        systemPrompt.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(12000)});
        note(promptCard, "Up to 12,000 characters. These instructions are sent to the selected external provider with your conversation; do not place secrets here.");
        for (EditText field : new EditText[]{rounds, calls, contextChars, systemPrompt}) watch(field, false);
        for (CheckBox toggle : new CheckBox[]{fileRead, fileWrite, apps, browser, device, confirmReads}) {
            toggle.setOnCheckedChangeListener((b, value) -> { if (!loading) { dirty = true; agentDirty = true; } });
        }
    }

    private void buildPrivacy(LinearLayout page) {
        intro(page, "Privacy & local storage", "You decide when a provider is contacted. Opening settings, changing providers and using the offline demo do not make model requests.");
        LinearLayout storage = card(page);
        label(storage, "API keys stay out of exports");
        note(storage, "Saved API keys are encrypted using Android Keystore-backed storage on this device. They are not displayed after saving, logged by this page, or placed in Android view state or autofill. A blank key field keeps the saved key only for the same endpoint origin.");
        note(storage, "A changed host or port never receives a retained key automatically. Re-enter a key for the new endpoint. Forgetting a key cannot revoke it at the provider; revoke it there if needed.");
        LinearLayout network = card(page);
        label(network, "What leaves the phone");
        note(network, "External AI providers receive submitted prompts, conversation context and any approved tool results. Fetch models sends an authenticated catalog request to your configured API endpoint. Neither action runs automatically from settings.");
        note(network, "Disabled tools do not run or send their tool output. File access remains limited to the folder granted through Android’s folder picker. This app does not grant itself new system permissions.");
        Button clear = button("Clear all saved API keys", false);
        clear.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Clear every saved API key?")
                .setMessage("Keys for all provider profiles will be removed from this device. Models, endpoints, agent settings and folder access remain. This cannot be undone.")
                .setNegativeButton("Cancel", null).setPositiveButton("Clear all keys", (d, w) -> {
                    try {
                        cancelFetch(false);
                        store.clearSecrets();
                        setResult(RESULT_OK);
                        key.setText("");
                        refreshKeyStatus();
                        toast("All saved API keys removed");
                    } catch (Exception ex) { showError("Could not clear API keys. Check device storage and try again."); }
                }).show());
        page.addView(clear);
        Button export = button("Export nonsecret saved settings…", false);
        export.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.setType("application/json");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.putExtra(Intent.EXTRA_TITLE, "eduo-settings.json");
            try { startActivityForResult(intent, EXPORT); }
            catch (RuntimeException ex) { showError("No document picker is available for exporting settings."); }
        });
        page.addView(export);
        note(page, "Export includes saved settings only, not edits on this screen, API keys or folder grants. Review any custom endpoint or instructions before sharing.");
    }

    private void buildAbout(LinearLayout page) {
        intro(page, "EdUo", "Version 0.5.0 · Native Android · English interface");
        LinearLayout architecture = card(page);
        label(architecture, "Provider engines");
        note(architecture, "OpenAI-compatible Chat Completions and Responses APIs, Anthropic Messages and Google Gemini. Built-in presets and separate custom profiles keep provider settings independent. API compatibility and model access depend on your provider and account.");
        label(architecture, "On-device boundaries");
        note(architecture, "Offline demo is local. External providers need network access. File operations use Android’s explicitly selected folder. App visibility and launches remain subject to Android restrictions; no root, shell or hidden service is used.");
        LinearLayout verification = card(page);
        label(verification, "Verification is not a connection test");
        note(verification, "A successful build checks source and packaging, not a live provider connection. Saving validates configuration shape only. Model suggestions do not promise availability, tool support or pricing. A fetched model list is provider metadata, not proof that chat will succeed.");
    }

    private void loadProvider(String id) {
        cancelFetch(false);
        providerId = id;
        Config profile = store.profile(id);
        String profileError = store.lastError();
        applyConfig(profile);
        selectProviderSpinner(id);
        refreshKeyStatus();
        if (profileError != null && !profileError.isEmpty()) showError(profileError);
        dirty = agentDirty;
    }

    private void applyConfig(Config config) {
        loading = true;
        formApiType = config.apiType;
        apiTypeControls.setVisibility("openai".equals(config.protocol()) ? View.VISIBLE : View.GONE);
        for (int i = 0; i < API_TYPES.length; i++)
            if (API_TYPES[i].equals(formApiType)) apiTypeSpinner.setSelection(i);
        endpoint.setText(config.baseUrl);
        model.setText(config.model);
        key.setText("");
        maxTokens.setText(String.valueOf(config.maxOutputTokens));
        useTemperature.setChecked(config.temperature != null);
        temperature.setText(config.temperature == null ? "" : String.valueOf(config.temperature));
        temperature.setEnabled(config.temperature != null);
        connectTimeout.setText(String.valueOf(config.connectTimeoutSeconds));
        readTimeout.setText(String.valueOf(config.readTimeoutSeconds));
        systemPrompt.setText(config.systemPrompt);
        ProviderCatalog.Provider p = provider();
        providerNotes.setText(p.notes + "\nProtocol: " + p.protocol + " · Tools: " + (p.supportsTools ? "protocol supported; model capability unknown" : "not supported by this preset") + ".");
        models.clear();
        filterModels();
        catalogStatus.setText("Not fetched for " + p.name + ". Model capabilities are unknown.");
        suggested.removeAllViews();
        suggested.addView(text("Suggested IDs · not live-verified", 12, MUTED, false));
        for (String suggestion : p.suggestedModels) {
            Button choice = button(suggestion, false);
            choice.setAllCaps(false);
            choice.setOnClickListener(v -> chooseModel(suggestion));
            suggested.addView(choice);
        }
        updateModelCaption();
        loading = false;
    }

    private void loadAgent(AgentSettings a) {
        loading = true;
        rounds.setText(String.valueOf(a.maxRounds));
        calls.setText(String.valueOf(a.maxToolCalls));
        contextChars.setText(String.valueOf(a.maxContextChars));
        fileRead.setChecked(a.fileRead);
        fileWrite.setChecked(a.fileWrite);
        apps.setChecked(a.apps);
        browser.setChecked(a.browser);
        device.setChecked(a.deviceInfo);
        confirmReads.setChecked(a.confirmReads);
        loading = false;
    }

    private Config formConfig(boolean discovery) {
        Config saved = store.profile(providerId); // Never reuse an old object containing a forgotten key.
        String keyReadError = store.lastError();
        String suppliedKey = value(key);
        String url = value(endpoint);
        if (suppliedKey.isEmpty() && keyReadError != null && !keyReadError.isEmpty() && !sameOrigin(saved.baseUrl, url)) {
            throw new IllegalArgumentException("The endpoint origin changed and the saved key is unavailable. Forget the saved key or enter a key for the new endpoint.");
        }
        if (suppliedKey.isEmpty() && !saved.apiKey.isEmpty()) {
            if (!sameOrigin(saved.baseUrl, url)) {
                throw new IllegalArgumentException("The endpoint origin changed. Enter a key for this endpoint; the saved key will not be sent to it.");
            }
            suppliedKey = saved.apiKey;
        }
        Double temp = null;
        if (useTemperature.isChecked()) {
            try { temp = Double.valueOf(value(temperature)); }
            catch (NumberFormatException e) { throw new IllegalArgumentException("Enter a valid temperature or switch custom temperature off."); }
            if (temp.isNaN() || temp.isInfinite()) throw new IllegalArgumentException("Temperature must be a finite number.");
        }
        Config cfg = new Config(providerId, suppliedKey, value(model), url,
                integer(maxTokens, "Maximum output tokens"), integer(connectTimeout, "Connection timeout"),
                integer(readTimeout, "Response timeout"), temp, systemPrompt.getText().toString(), formApiType);
        cfg.validateForStorage();
        if (discovery && provider().requiresKey && cfg.apiKey.isEmpty()) {
            throw new IllegalArgumentException("Enter an API key for " + provider().name + " before fetching models.");
        }
        return cfg;
    }

    private AgentSettings agentForm() {
        AgentSettings settings = new AgentSettings(integer(rounds, "Maximum reasoning rounds"),
                integer(calls, "Maximum tool calls"), integer(contextChars, "Maximum context characters"),
                fileRead.isChecked(), fileWrite.isChecked(), apps.isChecked(), browser.isChecked(),
                device.isChecked(), confirmReads.isChecked());
        settings.validate();
        return settings;
    }

    private void save() {
        clearError();
        try {
            Config config = formConfig(false);
            AgentSettings agent = agentForm(); // Validate both forms before writing either.
            store.save(config);
            store.saveAgentSettings(agent);
            dirty = false;
            setResult(RESULT_OK);
            finish();
        } catch (IllegalArgumentException ex) { showError(ex.getMessage()); }
        catch (Exception ex) { showError("Settings could not be fully saved. Check device storage and try again; some settings may already have been saved."); }
    }

    private void fetchModels() {
        clearError();
        final Config config;
        try { config = formConfig(true); }
        catch (IllegalArgumentException ex) { showError(ex.getMessage()); return; }
        cancelFetch(false);
        final int request = ++generation;
        final String name = provider().name;
        final AtomicBoolean flag = new AtomicBoolean(false);
        final ModelCatalogClient client = new ModelCatalogClient();
        cancellation = flag;
        catalogClient = client;
        fetchButton.setEnabled(false);
        fetchButton.setText("Fetching…");
        catalogStatus.setText("Fetching model catalog from " + name + "… No chat request is sent.");
        fetchTask = worker.submit(() -> {
            try {
                final List<ModelCatalogClient.Model> result = client.fetch(config, flag);
                runOnUiThread(() -> {
                    if (!alive || flag.get() || request != generation) return;
                    models.clear();
                    models.addAll(result);
                    filterModels();
                    catalogStatus.setText(name + ": " + result.size() + " models returned. Showing up to 1,000 matches. Capabilities are not verified.");
                    finishFetchUi();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (!alive || flag.get() || request != generation) return;
                    catalogStatus.setText("Could not fetch models from " + name + ". Check the endpoint, key, network and provider permissions. No chat request was sent.");
                    finishFetchUi();
                });
            }
        });
    }

    private void cancelFetch(boolean lifecycle) {
        generation++;
        boolean wasRunning = cancellation != null;
        if (cancellation != null) cancellation.set(true);
        if (catalogClient != null) catalogClient.cancel();
        if (fetchTask != null) fetchTask.cancel(true);
        cancellation = null;
        catalogClient = null;
        fetchTask = null;
        if (alive && fetchButton != null) {
            fetchButton.setEnabled(true);
            fetchButton.setText("Fetch models");
            if (wasRunning && lifecycle && catalogStatus != null) catalogStatus.setText("Model discovery canceled. Tap Fetch models to try again.");
        }
    }

    private void finishFetchUi() {
        cancellation = null;
        catalogClient = null;
        fetchTask = null;
        fetchButton.setEnabled(true);
        fetchButton.setText("Fetch models");
    }

    private void filterModels() {
        if (modelAdapter == null) return;
        String query = search == null ? "" : value(search).toLowerCase(Locale.ROOT);
        visibleModels.clear();
        modelLabels.clear();
        for (ModelCatalogClient.Model item : models) {
            String title = item.name == null || item.name.isEmpty() || item.name.equals(item.id) ? item.id : item.id + "\n" + item.name;
            String description = item.description == null ? "" : item.description;
            if (!(title + " " + description).toLowerCase(Locale.ROOT).contains(query)) continue;
            if (visibleModels.size() == 1000) break;
            visibleModels.add(item);
            modelLabels.add(title);
        }
        modelAdapter.notifyDataSetChanged();
    }

    private void chooseModel(String id) {
        model.setText(id);
        updateModelCaption();
        toast("Selected " + id);
    }

    private void updateModelCaption() {
        if (selectedModel != null && providerId != null) selectedModel.setText(provider().name + "\nSelected: " + (value(model).isEmpty() ? "not set" : value(model)));
    }

    private void refreshKeyStatus() {
        Config saved = store.profile(providerId);
        keyStatus.setText(saved.apiKey.isEmpty() ? "No readable key saved for this provider." : "A key is saved. Leave the field empty to retain it for the same endpoint origin.");
        String issue = store.lastError();
        if (issue != null && !issue.isEmpty()) showError(issue);
    }

    private void selectProviderSpinner(String id) {
        spinnerInternal = true;
        String[] ids = ProviderCatalog.ids();
        for (int i = 0; i < ids.length; i++) if (ids[i].equals(id)) providerSpinner.setSelection(i);
        spinnerInternal = false;
    }

    private ProviderCatalog.Provider provider() { return ProviderCatalog.get(providerId); }

    private static boolean sameOrigin(String first, String second) {
        try {
            URI a = new URI(first), b = new URI(second);
            return a.getScheme() != null && a.getHost() != null && b.getHost() != null
                    && a.getScheme().equalsIgnoreCase(b.getScheme()) && a.getHost().equalsIgnoreCase(b.getHost())
                    && port(a) == port(b);
        } catch (Exception e) { return false; }
    }

    private static int port(URI uri) { return uri.getPort() == -1 ? ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80) : uri.getPort(); }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != EXPORT || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            JsonObject safe = store.exportSafeSettings();
            byte[] json = new GsonBuilder().setPrettyPrinting().create().toJson(safe).getBytes(StandardCharsets.UTF_8);
            try (OutputStream stream = getContentResolver().openOutputStream(uri, "wt")) {
                if (stream == null) throw new java.io.IOException("No output stream");
                stream.write(json);
                stream.flush();
            }
            toast("Nonsecret saved settings exported");
        } catch (Exception ex) { showError("Could not export settings. Choose a writable document location and try again."); }
    }

    @Override protected void onStop() {
        cancelFetch(true);
        super.onStop();
    }

    @Override protected void onDestroy() {
        alive = false;
        cancelFetch(false);
        worker.shutdownNow();
        if (key != null) key.setText("");
        super.onDestroy();
    }

    @Override public void onBackPressed() { requestBack(); }

    private void requestBack() {
        if (!dirty) { finish(); return; }
        new AlertDialog.Builder(this).setTitle("Discard unsaved changes?")
                .setMessage("Changes on this screen have not been saved. Removed API keys stay removed.")
                .setNegativeButton("Keep editing", null).setPositiveButton("Discard", (d, w) -> finish()).show();
    }

    private void selectTab(int index) {
        for (int i = 0; i < pages.size(); i++) {
            pages.get(i).setVisibility(i == index ? View.VISIBLE : View.GONE);
            tabs.get(i).setTextColor(i == index ? BG : MUTED);
            tabs.get(i).setBackground(interactive(i == index ? ACCENT : PANEL, 14));
            tabs.get(i).setSelected(i == index);
        }
    }

    private void watch(EditText field, boolean invalidatesCatalog) {
        field.addTextChangedListener(new SimpleWatcher() {
            @Override public void afterTextChanged(Editable s) {
                if (loading) return;
                dirty = true;
                if (field == rounds || field == calls || field == contextChars) agentDirty = true;
                if (field == model) updateModelCaption();
                if (invalidatesCatalog) {
                    cancelFetch(false);
                    models.clear();
                    filterModels();
                    if (catalogStatus != null) catalogStatus.setText("Connection details changed. Fetch models explicitly to refresh the catalog.");
                }
            }
        });
    }

    private void intro(LinearLayout parent, String title, String description) {
        parent.addView(text(title, 24, TEXT, true));
        note(parent, description);
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout view = column();
        view.setPadding(dp(18), dp(18), dp(18), dp(18));
        view.setBackground(shape(PANEL, 22));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(12), 0, dp(4));
        parent.addView(view, params);
        return view;
    }

    private EditText field(LinearLayout parent, String title, String hint, boolean numeric, boolean decimal) {
        label(parent, title);
        EditText view = new EditText(this);
        view.setTextSize(15);
        view.setTextColor(TEXT);
        view.setHintTextColor(MUTED);
        view.setHint(hint);
        view.setSingleLine(true);
        view.setPadding(dp(12), dp(12), dp(12), dp(12));
        view.setBackground(shape(BG, 13));
        view.setMinHeight(dp(50));
        view.setBackgroundTintList(null);
        view.setSaveEnabled(false);
        view.setSaveFromParentEnabled(false);
        view.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (numeric) view.setInputType(InputType.TYPE_CLASS_NUMBER | (decimal ? InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED : 0));
        else view.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(3), 0, dp(8));
        parent.addView(view, params);
        return view;
    }

    private CheckBox check(LinearLayout parent, String title, boolean checked) {
        CheckBox box = new CheckBox(this);
        box.setText(title);
        box.setTextColor(TEXT);
        box.setTextSize(14);
        box.setButtonTintList(new ColorStateList(new int[][]{
                new int[]{android.R.attr.state_checked}, new int[]{}}, new int[]{ACCENT, MUTED}));
        box.setChecked(checked);
        box.setMinHeight(dp(48));
        box.setSaveEnabled(false);
        parent.addView(box, new LinearLayout.LayoutParams(-1, -2));
        return box;
    }

    private void label(LinearLayout parent, String title) {
        TextView label = text(title, 14, TEXT, true);
        label.setPadding(0, dp(10), 0, dp(6));
        parent.addView(label);
    }

    private TextView note(LinearLayout parent, String message) {
        TextView view = text(message, 13, MUTED, false);
        view.setPadding(0, dp(8), 0, dp(8));
        parent.addView(view);
        return view;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setLineSpacing(dp(3), 1f);
        view.setFontFeatureSettings("kern");
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button button(String title, boolean primary) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(new ColorStateList(new int[][]{
                new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{0xFF647185, primary ? BG : TEXT}));
        button.setBackground(interactive(primary ? ACCENT : PANEL, 14));
        button.setBackgroundTintList(null);
        button.setPadding(dp(16), dp(10), dp(16), dp(10));
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setStateListAnimator(null);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMargins(0, dp(5), dp(6), dp(5));
        button.setLayoutParams(params);
        return button;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (color != ACCENT) shape.setStroke(dp(1), BORDER);
        return shape;
    }

    private RippleDrawable interactive(int color, int radius) {
        int ripple = color == ACCENT ? 0x26080B10 : 0x26A9D8FF;
        return new RippleDrawable(ColorStateList.valueOf(ripple), shape(color, radius), null);
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private LinearLayout row() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private String value(EditText view) { return view.getText().toString().trim(); }
    private int integer(EditText view, String name) {
        try { return Integer.parseInt(value(view)); }
        catch (NumberFormatException ex) { throw new IllegalArgumentException(name + " must be a whole number in the supported range."); }
    }
    private void toast(String message) { if (alive) Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
    private void clearError() { if (error != null) { error.setText(""); error.setVisibility(View.GONE); } }
    private void showError(String message) {
        if (!alive || error == null) return;
        error.setText(message == null ? "Settings could not be updated." : message);
        error.setVisibility(View.VISIBLE);
        error.announceForAccessibility(error.getText());
    }

    private abstract static class SimpleWatcher implements TextWatcher {
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
    }
}
