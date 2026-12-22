package specxtract.model;

import java.util.ArrayList;
import java.util.List;

/**
 * One input of an endpoint: a path, query, header or body parameter.
 * A body parameter (or a field of it) can have its own fields, for example
 * body "req" of type LoginRequest has the fields username and password.
 */
public class EndpointParam {
    public final String name;          // "id", "username"
    public final String location;      // "path", "query", "header", "body" or "field" (inside a body)
    public final String type;          // as written in the code: "Long", "List<User>"
    public boolean required;
    public final List<EndpointParam> fields = new ArrayList<>();   // expanded fields of a class type
    public final List<String> enumValues = new ArrayList<>();      // values, if the type is an enum

    public EndpointParam(String name, String location, String type, boolean required) {
        this.name = name;
        this.location = location;
        this.type = type;
        this.required = required;
    }

    @Override
    public String toString() {
        return location + " " + name + " : " + type + (required ? " (required)" : "");
    }
}
