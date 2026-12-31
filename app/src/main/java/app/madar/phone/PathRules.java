package app.madar.phone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Lexical paths are always relative to the exact SAF tree selected by the owner. */
public final class PathRules {
    public static final int MAX_COMPONENTS = 10;
    public static final int MAX_COMPONENT_LENGTH = 255;

    private PathRules() { }

    public static List<String> segments(String path, boolean allowRoot) {
        if (path == null) throw new IllegalArgumentException("path is required");
        if (path.isEmpty()) {
            if (allowRoot) return Collections.emptyList();
            throw new IllegalArgumentException("A child path is required");
        }
        if (path.startsWith("/") || path.indexOf('\\') >= 0 || path.indexOf(':') >= 0
                || path.indexOf('?') >= 0 || path.indexOf('#') >= 0) {
            throw new IllegalArgumentException("Use a relative child path, not a URI or absolute path");
        }
        if (path.length() > MAX_COMPONENTS * (MAX_COMPONENT_LENGTH * 2 + 1)) {
            throw new IllegalArgumentException("Path is too long");
        }
        // No percent decoding or Unicode normalization: provider display names must match exactly.
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (Character.isISOControl(c)) throw new IllegalArgumentException("Control character in path");
            if (Character.isHighSurrogate(c)) {
                if (++i >= path.length() || !Character.isLowSurrogate(path.charAt(i))) {
                    throw new IllegalArgumentException("Malformed Unicode path");
                }
            } else if (Character.isLowSurrogate(c)) {
                throw new IllegalArgumentException("Malformed Unicode path");
            }
        }
        String[] pieces = path.split("/", -1);
        if (pieces.length > MAX_COMPONENTS) throw new IllegalArgumentException("Too many path components");
        List<String> result = new ArrayList<>(pieces.length);
        for (String piece : pieces) {
            if (piece.isEmpty() || ".".equals(piece) || "..".equals(piece)) {
                throw new IllegalArgumentException("Empty, . and .. path components are not allowed");
            }
            if (piece.codePointCount(0, piece.length()) > MAX_COMPONENT_LENGTH) {
                throw new IllegalArgumentException("Path component is too long");
            }
            result.add(piece);
        }
        return Collections.unmodifiableList(result);
    }
}
