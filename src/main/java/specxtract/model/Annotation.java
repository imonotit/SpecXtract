package specxtract.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One annotation, e.g. @GetMapping(value = "/x", produces = "json").
 * Every argument value is a list, because an argument may be an array: {"/a", "/b"}.
 * A single unnamed argument is stored under the key "value".
 */
public class Annotation {
    public final String name;                                   // simple name: "GetMapping"
    public final Map<String, List<String>> args = new LinkedHashMap<>();

    public Annotation(String name) {
        this.name = name;
    }

    public String getFirst(String key) {
        List<String> v = args.get(key);
        return (v == null || v.isEmpty()) ? null : v.get(0);
    }

    /** Main argument list: "value" or, if absent, "path". Empty list when there is none. */
    public List<String> values() {
        List<String> v = args.get("value");
        if (v == null) v = args.get("path");
        return v == null ? List.of() : v;
    }

    /** First of values(), or null. */
    public String value() {
        List<String> v = values();
        return v.isEmpty() ? null : v.get(0);
    }

    @Override
    public String toString() {
        return args.isEmpty() ? "@" + name : "@" + name + args;
    }
}
