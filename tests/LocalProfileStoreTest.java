package app.eduo.phone;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;

/** Plain-JVM regression checks for profile input handling; no Android objects are created. */
public final class LocalProfileStoreTest {
    private static final Method NORMALIZE_NAME = method("normalizeName", String.class);
    private static final Method READ_BOUNDED = method("readBounded", InputStream.class, int.class);
    private static int checks;

    public static void main(String[] args) throws Exception {
        normalizeNames();
        boundedReads();
        zeroReadProgress();
        ioFailures();
        System.out.println("LocalProfileStoreTest: " + checks + " checks passed");
    }

    private static void normalizeNames() throws Exception {
        String[][] examples = {
            {null, "Guest"},
            {"", "Guest"},
            {"Guest", "Guest"},
            {" \t\n\r ", "Guest"},
            {"\u00a0\u2007\u202f", "Guest"},
            {"\u0000\u0001\u007f\u0085", "Guest"},
            {"\u200b\u200e\u202e\u2066\ufeff", "Guest"},
            {"\ud800", "Guest"},
            {"\udc00", "Guest"},
            {" \tAlex \n\r Smith \t ", "Alex Smith"},
            {"A\u00a0\u2007\u202fB", "A B"},
            {"A\u0000\u0001\u007f\u0085B", "A B"},
            {"A\u200b\u200e\u202e\u2066\ufeffB", "AB"},
            {"\u200b A\u200d \u2066B \u200e", "A B"},
            {"\ud800A\udc00B", "AB"},
            {"Zo\u00eb \u674e \ud83d\ude00", "Zo\u00eb \u674e \ud83d\ude00"},
            {"e\u0301", "e\u0301"}
        };
        for (int index = 0; index < examples.length; index++) {
            String actual = normalize(examples[index][0]);
            equal(actual, examples[index][1], "normalized name case " + index);
            equal(normalize(actual), actual, "name normalization is stable for case " + index);
        }

        String face = "\ud83d\ude00";
        String fortyLetters = repeat("a", 40);
        equal(normalize(fortyLetters), fortyLetters, "exactly 40 letters are retained");
        equal(normalize(fortyLetters + "b"), fortyLetters, "letters stop at 40 code points");
        equal(normalize(repeat("a", 39) + face + "b"), repeat("a", 39) + face,
                "supplementary character at position 40 stays complete");
        String fortyFaces = normalize(repeat(face, 41));
        equal(fortyFaces, repeat(face, 40), "supplementary characters count once");
        check(fortyFaces.codePointCount(0, fortyFaces.length()) == 40, "Unicode limit counts code points");
        check(fortyFaces.length() == 80, "Unicode limit permits complete surrogate pairs");
        equal(normalize(repeat("a", 38) + " \u200b" + face + "b"),
                repeat("a", 38) + " " + face, "normalized space counts toward the limit");
        equal(normalize(repeat("a", 39) + " " + face), repeat("a", 39),
                "limit does not leave a trailing space");
        equal(normalize(repeat("a", 39) + "\nB"), repeat("a", 39),
                "control separator cannot exceed the limit");
        equal(normalize(repeat("a", 39) + " \t"), repeat("a", 39), "trailing whitespace is discarded");
        equal(normalize(repeat("a", 39) + "\ud800" + face), repeat("a", 39) + face,
                "discarded surrogate does not consume the character limit");
    }

    private static void boundedReads() throws Exception {
        bytes(read(new ByteArrayInputStream(new byte[0]), 0), new byte[0], "empty stream at zero limit");
        bytes(read(new ByteArrayInputStream(new byte[0]), 10), new byte[0], "empty stream below limit");
        byte[] binary = {0, 1, 127, (byte) 128, (byte) 255};
        bytes(read(new ByteArrayInputStream(binary), binary.length), binary, "exact byte limit preserves binary data");
        bytes(read(new ByteArrayInputStream(binary), binary.length + 1), binary, "below byte limit");
        expectIOException(new ByteArrayInputStream(binary), 0, "nonempty stream exceeds zero limit");
        expectIOException(new ByteArrayInputStream(binary), binary.length - 1, "one byte over the limit");

        byte[] multipleBuffers = new byte[16387];
        for (int index = 0; index < multipleBuffers.length; index++) multipleBuffers[index] = (byte) index;
        bytes(read(new ByteArrayInputStream(multipleBuffers), multipleBuffers.length), multipleBuffers,
                "exact limit across multiple internal buffers");
        expectIOException(new ByteArrayInputStream(multipleBuffers), multipleBuffers.length - 1,
                "one byte over the limit across multiple buffers");
        bytes(read(new ByteArrayInputStream(new byte[8192]), 8192), new byte[8192],
                "exact internal buffer boundary");

        ByteArrayInputStream oversized = new ByteArrayInputStream(multipleBuffers);
        expectIOException(oversized, 16, "oversized stream is rejected");
        check(oversized.available() == multipleBuffers.length - 17, "oversized stream reads only one extra byte");

        InputStream shortReads = new ByteArrayInputStream(binary) {
            @Override public synchronized int read(byte[] buffer, int offset, int length) {
                return super.read(buffer, offset, Math.min(2, length));
            }
        };
        bytes(read(shortReads, binary.length), binary, "short reads retain every byte");
    }

