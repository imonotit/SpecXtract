package specxtract;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import specxtract.model.Annotation;
import specxtract.model.Endpoint;
import specxtract.model.JavaClass;
import specxtract.model.Method;

/**
 * STAGE 3 of SpecXtract: the Analyzer.
 *
 *   Input : the JavaClass objects made by the Parser (the classes of all files together)
 *   Output: Endpoint objects: HTTP method, full path, parameters and response
 *
 * Idea: the developer already described every endpoint with Spring annotations.
 * The Analyzer only applies simple rules to them:
 *   @RestController            -> this class contains endpoints
 *   @PostMapping("/login")     -> an endpoint: POST /login
 *   @RequestBody LoginRequest  -> the input comes in the request body
 */
public class Analyzer {

    /** The shortcut mapping annotations and the HTTP method each one means. */
    private static final Map<String, String> MAPPING_ANNOTATIONS = Map.of(
            "GetMapping", "GET", "PostMapping", "POST", "PutMapping", "PUT",
            "DeleteMapping", "DELETE", "PatchMapping", "PATCH");

    private final List<JavaClass> classes;                      // every class of the project

    public Analyzer(List<JavaClass> classes) {
        this.classes = classes;
    }

    // ------------------------------------------------------------------ main method

    /** Main method: finds every endpoint of the project. */
    public List<Endpoint> analyze() {
        List<Endpoint> result = new ArrayList<>();
        for (JavaClass controller : findControllers()) {
            String base = basePath(controller);          // the prefix, for example "/api"
            for (Method m : controller.methods) {
                result.addAll(readEndpoints(controller, base, m));
            }
        }
        return result;
    }

    // ------------------------------------------------------------------ controllers

    /** A controller is a class marked with @RestController or @Controller. */
    private List<JavaClass> findControllers() {
        List<JavaClass> list = new ArrayList<>();
        for (JavaClass c : classes) {
            if (c.has("RestController") || c.has("Controller")) list.add(c);
        }
        return list;
    }

    // ------------------------------------------------------------------ endpoints: HTTP method and path

    /** The prefix from @RequestMapping("/api") on the class, or "" if there is none. */
    private String basePath(JavaClass controller) {
        Annotation a = controller.find("RequestMapping");
        String path = (a == null) ? null : a.value();
        return path == null ? "" : path;
    }

    /** The endpoints declared by one handler method, for example @PostMapping("/login"). */
    private List<Endpoint> readEndpoints(JavaClass controller, String base, Method m) {
        List<Endpoint> list = new ArrayList<>();
        for (Annotation a : m.annotations) {
            String http = MAPPING_ANNOTATIONS.get(a.name);          // PostMapping -> POST
            if (http == null) continue;                             // some other annotation
            String sub = a.value() == null ? "" : a.value();        // "/login"
            list.add(new Endpoint(http, joinPath(base, sub), controller.name, m.name));
        }
        return list;
    }

    // ------------------------------------------------------------------ paths

    /**
     * Joins two path parts with exactly one '/' between them:
     *   "/api" + "/login" -> "/api/login",   "api/" + "login" -> "/api/login",   "" + "" -> "/"
     */
    static String joinPath(String base, String sub) {
        String joined = ("/" + base + "/" + sub).replaceAll("/+", "/");    // no double slashes
        if (joined.length() > 1 && joined.endsWith("/")) {
            joined = joined.substring(0, joined.length() - 1);             // no slash at the end
        }
        return joined;
    }
}
