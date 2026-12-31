package app.madar.phone;

import java.util.Arrays;
import java.util.List;

/** Plain-JVM checks: javac -d out PathRules.java PathRulesTest.java; java -cp out app.madar.phone.PathRulesTest. */
public final class PathRulesTest {
    private static int assertions;

    public static void main(String[] args) {
        equal(PathRules.segments("", true).size(), 0);
        equal(PathRules.segments("notes.txt", false), Arrays.asList("notes.txt"));
        equal(PathRules.segments("ملاحظات/今日.txt", false), Arrays.asList("ملاحظات", "今日.txt"));
        equal(PathRules.segments("é/e\u0301/📁.txt", false), Arrays.asList("é", "e\u0301", "📁.txt"));
        equal(PathRules.segments("space name/literal%2e%2e", false), Arrays.asList("space name", "literal%2e%2e"));
        equal(PathRules.segments(repeat("a", 255), false).size(), 1);
        equal(PathRules.segments(repeat("📁", 255), false).size(), 1);
        reject(repeat("📁", 256), false);
        equal(PathRules.segments("a/b/c/d/e/f/g/h/i/j", false).size(), 10);
        reject(null, true);
        reject("", false);
        for (String path : new String[] {"/", "/a", "a/", "//a", "a//b", ".", "..", "a/../b", "a/./b", "./a", "../a", "a/..", "a/.", "a\\b", "C:/Windows", "https://site/a", "content://authority/tree/id", "file:/a", "a?b", "a#b", "a\u0000b", "a\nb", "a\rb", "a\tb", "a\u007fb", "a\u0085b", "\ud800", "\udc00", "a/b/c/d/e/f/g/h/i/j/k", repeat("a", 256)}) {
            reject(path, true);
        }
        List<String> immutable = PathRules.segments("a/b", false);
        try { immutable.add("c"); throw new AssertionError("Path list must be immutable"); }
        catch (UnsupportedOperationException expected) { assertions++; }
        System.out.println("PathRulesTest: " + assertions + " assertions passed");
    }

    private static void reject(String path, boolean allowRoot) {
        try {
            PathRules.segments(path, allowRoot);
            throw new AssertionError("Accepted invalid path: " + path);
        } catch (IllegalArgumentException expected) { assertions++; }
    }

    private static void equal(Object actual, Object expected) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
        assertions++;
    }

    private static String repeat(String text, int count) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < count; i++) result.append(text);
        return result.toString();
    }
}
