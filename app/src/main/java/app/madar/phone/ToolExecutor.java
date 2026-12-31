package app.madar.phone;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Explicit, foreground-approved tools. File operations never leave the selected SAF tree. */
public final class ToolExecutor {
    private static final int MAX_BYTES = 128 * 1024;
    private static final int MAX_CHARS = 32000;
    private static final int MAX_ENTRIES = 200;
    private static final int MAX_LOOKUP_ROWS = 10000;
    private static final int MAX_ID_CHARS = 16384;
    private static final int MAX_APP_ROWS = 10000;
    private static final String[] DOCUMENT_COLUMNS = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_FLAGS,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
    };

    private final Context context;
    private final ContentResolver resolver;
    private final Uri tree;
    private final AtomicBoolean cancelled;

    public ToolExecutor(Context context, String selectedTreeUri) {
        this(context, selectedTreeUri, new AtomicBoolean(false));
    }

    public ToolExecutor(Context context, String selectedTreeUri, AtomicBoolean cancelled) {
        if (cancelled == null) throw new IllegalArgumentException("cancellation flag is required");
        this.cancelled = cancelled;
        if (context == null) throw new IllegalArgumentException("context is required");
        Context app = context.getApplicationContext();
        this.context = app != null ? app : context;
        this.resolver = this.context.getContentResolver();
        if (selectedTreeUri == null || selectedTreeUri.isEmpty()) {
            tree = null;
        } else {
            if (selectedTreeUri.length() > MAX_ID_CHARS) throw new IllegalArgumentException("Tree URI is too long");
            Uri value = Uri.parse(selectedTreeUri);
            if (!"content".equals(value.getScheme()) || value.getAuthority() == null
                    || !DocumentsContract.isTreeUri(value) || value.getFragment() != null
                    || value.getQuery() != null || value.getEncodedUserInfo() != null) {
                throw new IllegalArgumentException("Select a folder with the Android folder picker");
            }
            DocumentsContract.getTreeDocumentId(value);
            tree = value;
        }
    }

    public static JsonArray definitions() {
        JsonArray all = new JsonArray();
        JsonObject p = properties();
        p.add("path", textProperty("Exact relative folder path; empty means the selected root."));
        all.add(definition("list_files", "List up to 200 direct children inside the selected Android folder.", p));
        p = properties();
        p.add("path", textProperty("Exact relative file path inside the selected folder."));
        JsonObject max = new JsonObject();
        max.addProperty("type", "integer");
        max.addProperty("minimum", 1);
        max.addProperty("maximum", MAX_CHARS);
        max.addProperty("default", MAX_CHARS);
        p.add("max_chars", max);
        all.add(definition("read_text", "Read UTF-8 text, at most 128 KiB, with a bounded character preview.", p, "path"));
        p = properties();
        p.add("path", textProperty("Exact relative child file path. Parent folders must already exist."));
        JsonObject content = textProperty("Complete UTF-8 text, at most 128 KiB.");
        content.addProperty("maxLength", MAX_BYTES);
        p.add("content", content);
        JsonObject overwrite = new JsonObject();
        overwrite.addProperty("type", "boolean");
        overwrite.addProperty("default", false);
        p.add("overwrite", overwrite);
        all.add(definition("write_text", "Write text only after approval. Replacing an existing file requires overwrite=true.", p, "path", "content"));
        p = properties();
        p.add("path", textProperty("Exact relative folder path. Parent folders must already exist."));
        all.add(definition("create_directory", "Create one folder inside the selected Android folder, after approval.", p, "path"));
        p = properties();
        p.add("query", textProperty("Optional case-insensitive app label or package substring."));
        all.add(definition("list_apps", "List up to 200 visible launchable applications.", p));
        p = properties();
        p.add("package_name", textProperty("An installed, launchable Android package name."));
        all.add(definition("open_app", "After approval, open a visible launchable app and hand control back to the owner.", p, "package_name"));
        p = properties();
        p.add("url", textProperty("Absolute HTTPS URL without embedded credentials."));
        all.add(definition("open_url", "After approval, hand an HTTPS URL to an external browser. Does not read webpage contents.", p, "url"));
        all.add(definition("device_info", "Read basic device model, Android version, locale and battery; no identifiers or location.", properties()));
        return all;
    }

    public static boolean requiresConfirmation(String name) {
        if ("list_files".equals(name) || "read_text".equals(name) || "list_apps".equals(name)
                || "device_info".equals(name)) return false;
        // Unknown names fail closed, even if a caller forgets to validate the schema first.
        return true;
    }

    public static String describe(String name, JsonObject args) {
        if (args == null) throw new IllegalArgumentException("Tool arguments are required");
        switch (name == null ? "" : name) {
            case "write_text": {
                checkKeys(args, "path", "content", "overwrite");
                String path = pathArgument(args, false, false);
                String content = string(args, "content", true, MAX_BYTES);
                byte[] bytes = encode(content);
                if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Text exceeds 128 KiB");
                boolean overwrite = bool(args, "overwrite", false);
                return "Write a file inside the selected folder: " + visible(path, 2600)
                        + "\nReplace an existing file: " + (overwrite ? "Yes" : "No")
                        + "\nSize: " + bytes.length + " bytes\n\nComplete content:\n" + content;
            }
            case "create_directory":
                checkKeys(args, "path");
                return "Create a directory inside the selected folder: " + visible(pathArgument(args, false, false), 2600);
            case "open_app":
                checkKeys(args, "package_name");
                return "Open this application and hand control to it: " + packageName(args);
            case "open_url":
                checkKeys(args, "url");
                return "Open this URL in an external browser:\n" + httpsUrl(args).toASCIIString();
            case "list_files":
                checkKeys(args, "path");
                return "List files in folder: " + visible(pathArgument(args, true, true), 2600);
            case "read_text":
                checkKeys(args, "path", "max_chars");
                return "Read file: " + visible(pathArgument(args, false, false), 2600);
            case "list_apps": return "List available launcher applications";
            case "device_info": return "Read basic device information";
            default: throw new IllegalArgumentException("Unknown tool");
        }
    }

    public JsonObject execute(String name, JsonObject args) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("Tools must run on a background thread");
        }
        if (args == null) throw new IllegalArgumentException("Tool arguments are required");
        interrupted();
        switch (name == null ? "" : name) {
            case "list_files":
                checkKeys(args, "path");
                return listFiles(pathArgument(args, true, true));
            case "read_text":
                checkKeys(args, "path", "max_chars");
                return readText(pathArgument(args, false, false), integer(args, "max_chars", MAX_CHARS, 1, MAX_CHARS));
            case "write_text":
                checkKeys(args, "path", "content", "overwrite");
                return writeText(pathArgument(args, false, false), string(args, "content", true, MAX_BYTES), bool(args, "overwrite", false));
            case "create_directory":
                checkKeys(args, "path");
                return createDirectory(pathArgument(args, false, false));
            case "list_apps":
                checkKeys(args, "query");
                return listApps(string(args, "query", false, 256));
            case "open_app":
                checkKeys(args, "package_name");
                return openApp(packageName(args));
            case "open_url":
                checkKeys(args, "url");
                return openUrl(httpsUrl(args));
            case "device_info":
                checkKeys(args);
                return deviceInfo();
            default: throw new IllegalArgumentException("Unknown tool: " + visible(name, 80));
        }
    }

    private JsonObject listFiles(String path) throws Exception {
        Document directory = resolve(PathRules.segments(path, true));
        requireDirectory(directory);
        JsonArray files = new JsonArray();
        boolean truncated = false;
        Uri children = childrenUri(directory);
        try (Cursor cursor = resolver.query(children, DOCUMENT_COLUMNS, null, null, null)) {
            requireCursor(cursor);
            Set<String> names = new HashSet<>();
            while (cursor.moveToNext()) {
                interrupted();
                if (files.size() == MAX_ENTRIES) { truncated = true; break; }
                Document child = document(cursor);
                if (!names.add(child.name)) throw new IllegalStateException("Duplicate child display names; folder is ambiguous");
                JsonObject item = new JsonObject();
                item.addProperty("name", child.name);
                item.addProperty("path", path.isEmpty() ? child.name : path + "/" + child.name);
                item.addProperty("directory", child.isDirectory());
                item.addProperty("mime_type", child.mime);
                if (child.size >= 0) item.addProperty("size", child.size);
                if (child.modified >= 0) item.addProperty("last_modified", child.modified);
                item.addProperty("readable", !child.partial());
                item.addProperty("writable", !child.partial() && (child.flags & DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0);
                boolean accessible;
                try { accessible = PathRules.segments(child.name, false).size() == 1; }
                catch (IllegalArgumentException e) { accessible = false; }
                item.addProperty("path_supported", accessible);
                files.add(item);
            }
        }
        JsonObject result = ok();
        result.addProperty("path", path);
        result.add("files", files);
        result.addProperty("truncated", truncated);
        result.addProperty("limit", MAX_ENTRIES);
        return result;
    }

    private JsonObject readText(String path, int maxChars) throws Exception {
        Document file = resolve(PathRules.segments(path, false));
        requireFile(file);
        requireNotPartial(file);
        if ((file.flags & DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT) != 0) {
            throw new IllegalArgumentException("Virtual documents cannot be read as plain files");
        }
        if (file.size > MAX_BYTES) throw new IllegalArgumentException("File exceeds the 128 KiB read limit");
        byte[] bytes;
        try (InputStream input = resolver.openInputStream(file.uri);
             ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            if (input == null) throw new FileNotFoundException("Provider did not open the file");
            byte[] chunk = new byte[4096];
            int total = 0;
            while (true) {
                interrupted();
                int read = input.read(chunk, 0, Math.min(chunk.length, MAX_BYTES + 1 - total));
                if (read < 0) break;
                if (read == 0) { // Non-conforming providers must not cause an infinite busy loop.
                    int one = input.read();
                    if (one < 0) break;
                    buffer.write(one);
                    total++;
                } else {
                    buffer.write(chunk, 0, read);
                    total += read;
                }
                if (total > MAX_BYTES) throw new IllegalArgumentException("File exceeds the 128 KiB read limit");
            }
            bytes = buffer.toByteArray();
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("File is not valid UTF-8 text");
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t') {
                throw new IllegalArgumentException("Binary or unsupported control data in file");
            }
        }
        int characterCount = text.codePointCount(0, text.length());
        boolean truncated = characterCount > maxChars;
        if (truncated) text = text.substring(0, text.offsetByCodePoints(0, maxChars));
        JsonObject result = ok();
        result.addProperty("path", path);
        result.addProperty("content", text);
        result.addProperty("bytes", bytes.length);
        result.addProperty("total_chars", characterCount);
        result.addProperty("truncated", truncated);
        return result;
    }

    private JsonObject writeText(String path, String text, boolean overwrite) throws Exception {
        byte[] data = encode(text);
        if (data.length > MAX_BYTES) throw new IllegalArgumentException("Text exceeds 128 KiB");
        List<String> parts = PathRules.segments(path, false);
        Document parent = resolve(parts.subList(0, parts.size() - 1));
        requireDirectory(parent);
        requireNotPartial(parent);
        String name = parts.get(parts.size() - 1);
        Document target = findChild(parent, name);
        boolean created = target == null;
        if (target != null) {
            if (!overwrite) throw new IllegalArgumentException("File exists; explicit overwrite=true is required");
            requireFile(target);
            requireNotPartial(target);
            if ((target.flags & DocumentsContract.Document.FLAG_SUPPORTS_WRITE) == 0
                    || (target.flags & DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT) != 0) {
                throw new IllegalArgumentException("Provider does not support writing this file");
            }
        } else {
            requireCreate(parent);
            interrupted();
            Uri returned = DocumentsContract.createDocument(resolver, parent.uri, "text/plain", name);
            if (returned == null) throw new IllegalStateException("Provider did not create the file");
            // Never use the provider-returned URI as authority: resolve the exact child again in this tree.
            try {
                target = findChild(parent, name);
                if (target == null) return partialCreateResult(path, false);
                verifyCreatedUri(returned, target);
                requireFile(target);
                requireNotPartial(target);
                if ((target.flags & DocumentsContract.Document.FLAG_SUPPORTS_WRITE) == 0) {
                    throw new IllegalArgumentException("Created file is not writable");
                }
            } catch (Exception e) {
                return partialChangeResult(path, true, "A new document was created but could not be verified. "
                        + "No content was written. Do not retry automatically; check the selected folder.");
            }
        }
        try {
            interrupted();
            // wt is used only for explicit replacement, or for a file created by this operation.
            try (OutputStream output = resolver.openOutputStream(target.uri, "wt")) {
                if (output == null) throw new FileNotFoundException("Provider did not open the file for writing");
                interrupted();
                output.write(data);
                output.flush();
            }
        } catch (Exception e) {
            return partialChangeResult(path, created, "Writing did not complete successfully. The file may be empty "
                    + "or contain partial or complete data. Do not retry automatically; inspect the selected file.");
        }
        JsonObject result = ok();
        result.addProperty("path", path);
        result.addProperty("created", created);
        result.addProperty("overwritten", !created);
        result.addProperty("bytes", data.length);
        return result;
    }

    private JsonObject createDirectory(String path) throws Exception {
        List<String> parts = PathRules.segments(path, false);
        Document parent = resolve(parts.subList(0, parts.size() - 1));
        requireDirectory(parent);
        requireCreate(parent);
        String name = parts.get(parts.size() - 1);
        if (findChild(parent, name) != null) throw new IllegalArgumentException("A child with this exact name already exists");
        interrupted();
        Uri returned = DocumentsContract.createDocument(resolver, parent.uri, DocumentsContract.Document.MIME_TYPE_DIR, name);
        if (returned == null) throw new IllegalStateException("Provider did not create the folder");
        try {
            Document created = findChild(parent, name);
            if (created == null) return partialCreateResult(path, true);
            verifyCreatedUri(returned, created);
            requireDirectory(created);
        } catch (Exception e) {
            return partialChangeResult(path, true, "A new document was created but the folder could not be verified. "
                    + "Do not retry automatically; check the selected folder.");
        }
        JsonObject result = ok();
        result.addProperty("path", path);
        result.addProperty("created", true);
        return result;
    }

    private static JsonObject partialCreateResult(String path, boolean directory) {
        return partialChangeResult(path, true, "Provider changed the requested name; a new "
                + (directory ? "folder" : "file") + " may exist. No content was written. "
                + "Do not retry automatically; check the selected folder.");
    }

    private static JsonObject partialChangeResult(String path, boolean created, String error) {
        JsonObject result = new JsonObject();
        result.addProperty("ok", false);
        result.addProperty("partial", true);
        result.addProperty("created", created);
        result.addProperty("retryable", false);
        result.addProperty("path", path);
        result.addProperty("error", error);
        return result;
    }

    private Document resolve(List<String> parts) throws Exception {
        if (tree == null) throw new IllegalStateException("Select an Android folder before using file tools");
        interrupted();
        Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        Document current;
        try (Cursor cursor = resolver.query(root, DOCUMENT_COLUMNS, null, null, null)) {
            requireCursor(cursor);
            if (!cursor.moveToFirst()) throw new FileNotFoundException("Selected folder is unavailable");
            current = document(cursor);
            if (cursor.moveToNext()) throw new IllegalStateException("Ambiguous root document");
        }
        if (!current.uri.equals(root)) throw new IllegalStateException("Provider returned a different root document");
        requireDirectory(current);
        for (String part : parts) {
            requireDirectory(current);
            Document found = findChild(current, part);
            if (found == null) throw new FileNotFoundException("Child not found: " + visible(part, 255));
            current = found;
        }
        return current;
    }

    private Document findChild(Document parent, String exactName) throws Exception {
        requireDirectory(parent);
        requireNotPartial(parent);
        Document match = null;
        int rows = 0;
        // Do not trust provider-side filtering: enumerate and compare exact display names locally.
        try (Cursor cursor = resolver.query(childrenUri(parent), DOCUMENT_COLUMNS, null, null, null)) {
            requireCursor(cursor);
            while (cursor.moveToNext()) {
                interrupted();
                if (++rows > MAX_LOOKUP_ROWS) throw new IllegalStateException("Folder exceeds safe lookup limit; use a smaller folder");
                String name = boundedColumn(cursor, DocumentsContract.Document.COLUMN_DISPLAY_NAME, 2048, true);
                if (exactName.equals(name)) {
                    if (match != null) throw new IllegalStateException("Duplicate exact child names; path is ambiguous");
                    match = document(cursor);
                }
            }
        }
        return match;
    }

    private Document document(Cursor cursor) {
        String id = boundedColumn(cursor, DocumentsContract.Document.COLUMN_DOCUMENT_ID, MAX_ID_CHARS, true);
        String name = boundedColumn(cursor, DocumentsContract.Document.COLUMN_DISPLAY_NAME, 2048, true);
        String mime = boundedColumn(cursor, DocumentsContract.Document.COLUMN_MIME_TYPE, 255, true);
        int flagsColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_FLAGS);
        int flags = cursor.isNull(flagsColumn) ? 0 : cursor.getInt(flagsColumn);
        long size = optionalLong(cursor, DocumentsContract.Document.COLUMN_SIZE);
        long modified = optionalLong(cursor, DocumentsContract.Document.COLUMN_LAST_MODIFIED);
        return new Document(DocumentsContract.buildDocumentUriUsingTree(tree, id), name, mime, flags, size, modified);
    }

    private Uri childrenUri(Document directory) {
        return DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(directory.uri));
    }

    private void verifyCreatedUri(Uri returned, Document exact) {
        if (!"content".equals(returned.getScheme()) || !tree.getAuthority().equals(returned.getAuthority())
                || !DocumentsContract.isDocumentUri(context, returned)
                || !DocumentsContract.getDocumentId(returned).equals(DocumentsContract.getDocumentId(exact.uri))) {
            throw new IllegalStateException("Provider returned an unexpected document after creation");
        }
    }

    private JsonObject listApps(String query) throws Exception {
        String filter = query == null ? "" : query.toLowerCase(Locale.ROOT);
        List<App> apps = launcherApps();
        JsonArray results = new JsonArray();
        boolean truncated = false;
        for (App app : apps) {
            if (!app.label.toLowerCase(Locale.ROOT).contains(filter)
                    && !app.packageName.toLowerCase(Locale.ROOT).contains(filter)) continue;
            if (results.size() == MAX_ENTRIES) { truncated = true; break; }
            JsonObject item = new JsonObject();
            item.addProperty("package_name", app.packageName);
            item.addProperty("label", app.label);
            results.add(item);
        }
        JsonObject result = ok();
        result.add("apps", results);
        result.addProperty("truncated", truncated);
        return result;
    }

    private List<App> launcherApps() throws Exception {
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> matches = context.getPackageManager().queryIntentActivities(intent, 0);
        if (matches.size() > MAX_APP_ROWS) throw new IllegalStateException("Too many launcher activities");
        List<App> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        PackageManager pm = context.getPackageManager();
        for (ResolveInfo info : matches) {
            interrupted();
            if (!accessible(info.activityInfo)) continue;
            String packageName = info.activityInfo.packageName;
            if (!validPackage(packageName) || !seen.add(packageName)) continue;
            CharSequence label = info.loadLabel(pm);
            result.add(new App(packageName, boundedText(label == null ? packageName : label.toString(), 200), info.activityInfo.name));
        }
        Collections.sort(result, new Comparator<App>() {
            @Override public int compare(App a, App b) {
                int label = a.label.compareToIgnoreCase(b.label);
                return label != 0 ? label : a.packageName.compareTo(b.packageName);
            }
        });
        return result;
    }

    private JsonObject openApp(String packageName) throws Exception {
        App selected = null;
        for (App app : launcherApps()) if (packageName.equals(app.packageName)) { selected = app; break; }
        if (selected == null) throw new IllegalArgumentException("Package has no visible accessible launcher activity");
        Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(new ComponentName(selected.packageName, selected.activityName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        launch(launch);
        JsonObject result = ok();
        result.addProperty("handoff", true);
        result.addProperty("package_name", packageName);
        result.addProperty("label", selected.label);
        return result;
    }

    private JsonObject openUrl(URI url) throws Exception {
        Intent launch = new Intent(Intent.ACTION_VIEW, Uri.parse(url.toASCIIString()))
                .addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PackageManager pm = context.getPackageManager();
        List<ResolveInfo> matches = pm.queryIntentActivities(launch, PackageManager.MATCH_DEFAULT_ONLY | PackageManager.GET_RESOLVED_FILTER);
        if (matches.size() > MAX_APP_ROWS) throw new IllegalStateException("Too many browser handlers");
        List<ResolveInfo> browsers = new ArrayList<>();
        for (ResolveInfo info : matches) {
            if (accessible(info.activityInfo) && info.filter != null
                    && info.filter.countDataAuthorities() == 0 && info.filter.countDataPaths() == 0
                    && !context.getPackageName().equals(info.activityInfo.packageName)) browsers.add(info);
        }
        if (browsers.isEmpty()) throw new IllegalStateException("No accessible external HTTPS browser is available");
        Collections.sort(browsers, new Comparator<ResolveInfo>() {
            @Override public int compare(ResolveInfo a, ResolveInfo b) {
                return a.activityInfo.packageName.compareTo(b.activityInfo.packageName);
            }
        });
        ResolveInfo chosen = browsers.get(0);
        ResolveInfo preferred = pm.resolveActivity(launch, PackageManager.MATCH_DEFAULT_ONLY);
        if (preferred != null && preferred.activityInfo != null) {
            for (ResolveInfo browser : browsers) {
                if (browser.activityInfo.packageName.equals(preferred.activityInfo.packageName)
                        && browser.activityInfo.name.equals(preferred.activityInfo.name)) { chosen = browser; break; }
            }
        }
        launch.setComponent(new ComponentName(chosen.activityInfo.packageName, chosen.activityInfo.name));
        launch(launch);
        JsonObject result = ok();
        result.addProperty("handoff", true);
        result.addProperty("url", url.toASCIIString());
        result.addProperty("browser_package", chosen.activityInfo.packageName);
        return result;
    }

    private boolean accessible(ActivityInfo activity) {
        if (activity == null || !activity.enabled || !activity.exported || activity.applicationInfo == null
                || !activity.applicationInfo.enabled) return false;
        return activity.permission == null || activity.permission.isEmpty()
                || context.checkSelfPermission(activity.permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void launch(final Intent intent) throws Exception {
        interrupted();
        Handler handler = new Handler(Looper.getMainLooper());
        FutureTask<Void> task = new FutureTask<>(() -> {
            interrupted();
            context.startActivity(intent);
            return null;
        });
        if (!handler.post(task)) throw new IllegalStateException("Main thread rejected launch");
        try {
            task.get(10, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            task.cancel(false);
            handler.removeCallbacks(task);
            throw new IllegalStateException("App launch timed out", e);
        } catch (InterruptedException e) {
            task.cancel(false);
            handler.removeCallbacks(task);
            Thread.currentThread().interrupt();
            throw e;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IllegalStateException("App launch failed", cause);
        }
    }

    private JsonObject deviceInfo() {
        JsonObject result = ok();
        result.addProperty("brand", boundedText(Build.BRAND, 100));
        result.addProperty("model", boundedText(Build.MODEL, 160));
        result.addProperty("android_version", boundedText(Build.VERSION.RELEASE, 80));
        result.addProperty("sdk", Build.VERSION.SDK_INT);
        result.addProperty("locale", boundedText(Locale.getDefault().toLanguageTag(), 100));
        try {
            Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery != null) {
                int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0 && level <= scale) {
                    result.addProperty("battery_percent", Math.round(level * 100.0 / scale));
                }
                int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                if (status >= 0) result.addProperty("charging", status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL);
            }
        } catch (SecurityException ignored) {
            result.addProperty("battery_available", false);
        }
        return result;
    }

    private static URI httpsUrl(JsonObject args) {
        String raw = string(args, "url", true, 4096);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (Character.isISOControl(c) || Character.isWhitespace(c) || c == '\\') {
                throw new IllegalArgumentException("URL contains whitespace, control data or a backslash");
            }
        }
        try {
            URI uri = new URI(raw).normalize();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.isOpaque() || uri.getHost() == null
                    || uri.getHost().isEmpty() || uri.getRawUserInfo() != null
                    || uri.getPort() > 65535 || uri.getPort() == 0) {
                throw new IllegalArgumentException("Use an absolute HTTPS URL without credentials");
            }
            // Lowercase only the scheme/host; preserve escapes and case-sensitive path/query bytes.
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            String authority = host + (uri.getPort() >= 0 ? ":" + uri.getPort() : "");
            return new URI("https://" + authority + (uri.getRawPath() == null ? "" : uri.getRawPath())
                    + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery())
                    + (uri.getRawFragment() == null ? "" : "#" + uri.getRawFragment())).normalize();
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid HTTPS URL");
        }
    }

    private static String packageName(JsonObject args) {
        String name = string(args, "package_name", true, 255);
        if (!validPackage(name)) throw new IllegalArgumentException("Invalid package name");
        return name;
    }

    private static boolean validPackage(String name) {
        return name != null && name.length() <= 255 && name.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");
    }

    private static String pathArgument(JsonObject args, boolean allowRoot, boolean optional) {
        String path = string(args, "path", !optional, 5110);
        if (path == null) path = "";
        PathRules.segments(path, allowRoot);
        return path;
    }

    private static void checkKeys(JsonObject args, String... allowed) {
        for (String key : args.keySet()) {
            boolean found = false;
            for (String candidate : allowed) if (candidate.equals(key)) { found = true; break; }
            if (!found) throw new IllegalArgumentException("Unexpected tool argument: " + visible(key, 80));
        }
    }

    private static String string(JsonObject args, String key, boolean required, int limit) {
        JsonElement value = args.get(key);
        if (value == null) {
            if (required) throw new IllegalArgumentException(key + " is required");
            return null;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        String text = value.getAsString();
        if (text.length() > limit) throw new IllegalArgumentException(key + " is too long");
        return text;
    }

    private static boolean bool(JsonObject args, String key, boolean fallback) {
        JsonElement value = args.get(key);
        if (value == null) return fallback;
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return value.getAsBoolean();
    }

    private static int integer(JsonObject args, String key, int fallback, int min, int max) {
        JsonElement value = args.get(key);
        if (value == null) return fallback;
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        try {
            int parsed = value.getAsBigDecimal().intValueExact();
            if (parsed < min || parsed > max) throw new ArithmeticException();
            return parsed;
        } catch (ArithmeticException | NumberFormatException e) {
            throw new IllegalArgumentException(key + " is outside its integer bounds");
        }
    }

    private static byte[] encode(String text) {
        try {
            ByteBuffer buffer = StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(text));
            byte[] data = new byte[buffer.remaining()];
            buffer.get(data);
            return data;
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Content contains malformed Unicode");
        }
    }

    private static void requireCursor(Cursor cursor) {
        if (cursor == null) throw new IllegalStateException("Document provider returned no cursor");
    }

    private static void requireDirectory(Document document) {
        if (!document.isDirectory()) throw new IllegalArgumentException("Path component is not a directory");
    }

    private static void requireFile(Document document) {
        if (document.isDirectory()) throw new IllegalArgumentException("Path points to a directory");
    }

    private static void requireNotPartial(Document document) {
        if (document.partial()) throw new IllegalArgumentException("Document is incomplete; wait for its provider to finish");
    }

    private static void requireCreate(Document document) {
        requireNotPartial(document);
        if ((document.flags & DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) == 0) {
            throw new IllegalArgumentException("Provider does not allow creating children in this folder");
        }
    }

    private static String boundedColumn(Cursor cursor, String column, int limit, boolean required) {
        int index = cursor.getColumnIndexOrThrow(column);
        String value = cursor.isNull(index) ? null : cursor.getString(index);
        if (value == null || value.isEmpty()) {
            if (required) throw new IllegalStateException("Provider omitted a required document field");
            return "";
        }
        if (value.length() > limit) throw new IllegalStateException("Provider returned an oversized document field");
        return value;
    }

    private static long optionalLong(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        return index < 0 || cursor.isNull(index) ? -1 : cursor.getLong(index);
    }

    private void interrupted() throws InterruptedIOException {
        if (cancelled.get() || Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("Tool operation cancelled");
        }
    }

    private static String boundedText(String text, int limit) {
        if (text == null) return "";
        int end = Math.min(text.length(), limit);
        if (end > 0 && end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end--;
        StringBuilder safe = new StringBuilder(end);
        for (int i = 0; i < end; i++) {
            char c = text.charAt(i);
            safe.append(Character.isISOControl(c) || Character.getType(c) == Character.FORMAT ? ' ' : c);
        }
        return safe.toString();
    }

    private static String visible(String text, int limit) {
        if (text == null) return "";
        String cut = text.substring(0, Math.min(text.length(), limit));
        StringBuilder safe = new StringBuilder();
        for (int i = 0; i < cut.length(); i++) {
            char c = cut.charAt(i);
            if (Character.isISOControl(c) || Character.getType(c) == Character.FORMAT) {
                safe.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            } else safe.append(c);
        }
        return safe.toString();
    }

    private static JsonObject properties() { return new JsonObject(); }
    private static JsonObject textProperty(String description) {
        JsonObject value = new JsonObject();
        value.addProperty("type", "string");
        value.addProperty("description", description);
        return value;
    }
    private static JsonObject definition(String name, String description, JsonObject properties, String... required) {
        JsonObject parameters = new JsonObject();
        parameters.addProperty("type", "object");
        parameters.add("properties", properties);
        parameters.addProperty("additionalProperties", false);
        if (required.length > 0) {
            JsonArray names = new JsonArray();
            for (String field : required) names.add(new JsonPrimitive(field));
            parameters.add("required", names);
        }
        JsonObject function = new JsonObject();
        function.addProperty("name", name);
        function.addProperty("description", description);
        function.add("parameters", parameters);
        JsonObject definition = new JsonObject();
        definition.addProperty("type", "function");
        definition.add("function", function);
        return definition;
    }
    private static JsonObject ok() {
        JsonObject result = new JsonObject();
        result.addProperty("ok", true);
        return result;
    }

    private static final class Document {
        final Uri uri;
        final String name;
        final String mime;
        final int flags;
        final long size;
        final long modified;
        Document(Uri uri, String name, String mime, int flags, long size, long modified) {
            this.uri = uri; this.name = name; this.mime = mime; this.flags = flags;
            this.size = size; this.modified = modified;
        }
        boolean isDirectory() { return DocumentsContract.Document.MIME_TYPE_DIR.equals(mime); }
        boolean partial() { return (flags & DocumentsContract.Document.FLAG_PARTIAL) != 0; }
    }
    private static final class App {
        final String packageName;
        final String label;
        final String activityName;
        App(String packageName, String label, String activityName) {
            this.packageName = packageName; this.label = label; this.activityName = activityName;
        }
    }
}
