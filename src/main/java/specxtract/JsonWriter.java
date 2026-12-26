package specxtract;

import java.util.List;
import java.util.Map;

/**
 * Turns maps, lists, strings, numbers and booleans into indented JSON text.
 * Written by hand, so the project needs no JSON library.
 */
public class JsonWriter {

    /** Converts a value to JSON text. A Map becomes an object, a List becomes an array. */
    public static String toJson(Object value) {
        StringBuilder sb = new StringBuilder();
        write(sb, value, 0);
        return sb.toString();
    }

    private static void write(StringBuilder sb, Object value, int level) {
        if (value == null) {
            sb.append("null");
        } else if (value instanceof String) {
            sb.append(quote((String) value));
        } else if (value instanceof Number || value instanceof Boolean) {
            sb.append(value);
        } else if (value instanceof Map) {
            writeObject(sb, (Map<?, ?>) value, level);
        } else if (value instanceof List) {
            writeArray(sb, (List<?>) value, level);
        } else {
            sb.append(quote(value.toString()));
        }
    }

    /** { "key": value, ... } with one entry per line. */
    private static void writeObject(StringBuilder sb, Map<?, ?> map, int level) {
        if (map.isEmpty()) {
            sb.append("{}");
            return;
        }
        sb.append("{\n");
        int i = 0;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            indent(sb, level + 1);
            sb.append(quote(String.valueOf(entry.getKey()))).append(": ");
            write(sb, entry.getValue(), level + 1);
            sb.append(++i < map.size() ? ",\n" : "\n");
        }
        indent(sb, level);
        sb.append('}');
    }

    /** [ ... ]. A list of plain values stays on one line: ["a", "b"]. */
    private static void writeArray(StringBuilder sb, List<?> list, int level) {
        if (list.isEmpty()) {
            sb.append("[]");
            return;
        }
        if (isFlat(list)) {
            sb.append('[');
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(", ");
                write(sb, list.get(i), level);
            }
            sb.append(']');
            return;
        }
        sb.append("[\n");
        for (int i = 0; i < list.size(); i++) {
            indent(sb, level + 1);
            write(sb, list.get(i), level + 1);
            sb.append(i < list.size() - 1 ? ",\n" : "\n");
        }
        indent(sb, level);
        sb.append(']');
    }

    private static boolean isFlat(List<?> list) {
        for (Object o : list) {
            if (!(o instanceof String || o instanceof Number || o instanceof Boolean)) return false;
        }
        return true;
    }

    private static void indent(StringBuilder sb, int level) {
        for (int i = 0; i < level; i++) sb.append("  ");
    }

    /** Puts a string in quotes and escapes the characters JSON does not allow as they are. */
    static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':  sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));   // other control characters
                    else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
