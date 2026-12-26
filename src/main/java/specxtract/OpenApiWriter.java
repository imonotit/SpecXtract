package specxtract;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import specxtract.model.Endpoint;
import specxtract.model.EndpointParam;

/**
 * STAGE 4 of SpecXtract: the Writer.
 *
 *   Input : the Endpoint objects made by the Analyzer
 *   Output: the text of an OpenAPI 3 document (JSON)
 *
 * The document is first built as plain Java maps and lists (in the order they should appear),
 * then JsonWriter turns it into text.
 */
public class OpenApiWriter {

    /** What "any HTTP method" (a plain @RequestMapping) becomes in OpenAPI. */
    private static final List<String> ALL_METHODS = List.of("get", "post", "put", "delete", "patch");

    private static final Pattern PATH_VARIABLE = Pattern.compile("\\{([^}]+)\\}");

    /** Text for the common status codes. */
    private static final Map<Integer, String> REASONS = Map.of(
            200, "OK", 201, "Created", 202, "Accepted", 204, "No Content", 400, "Bad Request",
            401, "Unauthorized", 403, "Forbidden", 404, "Not Found", 409, "Conflict", 500, "Internal Server Error");

    private static final Set<String> LISTS = Set.of("List", "Set", "Collection", "Iterable");

    private final List<String> warnings = new ArrayList<>();          // things that could not be written correctly
    private final Map<String, Integer> operationIds = new HashMap<>();    // handler name -> how often used
    private final Set<String> schemaNames = new HashSet<>();                 // classes that get a schema
    private final Map<String, Object> schemas = new LinkedHashMap<>();       // components/schemas

    // ------------------------------------------------------------------ main method

    /** Main method: turns the endpoints into the text of an OpenAPI JSON document. */
    public String write(List<Endpoint> endpoints) {
        warnings.clear();
        operationIds.clear();
        schemaNames.clear();
        schemas.clear();

        collectSchemas(endpoints);                                  // first: so every $ref target is known

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("openapi", "3.0.3");
        root.put("info", info());
        root.put("paths", paths(endpoints));
        if (!schemas.isEmpty()) {
            Map<String, Object> components = new LinkedHashMap<>();
            components.put("schemas", schemas);
            root.put("components", components);
        }
        return JsonWriter.toJson(root);
    }

    public List<String> getWarnings() {
        return warnings;
    }

    // ------------------------------------------------------------------ paths and operations

    /** The "paths" section: for every path, one entry per HTTP method. */
    private Map<String, Object> paths(List<Endpoint> endpoints) {
        Map<String, Map<String, Object>> byPath = new LinkedHashMap<>();
        for (Endpoint e : endpoints) {
            String path = toOpenApiPath(e.path);
            Map<String, Object> item = byPath.computeIfAbsent(path, k -> new LinkedHashMap<>());
            for (String method : httpMethods(e)) {
                if (item.containsKey(method)) {
                    warn("duplicate endpoint " + method.toUpperCase() + " " + path
                            + " (" + e.controller + "." + e.handler + "), ignored");
                    continue;
                }
                item.put(method, operation(e, path));
            }
        }
        return new LinkedHashMap<String, Object>(byPath);
    }

    /** Spring allows {id:[0-9]+}. OpenAPI only knows {id}. */
    private static String toOpenApiPath(String path) {
        return path.replaceAll("\\{([^}:/]+):[^}]*\\}", "{$1}");
    }

    /** ANY (no method given in the code) becomes all the usual methods. */
    private static List<String> httpMethods(Endpoint e) {
        return e.httpMethod.equals("ANY") ? ALL_METHODS : List.of(e.httpMethod.toLowerCase());
    }

    /** One operation = one HTTP method on one path. */
    private Map<String, Object> operation(Endpoint e, String path) {
        Map<String, Object> op = new LinkedHashMap<>();
        op.put("tags", List.of(e.controller));                       // groups the endpoints by controller
        op.put("operationId", operationId(e.handler));

        List<Object> parameters = parameters(e);
        addMissingPathVariables(e, path, parameters);
        if (!parameters.isEmpty()) op.put("parameters", parameters);

        EndpointParam body = bodyOf(e);
        if (body != null) op.put("requestBody", requestBody(body));

        op.put("responses", responses(e));
        return op;
    }

    /** operationId must be unique: login, login_2, login_3 ... */
    private String operationId(String handler) {
        int n = operationIds.merge(handler, 1, Integer::sum);
        return n == 1 ? handler : handler + "_" + n;
    }

