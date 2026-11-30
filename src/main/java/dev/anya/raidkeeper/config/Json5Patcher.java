package dev.anya.raidkeeper.config;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Locates four top-level JSON5 value spans, then replaces those spans only.
 * Everything outside them, including comments and unknown settings, remains byte-for-byte
 * unchanged after UTF-8 decoding/encoding. The caller must also parse the candidate with
 * the upstream Jankson serializer before committing it to disk.
 */
public final class Json5Patcher {
    private static final Gson GSON = new Gson();
    private static final Set<String> FIELDS = Set.of(
            "enable_spawning", "can_break", "dimension_spawn_rate", "dimension_tier_weights");
    private static final int MAX_SOURCE_CHARS = 2 * 1024 * 1024;
    private static final int MAX_DEPTH = 64;
    private static final Pattern NUMBER = Pattern.compile(
            "[+-]?(?:Infinity|NaN|0[xX][0-9a-fA-F]+|"
                    + "(?:(?:0|[1-9][0-9]*)(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?)");

    private Json5Patcher() {}

    public static String patch(String source, KeeperValues values) {
        if (source == null || values == null) {
            throw new IllegalArgumentException("Existing configuration and new settings are required.");
        }
        if (source.length() > MAX_SOURCE_CHARS) {
            throw new IllegalArgumentException("Raid Dens configuration is too large to edit safely.");
        }
        Map<String, Span> spans = new Scanner(source).scan();
        JsonObject replacements = values.toNativeJson();
        List<Replacement> edits = new ArrayList<>(FIELDS.size());
        for (String field : FIELDS) {
            Span span = spans.get(field);
            if (span == null) {
                throw new IllegalArgumentException("Existing configuration is missing " + field
                        + "; no settings were changed.");
            }
            JsonElement value = replacements.get(field);
            edits.add(new Replacement(span.start(), span.end(), GSON.toJson(value)));
        }
        edits.sort(Comparator.comparingInt(Replacement::start).reversed());
        StringBuilder result = new StringBuilder(source);
        for (Replacement replacement : edits) {
            result.replace(replacement.start(), replacement.end(), replacement.text());
        }
        return result.toString();
    }

    private record Span(int start, int end) {}
    private record Replacement(int start, int end, String text) {}

    private static final class Scanner {
        private final String source;
        private final Map<String, Span> fields = new LinkedHashMap<>();
        private int position;

        private Scanner(String source) {
            this.source = source;
        }

        private Map<String, Span> scan() {
            trivia();
            object(true, 0);
            trivia();
            if (position != source.length()) fail("Unexpected text after the configuration object");
            return fields;
        }

        private void object(boolean root, int depth) {
            checkDepth(depth);
            expect('{');
            trivia();
            if (take('}')) return;
            while (true) {
                String key = key();
                trivia();
                expect(':');
                trivia();
                int start = position;
                value(depth + 1);
                int end = position;
                if (root && FIELDS.contains(key) && fields.putIfAbsent(key, new Span(start, end)) != null) {
                    fail("Duplicate controlled field " + key);
                }
                trivia();
                if (take('}')) return;
                expect(',');
                trivia();
                if (take('}')) return; // JSON5 trailing comma.
            }
        }

        private void array(int depth) {
            checkDepth(depth);
            expect('[');
            trivia();
            if (take(']')) return;
            while (true) {
                value(depth + 1);
                trivia();
                if (take(']')) return;
                expect(',');
                trivia();
                if (take(']')) return;
            }
        }

        private void value(int depth) {
            checkDepth(depth);
            if (position >= source.length()) fail("Truncated value");
            char next = source.charAt(position);
            switch (next) {
                case '{' -> object(false, depth);
                case '[' -> array(depth);
                case '\'', '"' -> string();
                default -> literal();
            }
        }

        private void literal() {
            int start = position;
            while (position < source.length()) {
                char current = source.charAt(position);
                if (space(current) || current == ',' || current == ']' || current == '}'
                        || current == '/') break;
                position++;
            }
            String token = source.substring(start, position);
            if (!token.equals("true") && !token.equals("false") && !token.equals("null")
                    && !NUMBER.matcher(token).matches()) {
                fail("Invalid value");
            }
        }

