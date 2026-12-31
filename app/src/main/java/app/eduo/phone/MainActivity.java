package app.eduo.phone;

import android.app.*;
import android.animation.*;
import android.os.*;
import android.content.*;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class MainActivity extends Activity {
    private static final int BG = 0xFF080B10, CARD = 0xFF10161D, INK = 0xFFF0F5FA,
        MUTED = 0xFF9AA7B6, BLUE = 0xFFA9D8FF, LINE = 0xFF25303C, GOLD = 0xFFF3CCA0;
    private static final int FOLDER_REQUEST = 100, AVATAR_REQUEST = 102;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService photoWorker = Executors.newSingleThreadExecutor();
    private final AgentSession session = new AgentSession();
    private SettingsStore settings;
    private LocalProfileStore profile;
    private Config config;
    private LinearLayout history, contentRoot, drawerPanel;
    private ScrollView scroll;
    private TextView status, subtitle, folderInfo, toolInfo, settingsInfo, drawerName, accountName, profileStatus, drawerStatus;
    private FrameLayout pages, drawer;
    private View scrim;
    private View focusBeforeDrawer;
    private ImageButton settingsShortcut, drawerClose, newChatShortcut, send;
    private final java.util.Map<View, ValueAnimator> entranceMotions = new java.util.HashMap<>();
    private ValueAnimator drawerMotion;
    private Bitmap profilePhoto;
    private boolean profilePhotoLoaded;
    private final View[] pageViews = new View[4];
    private final Button[] tabButtons = new Button[4];
    private final java.util.List<Button> idleControls = new java.util.ArrayList<>();
    private final java.util.List<ImageView> avatars = new java.util.ArrayList<>();
    private Button revokeFolder, choosePhoto, removePhoto, saveProfile, drawerStop;
    private int selectedTab = -1;
    private boolean changingTools, drawerOpen, showingWelcome, profileImporting, motionPaused;
    private EditText input, profileName;
    private Button stop, options, folder, fresh;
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
        settings = new SettingsStore(this); config = settings.current(); profile = new LocalProfileStore(this);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        buildUi(); refreshLabels(); welcome();
        if (!settings.lastError().isEmpty()) addBubble("Storage", settings.lastError(), GOLD);
    }
    private int dp(float value) { return (int)(value * getResources().getDisplayMetrics().density + .5f); }
    private GradientDrawable background(int color, int radius, int border) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(radius));
        if (border != 0) g.setStroke(dp(1), border); return g;
    }
    private Drawable touchBackground(int color, int radius, int border) {
        return new RippleDrawable(ColorStateList.valueOf(0x30A9D8FF), background(color, radius, border), background(Color.WHITE, radius, 0));
    }
    private TextView text(String value, int size, int color) {
        TextView t = new TextView(this); t.setText(value); t.setTextColor(color); t.setTextSize(size);
        t.setFontFeatureSettings("kern"); t.setLineSpacing(dp(4), 1f); return t;
    }
    private TextView heading(String value, int size) {
        TextView t = text(value, size, INK); t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); return t;
    }
    private LinearLayout vertical() {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); return box;
    }
    private LinearLayout row() {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL); return box;
    }
    private Button button(String label, boolean accent) {
        Button b = new Button(this); b.setText(label); b.setTextSize(14); b.setAllCaps(false);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); b.setLetterSpacing(.01f);
        b.setTextColor(accent ? BG : INK); b.setMinHeight(dp(48)); b.setMinimumHeight(dp(48));
        b.setMinWidth(0); b.setMinimumWidth(0); b.setPadding(dp(16), dp(8), dp(16), dp(8));
        b.setStateListAnimator(null);
        b.setBackground(touchBackground(accent ? BLUE : 0xFF17202A, 14, 0)); return b;
    }
    private ImageButton iconButton(String label, String icon) {
        ImageButton b = new ImageButton(this); b.setContentDescription(label);
        b.setImageDrawable(new Icon(icon, INK)); b.setPadding(dp(12), dp(12), dp(12), dp(12));
        b.setStateListAnimator(null); b.setBackground(touchBackground(Color.TRANSPARENT, 14, 0));
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48))); return b;
    }
    private ImageView avatar(int size) {
        ImageView view = new ImageView(this); view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setBackground(background(0xFF1A3043, size / 2, LINE)); view.setClipToOutline(true);
        view.setContentDescription("Local profile photo"); avatars.add(view);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size))); return view;
    }
    private LinearLayout card(LinearLayout parent, String title, String detail) {
        LinearLayout box = vertical(); box.setPadding(dp(20), dp(20), dp(20), dp(20));
        box.setBackground(background(CARD, 20, 0)); box.addView(heading(title, 19));
        if (!detail.isEmpty()) {
            TextView note = text(detail, 13, MUTED); note.setPadding(0, dp(8), 0, dp(12)); box.addView(note);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(16);
        parent.addView(box, lp); return box;
    }
    private Button action(LinearLayout parent, String label, Runnable listener) {
        Button b = button(label, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(10);
        parent.addView(b, lp); b.setOnClickListener(v -> { if (!busy) listener.run(); });
        idleControls.add(b); return b;
    }
    private LinearLayout page(int index) {
        ScrollView container = new ScrollView(this); container.setFillViewport(true);
        container.setClipToPadding(false); container.setVerticalScrollBarEnabled(false);
        container.setPadding(0, dp(12), 0, dp(12));
        LinearLayout body = vertical(); container.addView(body, new ScrollView.LayoutParams(-1, -2));
        pageViews[index] = container; pages.addView(container, new FrameLayout.LayoutParams(-1, -1)); return body;
    }
    private void buildUi() {
        FrameLayout shell = new FrameLayout(this); shell.setBackgroundColor(BG);
        shell.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); setContentView(shell);
        contentRoot = vertical(); contentRoot.setBackgroundColor(BG);
        contentRoot.setPadding(dp(18), dp(6), dp(18), dp(6));
        shell.addView(contentRoot, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout brand = row();
        ImageButton menu = iconButton("Open navigation menu", "menu"); menu.setOnClickListener(v -> openDrawer()); brand.addView(menu);
        LinearLayout title = vertical(); title.setPadding(dp(12), 0, dp(12), 0);
        title.addView(heading("EdUo", 23));
        subtitle = text("", 11, MUTED); subtitle.setSingleLine(true); subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.addView(subtitle); brand.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        newChatShortcut = iconButton("New chat", "plus");
        newChatShortcut.setOnClickListener(v -> { if (!busy) { resetConversation(); selectTab(0); } });
        brand.addView(newChatShortcut); contentRoot.addView(brand);
        pages = new FrameLayout(this);
        LinearLayout.LayoutParams pagesLp = new LinearLayout.LayoutParams(-1, 0, 1); pagesLp.topMargin = dp(10);
        contentRoot.addView(pages, pagesLp);
        buildChat(); buildPermissions(); buildSettingsPage(); buildAccount();
        LinearLayout taskBar = row(); taskBar.setPadding(dp(2), dp(6), 0, 0);
        status = text("Ready", 11, MUTED); taskBar.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        taskBar.addView(text("EdUo · 0.5.0", 10, MUTED));
        stop = button("Stop", false); stop.setTextColor(GOLD); stop.setVisibility(View.GONE);
        stop.setOnClickListener(v -> cancelRunning(true)); taskBar.addView(stop); contentRoot.addView(taskBar);
        buildDrawer(shell); selectTab(0);
    }
    private void buildChat() {
        LinearLayout chat = vertical(); pageViews[0] = chat; pages.addView(chat, new FrameLayout.LayoutParams(-1, -1));
        scroll = new ScrollView(this); scroll.setFillViewport(true); scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false); scroll.setPadding(0, dp(6), 0, dp(16));
        history = vertical(); scroll.addView(history, new ScrollView.LayoutParams(-1, -2));
        chat.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout composer = row(); composer.setGravity(Gravity.BOTTOM);
        composer.setPadding(dp(6), dp(6), dp(6), dp(6)); composer.setBackground(background(CARD, 24, LINE));
        input = new EditText(this); input.setTextColor(INK); input.setHintTextColor(MUTED);
        input.setTextSize(16); input.setHint("Ask EdUo anything…"); input.setMaxLines(5); input.setMinLines(1);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setBackgroundColor(Color.TRANSPARENT); input.setPadding(dp(12), dp(12), dp(8), dp(12));
        input.setContentDescription("Your message to EdUo"); input.setSaveEnabled(false);
        input.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG); input.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(12000)});
        composer.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        send = iconButton("Send", "send"); send.setContentDescription("Send message");
        send.setImageDrawable(new Icon("send", BG)); send.setBackground(touchBackground(BLUE, 17, 0));
        composer.addView(send); chat.addView(composer); send.setOnClickListener(v -> send());
    }
    private void buildPermissions() {
        LinearLayout permissions = page(1);
        TextView title = heading("You're in control.", 28); title.setPadding(0, dp(8), 0, dp(20)); permissions.addView(title);
        LinearLayout access = card(permissions, "Folder access", "Choose a folder for your tools. Access stays inside the folder you allow.");
        folderInfo = text("", 14, BLUE); access.addView(folderInfo);
        folder = action(access, "Folder", () -> chooseFolder());
        revokeFolder = action(access, "Revoke access", () -> revokeFolderAccess());
        action(access, "Refresh status", () -> refreshLabels());
        LinearLayout device = card(permissions, "Device tools", "Tools start off. Turn them on when you need them, for this session.");
        tools = new Switch(this); tools.setText("Device tools"); tools.setTextColor(INK); tools.setTextSize(15); tools.setMinHeight(dp(48));
        tools.setThumbTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}}, new int[]{BLUE, MUTED}));
        tools.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}}, new int[]{0xFF345873, LINE}));
        device.addView(tools); toolInfo = text("", 12, MUTED); device.addView(toolInfo);
        tools.setOnCheckedChangeListener((b, enabled) -> {
            if (changingTools) return;
            if (enabled) { setToolsEnabled(false); if (!busy) confirmTools(); } else refreshToolStatus();
        });
        action(device, "Configure tool access", () -> showSettings("AGENT"));
        LinearLayout system = card(permissions, "Android permissions", "Your folder permission comes from Android's picker. Internet access does not need a permission prompt.");
        action(system, "Open app settings", () -> {
            try { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }
            catch (ActivityNotFoundException e) { error("Android app settings are unavailable on this device."); }
        });
    }
    private void buildSettingsPage() {
        LinearLayout body = page(2);
        TextView title = heading("Make it yours.", 28); title.setPadding(0, dp(8), 0, dp(20)); body.addView(title);
        LinearLayout connection = card(body, "Your workspace", "Choose your provider and model, then make room for the way you work.");
        settingsInfo = text("", 14, BLUE); connection.addView(settingsInfo);
        options = action(connection, "Settings", () -> showSettings());
        action(connection, "Providers", () -> showSettings("PROVIDERS"));
        action(connection, "Models", () -> showSettings("MODELS"));
        LinearLayout preferences = card(body, "Control and privacy", "Review tool permissions, execution limits, and saved API keys.");
        action(preferences, "Agent controls", () -> showSettings("AGENT"));
        action(preferences, "Privacy and saved keys", () -> showSettings("PRIVACY"));
        LinearLayout personal = card(body, "Your profile", "A photo and a name, just for this device. No sign-in required.");
        action(personal, "Personalize your profile", () -> selectTab(3));
        LinearLayout about = card(body, "EdUo 0.5.0", "A calmer workspace. Built for your phone.");
        action(about, "About EdUo", () -> showSettings("ABOUT"));
    }
    private void buildAccount() {
        LinearLayout body = page(3);
        TextView title = heading("A space that's yours.", 28); title.setPadding(0, dp(8), 0, dp(20)); body.addView(title);
        LinearLayout identity = row(); identity.setPadding(dp(4), dp(4), dp(4), dp(24)); identity.addView(avatar(72));
        LinearLayout names = vertical(); names.setPadding(dp(16), 0, 0, 0);
        accountName = heading("Guest", 23); accountName.setSingleLine(true); accountName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        names.addView(accountName); names.addView(text("Local profile · No sign-in needed", 12, MUTED));
        identity.addView(names, new LinearLayout.LayoutParams(0, -2, 1)); body.addView(identity);
        LinearLayout details = card(body, "Your everyday profile", "Add an optional name and photo. They stay on this device and are not sent to your AI provider.");
        details.addView(text("Display name", 12, BLUE));
        profileName = new EditText(this); profileName.setTextColor(INK); profileName.setHintTextColor(MUTED); profileName.setTextSize(15);
        profileName.setSingleLine(true); profileName.setHint("Guest"); profileName.setText(profile.displayName());
        profileName.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
        profileName.setBackground(background(BG, 14, LINE)); profileName.setPadding(dp(14), dp(12), dp(14), dp(12));
        profileName.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        profileName.setContentDescription("Local profile display name");
        details.addView(profileName, new LinearLayout.LayoutParams(-1, dp(52)));
        saveProfile = action(details, "Save profile", () -> saveProfile());
        choosePhoto = action(details, "Choose photo", () -> chooseProfilePhoto());
        removePhoto = action(details, "Remove photo", () -> {
            if (profileImporting) return;
            try { profile.removeAvatar(); profilePhotoLoaded = false; refreshProfile(); profileStatus.setText("Photo removed from this device."); }
            catch (Exception e) { profileStatus.setText("The photo could not be removed. Try again."); }
        });
        profileStatus = text("Photos are optional. Choose an image up to 6 MB.", 12, MUTED);
        profileStatus.setPadding(0, dp(12), 0, 0); profileStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); details.addView(profileStatus);
        LinearLayout google = card(body, "Google account", "Not connected");
        google.addView(text("Google sign-in is not available in this preview. You can use every current feature without an EdUo account. Provider API keys are configured separately in Settings.", 13, MUTED));
    }
    private void buildDrawer(FrameLayout shell) {
        drawer = new FrameLayout(this); drawer.setVisibility(View.GONE);
        drawer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        shell.addView(drawer, new FrameLayout.LayoutParams(-1, -1));
        scrim = new View(this); scrim.setBackgroundColor(0xB8000000);
        scrim.setOnClickListener(v -> closeDrawer()); drawer.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        drawerPanel = vertical(); drawerPanel.setPadding(dp(18), dp(18), dp(18), dp(16));
        drawerPanel.setBackgroundColor(BG); drawerPanel.setElevation(dp(20)); drawerPanel.setClickable(true);
        drawer.addView(drawerPanel, new FrameLayout.LayoutParams(drawerWidth(), -1, Gravity.START));
        LinearLayout top = row(); TextView mark = heading("E", 25); mark.setTextColor(BG); mark.setGravity(Gravity.CENTER);
        mark.setBackground(background(BLUE, 16, 0)); top.addView(mark, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView name = heading("EdUo", 26); name.setPadding(dp(12), 0, 0, 0); top.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        drawerClose = iconButton("Close navigation menu", "close"); drawerClose.setFocusableInTouchMode(true);
        drawerClose.setOnClickListener(v -> closeDrawer()); top.addView(drawerClose); drawerPanel.addView(top);
        ScrollView navScroll = new ScrollView(this); navScroll.setVerticalScrollBarEnabled(false);
        LinearLayout nav = vertical(); nav.setPadding(0, dp(28), 0, dp(20)); navScroll.addView(nav);
        TextView section = text("WORKSPACE", 10, MUTED); section.setLetterSpacing(.14f); section.setPadding(dp(14), 0, 0, dp(12)); nav.addView(section);
        drawerItem(nav, 0, "Chat", "chat"); drawerItem(nav, 1, "Permissions", "shield"); drawerItem(nav, 3, "Account", "person");
        fresh = action(nav, "New chat", () -> { resetConversation(); selectTab(0); });
        fresh.setCompoundDrawablesWithIntrinsicBounds(new Icon("plus", BLUE), null, null, null); fresh.setCompoundDrawablePadding(dp(12));
        fresh.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        TextView hint = text("Your ideas, your pace.\nChoose a provider whenever you're ready.", 12, MUTED);
        hint.setPadding(dp(14), dp(28), dp(14), 0); nav.addView(hint);
        drawerPanel.addView(navScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        drawerStatus = text("", 11, BLUE); drawerStatus.setVisibility(View.GONE); drawerPanel.addView(drawerStatus);
        drawerStop = button("Stop", false); drawerStop.setTextColor(GOLD); drawerStop.setVisibility(View.GONE);
        drawerStop.setOnClickListener(v -> cancelRunning(true)); drawerPanel.addView(drawerStop, new LinearLayout.LayoutParams(-1, -2));
        View divider = new View(this); divider.setBackgroundColor(LINE);
        LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(-1, dp(1)); dividerLp.topMargin = dp(12); dividerLp.bottomMargin = dp(18); drawerPanel.addView(divider, dividerLp);
        LinearLayout footer = row(); footer.setMinimumHeight(dp(56));
        ImageView photo = avatar(48); photo.setContentDescription("Open local account"); photo.setOnClickListener(v -> selectTab(3)); footer.addView(photo);
        LinearLayout labels = vertical(); labels.setPadding(dp(12), 0, dp(8), 0);
        drawerName = heading("Guest", 15); drawerName.setSingleLine(true); drawerName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(drawerName); labels.addView(text("Local profile", 11, MUTED));
        labels.setContentDescription("Open your local account"); labels.setOnClickListener(v -> selectTab(3));
        footer.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        settingsShortcut = iconButton("Settings", "settings"); settingsShortcut.setOnClickListener(v -> selectTab(2)); footer.addView(settingsShortcut); drawerPanel.addView(footer);
    }
    private void drawerItem(LinearLayout parent, int index, String label, String icon) {
        Button b = button(label, false); b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setCompoundDrawablesWithIntrinsicBounds(new Icon(icon, BLUE), null, null, null); b.setCompoundDrawablePadding(dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(54)); lp.bottomMargin = dp(8); parent.addView(b, lp);
        tabButtons[index] = b; b.setOnClickListener(v -> selectTab(index));
    }
    private int drawerWidth() { return Math.min(dp(320), getResources().getDisplayMetrics().widthPixels - dp(36)); }
    private boolean motionEnabled() { return alive && !motionPaused && ValueAnimator.areAnimatorsEnabled(); }
    private void enter(View view, long delay, int distance) {
        ValueAnimator previous = entranceMotions.get(view);
        if (previous != null) previous.cancel();
        if (!motionEnabled()) { view.setAlpha(1f); view.setTranslationY(0f); return; }
        ValueAnimator motion = ValueAnimator.ofFloat(0f, 1f); entranceMotions.put(view, motion);
        view.setAlpha(0f); view.setTranslationY(dp(distance));
        motion.setStartDelay(delay); motion.setDuration(220); motion.setInterpolator(new DecelerateInterpolator(1.5f));
        motion.addUpdateListener(frame -> {
            float progress = (float)frame.getAnimatedValue();
            view.setAlpha(progress); view.setTranslationY(dp(distance) * (1f - progress));
        });
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                view.setAlpha(1f); view.setTranslationY(0f);
                if (entranceMotions.get(view) == motion) entranceMotions.remove(view);
            }
        });
        motion.start();
    }
    private void finishDrawerClose() {
        drawer.setVisibility(View.GONE);
        if (focusBeforeDrawer != null && focusBeforeDrawer.isShown()) focusBeforeDrawer.requestFocus();
        focusBeforeDrawer = null;
    }
    private void animateDrawer(boolean opening) {
        if (drawerMotion != null) { drawerMotion.removeAllListeners(); drawerMotion.cancel(); drawerMotion = null; }
        final float target = opening ? 0f : -drawerWidth();
        if (!motionEnabled()) {
            drawerPanel.setTranslationX(target); scrim.setAlpha(opening ? 1f : 0f);
            if (!opening) finishDrawerClose(); return;
        }
        final float from = drawerPanel.getTranslationX(), fromAlpha = scrim.getAlpha();
        ValueAnimator motion = ValueAnimator.ofFloat(0f, 1f); drawerMotion = motion;
        motion.setDuration(opening ? 210 : 170); motion.setInterpolator(new DecelerateInterpolator(1.5f));
        motion.addUpdateListener(frame -> {
            float progress = (float)frame.getAnimatedValue();
            drawerPanel.setTranslationX(from + (target - from) * progress);
            scrim.setAlpha(fromAlpha + ((opening ? 1f : 0f) - fromAlpha) * progress);
        });
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (drawerMotion == motion) { drawerMotion = null; if (!drawerOpen) finishDrawerClose(); }
            }
        });
        motion.start();
    }
    private void cancelMotions() {
        for (ValueAnimator motion : new java.util.ArrayList<>(entranceMotions.values())) motion.cancel();
        entranceMotions.clear();
        if (drawerMotion != null) { drawerMotion.removeAllListeners(); drawerMotion.cancel(); drawerMotion = null; }
        if (drawerPanel != null) {
            drawerPanel.setTranslationX(drawerOpen ? 0f : -drawerWidth()); scrim.setAlpha(drawerOpen ? 1f : 0f);
            if (!drawerOpen && drawer.getVisibility() == View.VISIBLE) finishDrawerClose();
        }
    }
    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
    }
    private void openDrawer() {
        if (drawerOpen) return; drawerOpen = true; hideKeyboard();
        focusBeforeDrawer = getCurrentFocus();
        contentRoot.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (drawer.getVisibility() != View.VISIBLE) { drawerPanel.setTranslationX(-drawerWidth()); scrim.setAlpha(0f); }
        drawer.setVisibility(View.VISIBLE); drawer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        contentRoot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        animateDrawer(true);
        drawerClose.requestFocus();
        drawerPanel.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
    }
    private void closeDrawer() {
        if (!drawerOpen) return; drawerOpen = false;
        contentRoot.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        contentRoot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        drawer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        animateDrawer(false);
    }
    private void selectTab(int index) {
        boolean changed = selectedTab >= 0 && selectedTab != index;
        selectedTab = index;
        for (int i = 0; i < pageViews.length; i++) {
            boolean active = i == index; pageViews[i].setVisibility(active ? View.VISIBLE : View.GONE);
            Button tab = tabButtons[i];
            if (tab != null) {
                tab.setTextColor(active ? BLUE : INK); tab.setBackground(touchBackground(active ? 0xFF172C3E : BG, 16, active ? 0xFF2F506C : 0));
                tab.setSelected(active);
            }
        }
        settingsShortcut.setBackground(touchBackground(index == 2 ? 0xFF172C3E : Color.TRANSPARENT, 14, 0));
        settingsShortcut.setSelected(index == 2);
        if (index != 0) hideKeyboard(); closeDrawer(); refreshLabels();
        if (changed) enter(pageViews[index], 0, 8);
    }
    @Override public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        if (drawerPanel != null) {
            ViewGroup.LayoutParams lp = drawerPanel.getLayoutParams(); lp.width = drawerWidth(); drawerPanel.setLayoutParams(lp);
            if (!drawerOpen) drawerPanel.setTranslationX(-drawerWidth());
        }
    }
    private void resetConversation() {
        if (busy) return; session.clear(); history.removeAllViews(); renderedMessages = 0; input.setText(""); welcome();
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
        showingWelcome = true;
        LinearLayout hero = vertical(); hero.setPadding(dp(6), dp(30), dp(6), dp(26));
        ImageView mark = new ImageView(this); mark.setImageDrawable(new Icon("spark", BLUE));
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        hero.addView(mark, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView title = text("Where shall\nwe begin?", 37, INK);
        title.setTypeface(Typeface.create("serif", Typeface.NORMAL)); title.setLineSpacing(0, 1.04f);
        title.setPadding(0, dp(18), 0, dp(14)); hero.addView(title);
        hero.addView(text("A question, a plan, a little inspiration.\nMake room for what matters to you.", 15, MUTED));
        history.addView(hero); enter(hero, 0, 10);
        String[] labels = "demo".equals(config.provider) ? new String[]{"Device info", "Apps", "Files"}
            : new String[]{"Plan my day", "Explain a topic", "Help with a task"};
        SuggestionLayout suggestions = new SuggestionLayout();
        for (int i = 0; i < labels.length; i++) {
            final String label = labels[i];
            Button b = button(label, false); b.setTextSize(13); b.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            b.setTextColor(MUTED); b.setPadding(dp(14), dp(8), dp(14), dp(8));
            b.setBackground(touchBackground(Color.TRANSPARENT, 16, LINE));
            suggestions.addView(b, new ViewGroup.LayoutParams(-2, -2)); enter(b, 45L + i * 35L, 6);
            b.setOnClickListener(v -> { input.setText(label); input.setSelection(input.length()); input.requestFocus(); });
        }
        history.addView(suggestions, new LinearLayout.LayoutParams(-1, -2));
        TextView note = text("demo".equals(config.provider) ? "An offline space to try things out. Choose a provider in Settings when you're ready."
            : "Replies use your selected provider. Your permissions stay in your hands.", 11, MUTED);
        note.setPadding(dp(6), dp(18), dp(6), dp(18)); history.addView(note); enter(note, 130, 4);
    }
    /** A few suggestion buttons wrap naturally on narrow screens and with larger system text. */
    private final class SuggestionLayout extends ViewGroup {
        SuggestionLayout() { super(MainActivity.this); }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int available = Math.max(0, MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
            int usedWidth = 0, rowHeight = 0, height = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i); if (child.getVisibility() == GONE) continue;
                child.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int width = child.getMeasuredWidth();
                if (usedWidth > 0 && usedWidth + dp(8) + width > available) {
                    height += rowHeight + dp(8); usedWidth = 0; rowHeight = 0;
                }
                usedWidth += (usedWidth > 0 ? dp(8) : 0) + width; rowHeight = Math.max(rowHeight, child.getMeasuredHeight());
            }
            setMeasuredDimension(resolveSize(available + getPaddingLeft() + getPaddingRight(), widthSpec),
                resolveSize(height + rowHeight + getPaddingTop() + getPaddingBottom(), heightSpec));
        }
        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int x = getPaddingLeft(), y = getPaddingTop(), rowHeight = 0;
            int edge = right - left - getPaddingRight();
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i); if (child.getVisibility() == GONE) continue;
                int width = child.getMeasuredWidth(), height = child.getMeasuredHeight();
                if (x > getPaddingLeft() && x + width > edge) { x = getPaddingLeft(); y += rowHeight + dp(8); rowHeight = 0; }
                child.layout(x, y, x + width, y + height); x += width + dp(8); rowHeight = Math.max(rowHeight, height);
            }
        }
    }
    private void refreshLabels() {
        subtitle.setText(config.displayName() + (config.model.isEmpty() ? "" : " · " + config.model));
        FolderAccess.State access = FolderAccess.inspect(this, settings.folderUri());
        folderInfo.setText(access.summary()); folderInfo.setTextColor(access.read ? BLUE : GOLD);
        folder.setText(access.selected ? "Change folder" : "Folder"); revokeFolder.setEnabled(!busy && access.selected);
        settingsInfo.setText(config.displayName() + (config.model.isEmpty() ? "" : "\n" + config.model));
        input.setHint("demo".equals(config.provider) ? "Try: Device info" : "Ask EdUo anything…");
        refreshToolStatus(); refreshProfile();
    }
    private void refreshProfile() {
        String name = profile.displayName(); drawerName.setText(name); accountName.setText(name);
        if (!profilePhotoLoaded) { profilePhoto = profile.avatar(); profilePhotoLoaded = true; }
        for (ImageView view : avatars) {
            if (profilePhoto != null) { view.setPadding(0, 0, 0, 0); view.setImageBitmap(profilePhoto); }
            else { view.setPadding(dp(10), dp(10), dp(10), dp(10)); view.setImageDrawable(new Icon("person", BLUE)); }
        }
        refreshProfileActions();
    }
    private void refreshProfileActions() {
        boolean enabled = !busy && !profileImporting;
        choosePhoto.setEnabled(enabled); removePhoto.setEnabled(enabled && profile.hasAvatar());
        saveProfile.setEnabled(enabled); profileName.setEnabled(enabled);
    }
    private void saveProfile() {
        if (profileImporting) return;
        try {
            profile.saveDisplayName(profileName.getText().toString()); profileName.setText(profile.displayName());
            refreshProfile(); profileStatus.setText("Profile saved on this device. No account required."); hideKeyboard();
        } catch (Exception e) { profileStatus.setText("Your profile could not be saved. Try again."); }
    }
    private void chooseProfilePhoto() {
        if (profileImporting || busy) return;
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        picker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(picker, AVATAR_REQUEST); }
        catch (ActivityNotFoundException e) { profileStatus.setText("An image picker is unavailable on this device."); }
    }
    private void importProfilePhoto(Uri uri) {
        if (busy || profileImporting) { profileStatus.setText("Wait for the current task to finish, then choose a photo again."); return; }
        profileImporting = true; refreshProfileActions(); profileStatus.setText("Adding your photo…");
        photoWorker.execute(() -> {
            String result;
            try { profile.importAvatar(uri); result = "Photo saved privately on this device."; }
            catch (Exception e) { result = "Photo could not be added. Choose a supported image up to 6 MB."; }
            final String message = result;
            ui.post(() -> { if (alive) { profileImporting = false; profilePhotoLoaded = false; refreshProfile(); profileStatus.setText(message); } });
        });
    }
    private void addBubble(String who, String message, int accent) {
        if (!alive) return;
        if (showingWelcome) { history.removeAllViews(); showingWelcome = false; }
        if (++renderedMessages > 90) {
            while (history.getChildCount() > 60) history.removeViewAt(0); renderedMessages = 60;
        }
        boolean mine = "You".equals(who);
        LinearLayout bubble = vertical();
        bubble.setPadding(dp(mine ? 16 : 4), dp(mine ? 12 : 10), dp(mine ? 16 : 4), dp(mine ? 14 : 18));
        if (mine) bubble.setBackground(background(0xFF172936, 20, 0));
        TextView by = text(who, 11, accent); by.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); bubble.addView(by);
        String visible = message.length() > 36000 ? message.substring(0, 36000) + "\n[Display truncated]" : message;
        TextView body = text(visible, 16, INK); body.setTextIsSelectable(true);
        body.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG); body.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
        body.setLineSpacing(dp(6), 1f); body.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY);
        if (Build.VERSION.SDK_INT >= 28) body.setFallbackLineSpacing(true);
        if (mine) body.setMaxWidth(Math.max(dp(120), getResources().getDisplayMetrics().widthPixels - dp(92)));
        body.setSaveEnabled(false); body.setPadding(0, dp(5), 0, 0); bubble.addView(body);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(mine ? -2 : -1, -2);
        lp.gravity = mine ? Gravity.END : Gravity.START; lp.bottomMargin = dp(mine ? 14 : 20);
        history.addView(bubble, lp); enter(bubble, 0, mine ? 6 : 9);
        scroll.post(() -> { if (alive) scroll.fullScroll(View.FOCUS_DOWN); });
    }
    private final class Icon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String kind;
        Icon(String kind, int color) { this.kind = kind; paint.setColor(color); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.7f); paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND); }
        @Override public void draw(Canvas canvas) {
            int save = canvas.save(); Rect b = getBounds(); canvas.translate(b.left, b.top); canvas.scale(b.width() / 24f, b.height() / 24f);
            Path p = new Path();
            switch (kind) {
                case "menu": canvas.drawLine(4, 7, 20, 7, paint); canvas.drawLine(4, 12, 16, 12, paint); canvas.drawLine(4, 17, 20, 17, paint); break;
                case "close": canvas.drawLine(6, 6, 18, 18, paint); canvas.drawLine(18, 6, 6, 18, paint); break;
                case "plus": canvas.drawLine(12, 5, 12, 19, paint); canvas.drawLine(5, 12, 19, 12, paint); break;
                case "send": canvas.drawLine(12, 19, 12, 5, paint); p.moveTo(6, 11); p.lineTo(12, 5); p.lineTo(18, 11); canvas.drawPath(p, paint); break;
                case "spark": p.moveTo(12, 2); p.cubicTo(12, 8, 16, 12, 22, 12); p.cubicTo(16, 12, 12, 16, 12, 22); p.cubicTo(12, 16, 8, 12, 2, 12); p.cubicTo(8, 12, 12, 8, 12, 2); canvas.drawPath(p, paint); break;
                case "person": canvas.drawCircle(12, 8, 3.5f, paint); p.moveTo(5, 21); p.lineTo(5, 19); p.cubicTo(5, 12, 19, 12, 19, 19); p.lineTo(19, 21); canvas.drawPath(p, paint); break;
                case "chat": p.moveTo(5, 4); p.lineTo(19, 4); p.quadTo(21, 4, 21, 6); p.lineTo(21, 15); p.quadTo(21, 17, 19, 17); p.lineTo(10, 17); p.lineTo(4, 21); p.lineTo(4, 17); p.quadTo(3, 17, 3, 15); p.lineTo(3, 6); p.quadTo(3, 4, 5, 4); canvas.drawPath(p, paint); canvas.drawLine(7, 9, 17, 9, paint); canvas.drawLine(7, 13, 13, 13, paint); break;
                case "shield": p.moveTo(12, 3); p.lineTo(20, 6); p.lineTo(20, 12); p.cubicTo(20, 17, 16, 20, 12, 22); p.cubicTo(8, 20, 4, 17, 4, 12); p.lineTo(4, 6); p.close(); canvas.drawPath(p, paint); p.reset(); p.moveTo(8, 12); p.lineTo(11, 15); p.lineTo(16, 9); canvas.drawPath(p, paint); break;
                case "settings": canvas.drawCircle(12, 12, 6.5f, paint); canvas.drawCircle(12, 12, 2.5f, paint); for (int i = 0; i < 8; i++) { double a = Math.PI * i / 4; canvas.drawLine(12 + (float)Math.cos(a) * 7, 12 + (float)Math.sin(a) * 7, 12 + (float)Math.cos(a) * 9.5f, 12 + (float)Math.sin(a) * 9.5f, paint); } break;
            }
            canvas.restoreToCount(save);
        }
        @Override public int getIntrinsicWidth() { return dp(22); }
        @Override public int getIntrinsicHeight() { return dp(22); }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private void toolEntry(String message) {
        TextView t = text("↳ " + message, 11, MUTED); t.setPadding(dp(10), dp(3), dp(10), dp(8)); history.addView(t);
    }
    private void setBusy(boolean value) {
        busy = value; send.setVisibility(value ? View.GONE : View.VISIBLE); stop.setVisibility(value ? View.VISIBLE : View.GONE);
        for (Button control : idleControls) control.setEnabled(!value);
        tools.setEnabled(!value); input.setEnabled(!value); newChatShortcut.setEnabled(!value); refreshLabels();
        drawerStop.setVisibility(value ? View.VISIBLE : View.GONE);
        drawerStatus.setVisibility(value ? View.VISIBLE : View.GONE);
        drawerStatus.setText(value ? "A task is running. You can stop it here." : "");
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
        input.setText(""); addBubble("You", query, BLUE); setBusy(true);
        InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        final AgentSession.Host host = new AgentSession.Host() {
            private void post(Runnable action) { ui.post(() -> { if (alive && id == taskId) action.run(); }); }
            public void status(String s) { post(() -> status.setText(s)); }
            public void assistant(String s) { post(() -> addBubble("EdUo", s, BLUE)); }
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
        if (request == AVATAR_REQUEST) {
            if (result == RESULT_OK && data != null && data.getData() != null) importProfilePhoto(data.getData());
            return;
        }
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
            addBubble("Folder", access.write ? "Folder access saved for reading and writing." : "Read-only folder access saved. Writing is unavailable for this folder.", BLUE);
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
        super.onResume(); resumed = true; motionPaused = false;
        if (settings != null && folderInfo != null) { profilePhotoLoaded = false; refreshLabels(); }
    }
    @Override public void onBackPressed() {
        if (drawerOpen) { closeDrawer(); return; }
        if (selectedTab != 0) { selectTab(0); return; }
        super.onBackPressed();
    }
    @Override protected void onPause() { resumed=false; motionPaused=true; cancelMotions(); super.onPause(); }
    @Override protected void onStop() { cancelRunning(false); super.onStop(); }
    @Override protected void onDestroy() {
        alive=false; cancelMotions(); cancelled.set(true); session.cancel(); dismissApproval();
        if (profile != null) profile.cancelPendingImports();
        photoWorker.shutdownNow(); worker.shutdownNow(); ui.removeCallbacksAndMessages(null); super.onDestroy();
    }
}