    // ------------------------------------------------------------------ parameters and request body

    /** The path, query and header parameters (the request body is not a parameter in OpenAPI). */
    private List<Object> parameters(Endpoint e) {
        List<Object> list = new ArrayList<>();
        for (EndpointParam p : e.params) {
            if (!p.location.equals("body")) list.add(parameter(p));
        }
        return list;
    }

    private Map<String, Object> parameter(EndpointParam p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", p.name);
        m.put("in", p.location);
        m.put("required", p.location.equals("path") || p.required);    // a path parameter is always required
        m.put("schema", schemaOf(p.type, p));
        return m;
    }

    /**
     * Every {name} in the path needs a path parameter in OpenAPI. If the handler does not declare one
     * (Spring may read it somewhere else, for example in a @ModelAttribute method), it is added as a
     * string, with a warning.
     */
    private void addMissingPathVariables(Endpoint e, String path, List<Object> parameters) {
        Matcher m = PATH_VARIABLE.matcher(path);
        while (m.find()) {
            String name = m.group(1);
            boolean declared = false;
            for (EndpointParam p : e.params) {
                if (p.location.equals("path") && p.name.equals(name)) declared = true;
            }
            if (declared) continue;

            Map<String, Object> param = new LinkedHashMap<>();
            param.put("name", name);
            param.put("in", "path");
            param.put("required", true);
            param.put("schema", schema("string", null));
            parameters.add(param);
            warn(e.httpMethod + " " + path + " (" + e.controller + "." + e.handler + "): {" + name
                    + "} has no matching @PathVariable parameter, it was added as a string");
        }
    }

    private static EndpointParam bodyOf(Endpoint e) {
        for (EndpointParam p : e.params) {
            if (p.location.equals("body")) return p;
        }
        return null;
    }