    private static void zeroReadProgress() throws Exception {
        ZeroBulkInput empty = new ZeroBulkInput(new byte[0]);
        bytes(read(empty, 0), new byte[0], "zero bulk read at EOF terminates");
        check(empty.singleReads == 1, "zero bulk read checks EOF using a single byte read");
        byte[] binary = {0, (byte) 255, 42};
        ZeroBulkInput input = new ZeroBulkInput(binary);
        bytes(read(input, binary.length), binary, "zero bulk reads make progress without losing binary data");
        check(input.singleReads == binary.length + 1, "zero bulk reads advance through EOF");
        ZeroBulkInput oversized = new ZeroBulkInput(binary);
        expectIOException(oversized, binary.length - 1, "zero bulk reads still enforce byte limit");
        check(oversized.singleReads == binary.length, "zero bulk reads stop at first excess byte");
    }

    private static void ioFailures() throws Exception {
        final IOException bulkFailure = new IOException("bulk read failed");
        InputStream failingBulk = new InputStream() {
            @Override public int read() { throw new AssertionError("Unexpected single byte read"); }
            @Override public int read(byte[] buffer, int offset, int length) throws IOException {
                throw bulkFailure;
            }
        };
        check(expectIOException(failingBulk, 10, "bulk I/O failure propagates") == bulkFailure,
                "original bulk I/O exception is retained");

        final IOException singleFailure = new IOException("single byte read failed");
        InputStream failingSingle = new InputStream() {
            @Override public int read() throws IOException { throw singleFailure; }
            @Override public int read(byte[] buffer, int offset, int length) { return 0; }
        };
        check(expectIOException(failingSingle, 10, "fallback I/O failure propagates") == singleFailure,
                "original fallback I/O exception is retained");

        final IOException partialFailure = new IOException("read failed after partial data");
        InputStream failingAfterData = new InputStream() {
            private boolean first = true;
            @Override public int read() { throw new AssertionError("Unexpected single byte read"); }
            @Override public int read(byte[] buffer, int offset, int length) throws IOException {
                if (!first) throw partialFailure;
                first = false;
                buffer[offset] = 42;
                return 1;
            }
        };
        check(expectIOException(failingAfterData, 10, "partial data does not hide I/O failure") == partialFailure,
                "original I/O exception after partial data is retained");
    }

    private static final class ZeroBulkInput extends InputStream {
        private final byte[] data;
        private int position;
        private int bulkReads;
        int singleReads;

        ZeroBulkInput(byte[] data) { this.data = data; }

        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            if (++bulkReads > data.length + 1) throw new IOException("Reader failed to make progress");
            return 0;
        }

        @Override public int read() {
            singleReads++;
            return position == data.length ? -1 : data[position++] & 255;
        }
    }

    private static Method method(String name, Class<?>... parameters) {
        try {
            Method method = LocalProfileStore.class.getDeclaredMethod(name, parameters);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Profile helper is unavailable: " + name, e);
        }
    }

    private static Object invoke(Method method, Object... arguments) throws Exception {
        try {
            return method.invoke(null, arguments);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new AssertionError("Unexpected profile helper failure", cause);
        }
    }

    private static String normalize(String value) throws Exception {
        return (String) invoke(NORMALIZE_NAME, value);
    }

    private static byte[] read(InputStream input, int limit) throws Exception {
        return (byte[]) invoke(READ_BOUNDED, input, limit);
    }

    private static IOException expectIOException(InputStream input, int limit, String message) throws Exception {
        try {
            read(input, limit);
        } catch (IOException expected) {
            checks++;
            return expected;
        }
        throw new AssertionError(message);
    }

    private static String repeat(String value, int count) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < count; index++) result.append(value);
        return result.toString();
    }

    private static void equal(String actual, String expected, String message) {
        check(expected.equals(actual), message + ": expected [" + expected + "], got [" + actual + "]");
    }

    private static void bytes(byte[] actual, byte[] expected, String message) {
        check(Arrays.equals(expected, actual), message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
