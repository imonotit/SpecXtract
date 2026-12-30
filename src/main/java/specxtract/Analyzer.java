package specxtract;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import specxtract.model.Annotation;
import specxtract.model.Endpoint;
import specxtract.model.EndpointParam;
import specxtract.model.Field;
import specxtract.model.JavaClass;
import specxtract.model.Method;
import specxtract.model.Param;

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

    /** The annotations that say where a parameter comes from. */
    private static final Map<String, String> PARAM_LOCATIONS = Map.of(
            "PathVariable", "path", "RequestParam", "query", "RequestHeader", "header", "CookieValue", "cookie");

    /** Parameters with these annotations are filled in by the server, the client does not send them. */
    private static final Set<String> INJECTED = Set.of("AuthenticationPrincipal", "RequestAttribute", "SessionAttribute");

    /** Types that only wrap another type: List<User> has the fields of User. */
    private static final Set<String> COLLECTIONS = Set.of("List", "Set", "Collection", "Iterable", "Optional");

    private static final Set<String> PRIMITIVES = Set.of(
            "int", "long", "short", "byte", "boolean", "char", "float", "double");

    /** Names of HttpStatus constants and their numbers (the common ones). */
    private static final Map<String, Integer> STATUS_CODES = Map.ofEntries(
            Map.entry("OK", 200), Map.entry("CREATED", 201), Map.entry("ACCEPTED", 202),
            Map.entry("NO_CONTENT", 204), Map.entry("BAD_REQUEST", 400), Map.entry("UNAUTHORIZED", 401),
            Map.entry("FORBIDDEN", 403), Map.entry("NOT_FOUND", 404), Map.entry("CONFLICT", 409),
            Map.entry("INTERNAL_SERVER_ERROR", 500));

    /** Parameters Spring fills in itself. They are not part of the API, so no warning for them. */
    private static final Set<String> IGNORED_TYPES = Set.of(
            "Model", "ModelMap", "BindingResult", "Errors", "RedirectAttributes", "HttpServletRequest",
            "HttpServletResponse", "HttpSession", "WebRequest", "Principal", "Locale", "Authentication");

    /** Types that need no class of the project to be understood. */
    private static final Set<String> SIMPLE_TYPES = Set.of(
            "String", "Integer", "Long", "Short", "Byte", "Boolean", "Character", "Double", "Float",
            "int", "long", "short", "byte", "boolean", "char", "double", "float", "Object", "Map",
            "BigDecimal", "BigInteger", "Date", "LocalDate", "LocalDateTime", "LocalTime", "Instant",
            "UUID", "JsonNode");

    private final List<JavaClass> classes;                      // every class of the project
    private final Map<String, JavaClass> byName = new HashMap<>();   // simple class name -> class
    private final List<String> warnings = new ArrayList<>();         // things we could not resolve

    public Analyzer(List<JavaClass> classes) {
        this.classes = classes;
        for (JavaClass c : classes) byName.putIfAbsent(c.name, c);
    }

    public List<String> getWarnings() {
        return warnings;
    }

    // ------------------------------------------------------------------ main method

    /** Main method: finds every endpoint of the project. */
    public List<Endpoint> analyze() {
        List<Endpoint> result = new ArrayList<>();
        List<JavaClass> controllers = findControllers();
        if (controllers.isEmpty()) {
            warn("project", hasJaxRs()
                    ? "this looks like a JAX-RS (Jersey) project, only Spring is supported"
                    : "no @RestController or @Controller class was found");
        }

        for (JavaClass controller : controllers) {
            int before = result.size();
            for (Handler h : handlersOf(controller)) {
                List<String> bases = basePaths(controller, h.owner);   // the prefixes, for example "/api"
                result.addAll(readEndpoints(controller, h.owner, bases, h.method));
            }
            if (result.size() == before) {
                warn(controller.name, "no endpoints found. If it implements a generated interface "
                        + "(for example from an OpenAPI generator), that source is not part of the project");
            }
        }
        return result;
    }

    // ------------------------------------------------------------------ controllers

    /** True if a class uses the JAX-RS annotation @Path (Jersey), which this tool does not read. */
    private boolean hasJaxRs() {
        for (JavaClass c : classes) {
            if (c.has("Path")) return true;
        }
        return false;
    }

    /** A controller is a class marked with @RestController or @Controller. */
    private List<JavaClass> findControllers() {
        List<JavaClass> list = new ArrayList<>();
        for (JavaClass c : classes) {
            if (c.has("RestController") || c.has("Controller")) list.add(c);
        }
        return list;
    }

    // ------------------------------------------------------------------ endpoints: HTTP method and path

    /** A handler method and the class that declares it (the controller, a parent class or an interface). */
    private static class Handler {
        final JavaClass owner;
        final Method method;

        Handler(JavaClass owner, Method method) {
            this.owner = owner;
            this.method = method;
        }
    }

    /**
     * The handler methods of a controller: its own methods, plus the methods with mapping annotations
     * that it inherits from a parent class or an interface of the project.
     */
    private List<Handler> handlersOf(JavaClass controller) {
        List<Handler> list = new ArrayList<>();
        for (Method m : controller.methods) list.add(new Handler(controller, m));

        Set<JavaClass> seen = new HashSet<>();
        seen.add(controller);
        collectInherited(controller, list, seen);
        return list;
    }

    private void collectInherited(JavaClass cls, List<Handler> list, Set<JavaClass> seen) {
        List<String> parents = new ArrayList<>(cls.interfaces);
        if (cls.superClass != null) parents.add(0, cls.superClass);
        for (String parentName : parents) {
            JavaClass parent = lookup(parentName);
            if (parent == null || !seen.add(parent)) continue;      // not in the project, or already visited
            for (Method m : parent.methods) {
                if (isMappingMethod(m) && !isOverriddenWithMapping(list, m)) list.add(new Handler(parent, m));
            }
            collectInherited(parent, list, seen);
        }
    }

    private boolean isMappingMethod(Method m) {
        for (Annotation a : m.annotations) {
            if (!httpMethodsOf(a).isEmpty()) return true;
        }
        return false;
    }

    /** A method of the controller with the same name and parameter count that has its own mapping wins. */
    private boolean isOverriddenWithMapping(List<Handler> list, Method m) {
        for (Handler h : list) {
            if (h.method.name.equals(m.name) && h.method.params.size() == m.params.size()
                    && isMappingMethod(h.method)) return true;
        }
        return false;
    }

    /** Prefixes from @RequestMapping("/api") or @RequestMapping({"/a", "/b"}) on the class; [""] if none. */
    private List<String> basePaths(JavaClass controller, JavaClass owner) {
        Annotation a = controller.find("RequestMapping");
        if (a == null) a = owner.find("RequestMapping");            // a mapping on the interface or parent class
        if (a == null || a.values().isEmpty()) return List.of("");
        return a.values();
    }

    /** The endpoints declared by one handler method: one for every prefix, path and HTTP method. */
    private List<Endpoint> readEndpoints(JavaClass controller, JavaClass owner, List<String> bases, Method m) {
        List<Endpoint> list = new ArrayList<>();
        for (Annotation a : m.annotations) {
            List<String> httpMethods = httpMethodsOf(a);
            if (httpMethods.isEmpty()) continue;                    // not a mapping annotation

            List<String> subPaths = a.values();                     // "/a", "/b"
            if (subPaths.isEmpty()) subPaths = List.of("");         // for example a plain @GetMapping
            String where = controller.name + "." + m.name;
            for (String rawBase : bases) {
                String base = resolve(controller, rawBase);          // a constant becomes its value
                checkPath(where, base);
                for (String rawSub : subPaths) {
                    String sub = resolve(owner, rawSub);
                    checkPath(where, sub);
                    for (String http : httpMethods) {
                        list.add(new Endpoint(http, joinPath(base, sub), controller.name, m.name));
                    }
                }
            }
        }
        for (Endpoint e : list) {
            addParams(e, m);
            addResponse(e, m);
        }
        return list;
    }

    /**
     * GET, POST ... for the shortcut annotations. For @RequestMapping: the methods of method = ...,
     * or ANY when no method is given (Spring then accepts every HTTP method).
     * An empty list means: this is not a mapping annotation.
     */
    private List<String> httpMethodsOf(Annotation a) {
        String shortcut = MAPPING_ANNOTATIONS.get(a.name);
        if (shortcut != null) return List.of(shortcut);
        if (!a.name.equals("RequestMapping")) return List.of();

        List<String> raw = a.args.get("method");                    // RequestMethod.GET
        if (raw == null || raw.isEmpty()) return List.of("ANY");
        List<String> result = new ArrayList<>();
        for (String r : raw) result.add(lastSegment(r).toUpperCase());
        return result;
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

    /** A path that is not plain text (a constant like API.LOGIN, or "A" + "/b") is kept as written, with a warning. */
    private void checkPath(String where, String path) {
        if (looksLikeExpression(path)) {
            warn(where, "path '" + path + "' looks like a constant or an expression, it is kept as written");
        }
    }

    /** True for a path that is not plain text: a constant (API.LOGIN, LOGIN_PATH) or an expression ("A" + B). */
    private static boolean looksLikeExpression(String path) {
        boolean constantName = path.matches("[A-Za-z_$][A-Za-z0-9_$.]*")
                && (path.contains(".") || path.equals(path.toUpperCase()));
        return constantName || path.contains("\"") || path.contains("+");
    }

    /** Replaces constants in a path by their value:  CalendarController.BASE_URL + "/x"  ->  /api/calendars/x */
    private String resolve(JavaClass where, String path) {
        if (!looksLikeExpression(path)) return path;
        String value = evaluate(where, splitOperands(path), new HashSet<>());
        return value == null ? path : value;
    }

    /** BASE + "/x"  ->  [BASE, "/x]   (a string literal gets a leading quote, like in Field.initializer) */
    private static List<String> splitOperands(String expression) {
        List<String> parts = new ArrayList<>();
        int i = 0;
        while (i < expression.length()) {
            char c = expression.charAt(i);
            if (c == '"') {
                int end = expression.indexOf('"', i + 1);
                if (end < 0) end = expression.length();
                parts.add("\"" + expression.substring(i + 1, end));
                i = end + 1;
            } else if (c == '+') {
                i++;
            } else {
                int end = i;
                while (end < expression.length() && expression.charAt(end) != '+' && expression.charAt(end) != '"') end++;
                String name = expression.substring(i, end).trim();
                if (!name.isEmpty()) parts.add(name);
                i = end;
            }
        }
        return parts;
    }

    /** Joins the parts of an expression. Returns null if one of the names cannot be resolved. */
    private String evaluate(JavaClass where, List<String> parts, Set<String> visiting) {
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.startsWith("\"")) {
                sb.append(part.substring(1));
            } else {
                String value = constant(where, part, visiting);
                if (value == null) return null;
                sb.append(value);
            }
        }
        return sb.toString();
    }

    /**
     * The value of a constant. 'ref' is BASE (same class, a parent class, or a static import)
     * or Constants.BASE (another class). A constant can be built from other constants.
     */
    private String constant(JavaClass where, String ref, Set<String> visiting) {
        String fieldName = ref;
        String className = null;
        int dot = ref.lastIndexOf('.');
        if (dot >= 0) {                                             // Constants.BASE  or  a.b.Constants.BASE
            fieldName = ref.substring(dot + 1);
            String before = ref.substring(0, dot);
            className = before.substring(before.lastIndexOf('.') + 1);
        }

        JavaClass owner = null;
        Field field = null;
        if (className != null) {
            owner = byName.get(className);
            if (owner != null) field = findField(owner, fieldName);
        } else {
            Set<JavaClass> seen = new HashSet<>();
            for (JavaClass c = where; c != null && seen.add(c) && field == null; c = parentOf(c)) {
                owner = c;                                          // this class, then its parent classes
                field = findField(c, fieldName);
            }
            if (field == null) {                                    // maybe a static import: look in every class
                owner = null;
                for (JavaClass c : classes) {
                    Field f = findField(c, fieldName);
                    if (f == null || f.initializer == null) continue;
                    if (owner != null) return null;                 // two classes have such a constant: unclear
                    owner = c;
                    field = f;
                }
            }
        }
        if (field == null || field.initializer == null) return null;

        String key = owner.name + "." + fieldName;
        if (!visiting.add(key)) return null;                        // a constant that uses itself
        String value = evaluate(owner, field.initializer, visiting);
        visiting.remove(key);
        return value;
    }

    private static Field findField(JavaClass cls, String name) {
        for (Field f : cls.fields) {
            if (f.name.equals(name)) return f;
        }
        return null;
    }

    private JavaClass parentOf(JavaClass cls) {
        return cls.superClass == null ? null : lookup(cls.superClass);
    }

    // ------------------------------------------------------------------ parameters

    /** Reads the parameters of the handler method: from the URL, from headers, or the request body. */
    private void addParams(Endpoint e, Method m) {
        for (Param p : m.params) {
            if (isInjected(p)) continue;                            // not part of the API
            Annotation body = p.find("RequestBody");
            if (body != null) {                                     // the whole request body
                EndpointParam bodyParam = new EndpointParam(p.name, "body", p.type, isRequired(body));
                expandFields(bodyParam, p.type, new HashSet<>());   // LoginRequest -> username, password
                if (isUnknownClass(p.type)) {
                    warn(e, "class '" + elementType(p.type) + "' of the request body was not found, its fields are unknown");
                }
                e.params.add(bodyParam);
                continue;
            }

            boolean found = false;
            for (Annotation a : p.annotations) {
                String location = PARAM_LOCATIONS.get(a.name);      // PathVariable -> path
                if (location == null) continue;
                e.params.add(new EndpointParam(nameOf(a, p.name), location, p.type, isRequired(a)));
                found = true;
                break;
            }
            if (!found && !IGNORED_TYPES.contains(simpleName(p.type))) {
                warn(e, "parameter '" + p.name + "' (" + p.type
                        + ") has no @PathVariable, @RequestParam, @RequestHeader or @RequestBody, skipped");
            }
        }
    }

    /** @PathVariable("id") or @PathVariable(name = "id"); without a name: the Java parameter name. */
    private String nameOf(Annotation a, String javaName) {
        String name = a.value();
        if (name == null) name = a.getFirst("name");
        return (name == null || name.isEmpty()) ? javaName : name;
    }

    /** required = false, or a defaultValue, makes a parameter optional. */
    private boolean isRequired(Annotation a) {
        if ("false".equals(a.getFirst("required"))) return false;
        return a.getFirst("defaultValue") == null;
    }

    private static boolean isInjected(Param p) {
        for (Annotation a : p.annotations) {
            if (INJECTED.contains(a.name)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ classes and types

    /** Finds a class of the project by a type written in code: User, a.b.User, List<User>, User[] ... */
    private JavaClass lookup(String type) {
        return byName.get(simpleName(type));
    }

    /** "a.b.User" -> "User",  "List<User>" -> "List",  "User[]" -> "User" */
    static String simpleName(String type) {
        String t = type.trim();
        int lt = t.indexOf('<');
        if (lt >= 0) t = t.substring(0, lt);
        t = t.replace("[]", "");
        int dot = t.lastIndexOf('.');
        if (dot >= 0) t = t.substring(dot + 1);
        return t.trim();
    }

    /** List<User> and User[] -> User.  Any other type is returned unchanged. */
    static String elementType(String type) {
        String t = type.trim();
        if (t.endsWith("[]")) return elementType(t.substring(0, t.length() - 2));
        int lt = t.indexOf('<');
        if (lt > 0 && t.endsWith(">") && COLLECTIONS.contains(simpleName(t))) {
            return elementType(t.substring(lt + 1, t.length() - 1));
        }
        return t;
    }

    /**
     * Fills target.fields with the fields of the class behind 'type', including inherited fields.
     * Nested classes are expanded too. 'visiting' holds the classes we are inside of right now,
     * so a class that contains itself (User -> Address -> User) does not loop forever.
     */
    private void expandFields(EndpointParam target, String type, Set<String> visiting) {
        JavaClass cls = lookup(elementType(type));
        if (cls == null) return;                                    // String, int, ... or a class we do not have
        if (cls.kind.equals("enum")) {
            target.enumValues.addAll(cls.enumConstants);
            return;
        }
        if (!visiting.add(cls.name)) return;                        // already inside this class: stop
        collectFields(target, cls, visiting);
        visiting.remove(cls.name);
    }

    private void collectFields(EndpointParam target, JavaClass cls, Set<String> visiting) {
        JavaClass parent = cls.superClass == null ? null : lookup(cls.superClass);
        if (parent != null && visiting.add(parent.name)) {          // inherited fields come first
            collectFields(target, parent, visiting);
            visiting.remove(parent.name);
        }
        for (Field f : cls.fields) {
            if (isConstant(f.name) || f.has("JsonIgnore")) continue;
            EndpointParam field = new EndpointParam(jsonName(f), "field", f.type, isRequiredField(f));
            expandFields(field, f.type, visiting);
            target.fields.add(field);
        }
    }

    /** A field is required if it has @NotNull, @NotEmpty or @NotBlank, or if its type is a primitive (int cannot be null). */
    private static boolean isRequiredField(Field f) {
        return f.has("NotNull") || f.has("NotEmpty") || f.has("NotBlank") || PRIMITIVES.contains(f.type);
    }

    /** @JsonProperty("account_username") changes the name that is used in the JSON. */
    private static String jsonName(Field f) {
        Annotation a = f.find("JsonProperty");
        String name = a == null ? null : a.value();
        return (name == null || name.isEmpty()) ? f.name : name;
    }

    /** serialVersionUID and CONSTANT_NAMES are static fields: they are not data of the object. */
    private static boolean isConstant(String name) {
        return name.equals("serialVersionUID")
                || (name.equals(name.toUpperCase()) && !name.equals(name.toLowerCase()));
    }

    /** True for a type that is neither a simple type nor a class of the project. */
    private boolean isUnknownClass(String type) {
        String base = elementType(type);
        return lookup(base) == null && !SIMPLE_TYPES.contains(simpleName(base));
    }

    // ------------------------------------------------------------------ response

    /** The response of the handler: type of the body and the status of a successful call. */
    private void addResponse(Endpoint e, Method m) {
        e.responseType = unwrapResponse(m.returnType);
        e.responseStatus = statusOf(e, m);
        if (e.responseType != null) {                               // User -> its fields, like a request body
            e.response = new EndpointParam("response", "response", e.responseType, false);
            expandFields(e.response, e.responseType, new HashSet<>());
        }
    }

    /** ResponseEntity<User> -> User.  void -> null (no body).  Any other type is returned unchanged. */
    private static String unwrapResponse(String returnType) {
        String t = returnType.trim();
        if (t.equals("void") || t.equals("Void")) return null;

        String outer = simpleName(t);
        if (outer.equals("ResponseEntity") || outer.equals("DeferredResult")) {
            int lt = t.indexOf('<');
            if (lt < 0) return "Object";                            // raw ResponseEntity
            String inner = t.substring(lt + 1, t.lastIndexOf('>')).trim();
            if (inner.equals("Void")) return null;
            if (inner.startsWith("?")) return "Object";             // ResponseEntity<?>
            return inner;
        }
        return t;
    }

    /** 200 by default (that is what Spring does). @ResponseStatus(HttpStatus.CREATED) gives 201. */
    private int statusOf(Endpoint e, Method m) {
        Annotation a = m.find("ResponseStatus");
        if (a == null) return 200;
        String raw = a.value();                                     // HttpStatus.CREATED
        if (raw == null) raw = a.getFirst("code");                  // code = HttpStatus.CREATED
        Integer code = raw == null ? null : STATUS_CODES.get(lastSegment(raw));
        if (raw != null && code == null) warn(e, "unknown status '" + raw + "', 200 is assumed");
        return code == null ? 200 : code;
    }

    // ------------------------------------------------------------------ helpers

    /** "RequestMethod.GET" -> "GET" */
    private static String lastSegment(String text) {
        int dot = text.lastIndexOf('.');
        return dot < 0 ? text : text.substring(dot + 1);
    }

    private void warn(Endpoint e, String message) {
        warn(e.controller + "." + e.handler, message);
    }

    /** Remembers a warning (the same warning is stored only once). */
    private void warn(String where, String message) {
        String w = where + ": " + message;
        if (!warnings.contains(w)) warnings.add(w);
    }
}
