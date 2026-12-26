package specxtract;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    private final List<String> warnings = new ArrayList<>();          // things that could not be written correctly
    private final Map<String, Integer> operationIds = new HashMap<>();    // handler name -> how often used

    // ------------------------------------------------------------------ main method

    /** Main method: turns the endpoints into the text of an OpenAPI JSON document. */
    public String write(List<Endpoint> endpoints) {
        warnings.clear();
        operationIds.clear();

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("openapi", "3.0.3");
        root.put("info", info());
        root.put("paths", paths(endpoints));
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

    /** Java type written in code -> OpenAPI schema. Simple types only for now. */
    private Map<String, Object> schemaOf(String type, EndpointParam p) {
        switch (Analyzer.simpleName(type)) {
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
                if (p != null && !p.fields.isEmpty()) {              // a class with fields: refer to its schema
                    return ref(Analyzer.simpleName(Analyzer.elementType(type)));
                }
                return schema("object", null);
        }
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
}
