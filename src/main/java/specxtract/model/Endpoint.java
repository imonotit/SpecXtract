package specxtract.model;

import java.util.ArrayList;
import java.util.List;

/** One REST endpoint: an HTTP method and a full path, with its parameters and its response. */
public class Endpoint {
    public final String httpMethod;    // GET, POST, PUT, DELETE, PATCH, or ANY (no method given)
    public final String path;          // full path, for example /api/login
    public final String controller;    // name of the controller class
    public final String handler;       // name of the Java method that handles the request
    public final List<EndpointParam> params = new ArrayList<>();
    public String responseType;        // type of the response body, null when there is none
    public EndpointParam response;     // the response body with its fields, null when there is none
    public int responseStatus = 200;   // HTTP status of a successful response

    public Endpoint(String httpMethod, String path, String controller, String handler) {
        this.httpMethod = httpMethod;
        this.path = path;
        this.controller = controller;
        this.handler = handler;
    }

    @Override
    public String toString() {
        return httpMethod + " " + path;
    }
}