    /** "requestBody": the JSON body, described by a schema. */
    private Map<String, Object> requestBody(EndpointParam p) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("required", p.required);
        body.put("content", jsonContent(schemaOf(p.type, p)));
        return body;
    }

    // ------------------------------------------------------------------ responses

    /** The successful response: status code, and the body if there is one. */
    private Map<String, Object> responses(Endpoint e) {
        Map<String, Object> response = description(REASONS.getOrDefault(e.responseStatus, "Response"));
        if (e.responseType != null) {
            EndpointParam body = e.response != null
                    ? e.response : new EndpointParam("response", "response", e.responseType, false);
            response.put("content", jsonContent(schemaOf(e.responseType, body)));
        }
        Map<String, Object> responses = new LinkedHashMap<>();
        responses.put(String.valueOf(e.responseStatus), response);
        return responses;
    }

    // ------------------------------------------------------------------ schemas (Java type -> OpenAPI type)

    /** Java type written in code -> OpenAPI schema. */
    private Map<String, Object> schemaOf(String type, EndpointParam p) {
        String t = type.trim();
        if (t.startsWith("?")) return new LinkedHashMap<String, Object>();            // wildcard: any value
        if (t.equals("byte[]")) return schema("string", "byte");
        if (t.endsWith("[]")) return arrayOf(schemaOf(t.substring(0, t.length() - 2), p));

        String name = Analyzer.simpleName(t);
        List<String> args = typeArgs(t);                                              // List<User> -> [User]

        if (LISTS.contains(name)) {
            return arrayOf(args.isEmpty() ? new LinkedHashMap<String, Object>() : schemaOf(args.get(0), p));
        }
        if (name.equals("Optional") && !args.isEmpty()) return schemaOf(args.get(0), p);
        if (name.equals("Map")) {
            Map<String, Object> s = schema("object", null);
            if (args.size() == 2) s.put("additionalProperties", schemaOf(args.get(1), p));
            return s;
        }

        switch (name) {
            case "String": case "char": case "Character":
                return schema("string", null);
            case "int": case "Integer": case "short": case "Short": case "byte": case "Byte":
                return schema("integer", "int32");
            case "long": case "Long":
                return schema("integer", "int64");
            case "BigInteger":
                return schema("integer", null);
            case "double": case "Double":
                return schema("number", "double");
            case "float": case "Float":
                return schema("number", "float");
            case "BigDecimal":
                return schema("number", null);
            case "boolean": case "Boolean":
                return schema("boolean", null);
            case "LocalDate":
                return schema("string", "date");
            case "Date": case "LocalDateTime": case "Instant": case "OffsetDateTime": case "ZonedDateTime":
                return schema("string", "date-time");
            case "UUID":
                return schema("string", "uuid");
            case "Object": case "JsonNode":
                return new LinkedHashMap<String, Object>();          // any value
            default:
                break;
        }

        if (p != null && !p.enumValues.isEmpty()) {                  // an enum: a string with fixed values
            Map<String, Object> s = schema("string", null);
            s.put("enum", new ArrayList<>(p.enumValues));
            return s;
        }
        if (schemaNames.contains(name)) return ref(name);            // a class of the project
        return schema("object", null);                               // a class we know nothing about
    }

    /** The arguments of a generic type: Map<String,List<X>> -> [String, List<X>] */
    private static List<String> typeArgs(String type) {
        List<String> args = new ArrayList<>();
        int lt = type.indexOf('<');
        int gt = type.lastIndexOf('>');
        if (lt < 0 || gt < lt) return args;

        String inner = type.substring(lt + 1, gt);
        int depth = 0;
        int start = 0;
        for (int i = 0; i < inner.length(); i++) {
            char c = inner.charAt(i);
            if (c == '<') depth++;
            else if (c == '>') depth--;
            else if (c == ',' && depth == 0) {                       // a comma between two arguments
                args.add(inner.substring(start, i).trim());
                start = i + 1;
            }
        }
        args.add(inner.substring(start).trim());
        return args;
    }

    /** The name of the class behind a type: List<User> -> User */
    private static String className(String type) {
        return Analyzer.simpleName(Analyzer.elementType(type));
    }

    /** Finds every class that needs a schema (request bodies, responses and the classes inside them). */
    private void collectSchemas(List<Endpoint> endpoints) {
        for (Endpoint e : endpoints) {
            for (EndpointParam p : e.params) {
                if (p.location.equals("body")) collectNames(p);
            }
            if (e.response != null) collectNames(e.response);
        }
        for (Endpoint e : endpoints) {
            for (EndpointParam p : e.params) {
                if (p.location.equals("body")) buildSchemas(p);
            }
            if (e.response != null) buildSchemas(e.response);
        }
    }

    /** Pass 1: remember the names, so a schema can refer to a class that is written later (or to itself). */
    private void collectNames(EndpointParam p) {
        if (!p.fields.isEmpty()) schemaNames.add(className(p.type));
        for (EndpointParam f : p.fields) collectNames(f);
    }

    /** Pass 2: write the schema of this class and of every class inside it. */
    private void buildSchemas(EndpointParam p) {
        if (!p.fields.isEmpty()) {
            schemas.putIfAbsent(className(p.type), classSchema(p));
        }
        for (EndpointParam f : p.fields) buildSchemas(f);
    }

    /** {"type": "object", "properties": {...}} */
    private Map<String, Object> classSchema(EndpointParam p) {
        Map<String, Object> s = schema("object", null);
        Map<String, Object> properties = new LinkedHashMap<>();
        for (EndpointParam f : p.fields) {
            properties.put(f.name, schemaOf(f.type, f));
        }
        s.put("properties", properties);

        List<String> required = new ArrayList<>();
        for (EndpointParam f : p.fields) {
            if (f.required) required.add(f.name);                    // @NotNull, @NotEmpty, int ...
        }
        if (!required.isEmpty()) s.put("required", required);
        return s;
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> info() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("title", "API generated by SpecXtract");
        info.put("description", "Extracted from the source code by static analysis. The application was never run.");
        info.put("version", "1.0.0");
        return info;
    }

    private static Map<String, Object> description(String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("description", text);
        return m;
    }

    /** Remembers a warning (the same warning is stored only once). */
    private void warn(String message) {
        if (!warnings.contains(message)) warnings.add(message);
    }

    private static Map<String, Object> schema(String type, String format) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("type", type);
        if (format != null) s.put("format", format);
        return s;
    }

    /** A reference to a named schema: {"$ref": "#/components/schemas/LoginRequest"} */
    private static Map<String, Object> ref(String name) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("$ref", "#/components/schemas/" + name);
        return m;
    }

    /** {"application/json": {"schema": ...}} */
    private static Map<String, Object> jsonContent(Map<String, Object> schema) {
        Map<String, Object> media = new LinkedHashMap<>();
        media.put("schema", schema);
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("application/json", media);
        return content;
    }

    private static Map<String, Object> arrayOf(Map<String, Object> items) {
        Map<String, Object> s = schema("array", null);
        s.put("items", items);
        return s;
    }
}