        private String key() {
            if (position >= source.length()) fail("Truncated object key");
            char first = source.charAt(position);
            if (first == '"' || first == '\'') return string();
            StringBuilder result = new StringBuilder();
            boolean beginning = true;
            while (position < source.length()) {
                int codePoint;
                char current = source.charAt(position);
                if (space(current) || current == ':' || current == '/') break;
                if (current == '\\') {
                    position++;
                    expect('u');
                    codePoint = hex(4);
                } else {
                    codePoint = source.codePointAt(position);
                    position += Character.charCount(codePoint);
                }
                boolean valid = beginning
                        ? codePoint == '$' || codePoint == '_' || Character.isUnicodeIdentifierStart(codePoint)
                        : codePoint == '$' || codePoint == '_' || Character.isUnicodeIdentifierPart(codePoint);
                if (!valid) fail("Invalid unquoted object key");
                result.appendCodePoint(codePoint);
                beginning = false;
            }
            if (result.isEmpty()) fail("Missing object key");
            return result.toString();
        }

        private String string() {
            char quote = source.charAt(position++);
            StringBuilder result = new StringBuilder();
            while (position < source.length()) {
                char current = source.charAt(position++);
                if (current == quote) return result.toString();
                if (current == '\n' || current == '\r' || current == '\u2028' || current == '\u2029'
                        || current < 0x20) {
                    fail("Unescaped line break or control character in string");
                }
                if (current != '\\') {
                    result.append(current);
                    continue;
                }
                if (position >= source.length()) fail("Truncated string escape");
                char escaped = source.charAt(position++);
                switch (escaped) {
                    case 'b' -> result.append('\b');
                    case 'f' -> result.append('\f');
                    case 'n' -> result.append('\n');
                    case 'r' -> result.append('\r');
                    case 't' -> result.append('\t');
                    case 'v' -> result.append('\u000B');
                    case 'u' -> result.append((char) hex(4));
                    case 'x' -> result.append((char) hex(2));
                    case '0' -> {
                        if (position < source.length() && Character.isDigit(source.charAt(position))) {
                            fail("Invalid zero escape");
                        }
                        result.append('\0');
                    }
                    case '\r' -> take('\n');
                    case '\n', '\u2028', '\u2029' -> { /* JSON5 line continuation. */ }
                    default -> {
                        if (escaped >= '1' && escaped <= '9') fail("Invalid numeric string escape");
                        result.append(escaped);
                    }
                }
            }
            fail("Unterminated string");
            return ""; // Unreachable; fail always throws.
        }

        private int hex(int count) {
            if (source.length() - position < count) fail("Truncated hexadecimal escape");
            int value = 0;
            for (int i = 0; i < count; i++) {
                int digit = Character.digit(source.charAt(position++), 16);
                if (digit < 0) fail("Invalid hexadecimal escape");
                value = value * 16 + digit;
            }
            return value;
        }

        private void trivia() {
            while (position < source.length()) {
                if (space(source.charAt(position))) {
                    position++;
                } else if (source.startsWith("//", position)) {
                    position += 2;
                    while (position < source.length() && source.charAt(position) != '\n'
                            && source.charAt(position) != '\r' && source.charAt(position) != '\u2028'
                            && source.charAt(position) != '\u2029') position++;
                } else if (source.startsWith("/*", position)) {
                    int end = source.indexOf("*/", position + 2);
                    if (end < 0) fail("Unterminated block comment");
                    position = end + 2;
                } else {
                    return;
                }
            }
        }

        private static boolean space(char value) {
            return Character.isWhitespace(value) || Character.isSpaceChar(value) || value == '\uFEFF';
        }

        private boolean take(char expected) {
            if (position < source.length() && source.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }

        private void expect(char expected) {
            if (!take(expected)) fail("Expected '" + expected + "'");
        }

        private void checkDepth(int depth) {
            if (depth > MAX_DEPTH) fail("Configuration nesting is too deep");
        }

        private void fail(String message) {
            throw new IllegalArgumentException(message + " at character " + position
                    + "; no settings were changed.");
        }
    }
}
