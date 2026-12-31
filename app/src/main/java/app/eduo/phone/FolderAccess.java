package app.eduo.phone;

import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.net.Uri;
import android.provider.DocumentsContract;

/** Reads the grants held by Android rather than trusting a saved folder selection. */
public final class FolderAccess {
    private FolderAccess() {}
    public static final class State {
        public final boolean selected, read, write;
        State(boolean selected, boolean read, boolean write) {
            this.selected = selected; this.read = read; this.write = write;
        }
        public String summary() {
            if (!selected) return "No folder selected";
            if (read && write) return "Read and write access granted";
            if (read) return "Read-only access granted";
            return "Access unavailable. Choose the folder again.";
        }
    }
    public static void validate(Uri uri, int flags) {
        if (uri == null || !"content".equals(uri.getScheme()) || uri.getAuthority() == null
                || uri.getFragment() != null || uri.getQuery() != null || !DocumentsContract.isTreeUri(uri)
                || (flags & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0)
            throw new IllegalArgumentException("Choose a readable folder with Android's folder picker.");
        DocumentsContract.getTreeDocumentId(uri);
    }
    public static State inspect(Context context, String selected) {
        if (selected == null || selected.isEmpty()) return new State(false, false, false);
        try {
            Uri uri = Uri.parse(selected); validate(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            for (UriPermission grant : context.getContentResolver().getPersistedUriPermissions()) {
                if (uri.equals(grant.getUri())) return new State(true, grant.isReadPermission(), grant.isWritePermission());
            }
        } catch (RuntimeException ignored) { /* The saved grant may have been revoked. */ }
        return new State(true, false, false);
    }
    public static void release(Context context, String selected) {
        if (selected == null || selected.isEmpty()) return;
        Uri uri = Uri.parse(selected);
        for (UriPermission grant : context.getContentResolver().getPersistedUriPermissions()) {
            if (uri.equals(grant.getUri())) {
                int flags = (grant.isReadPermission() ? Intent.FLAG_GRANT_READ_URI_PERMISSION : 0)
                    | (grant.isWritePermission() ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0);
                if (flags != 0) context.getContentResolver().releasePersistableUriPermission(uri, flags);
                break;
            }
        }
        for (UriPermission grant : context.getContentResolver().getPersistedUriPermissions()) {
            if (uri.equals(grant.getUri()) && (grant.isReadPermission() || grant.isWritePermission()))
                throw new SecurityException("Android still holds the folder permission.");
        }
    }
}
