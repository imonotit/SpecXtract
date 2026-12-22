package specxtract;

import java.util.ArrayList;
import java.util.List;

import specxtract.model.Endpoint;
import specxtract.model.JavaClass;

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

    private final List<JavaClass> classes;                      // every class of the project

    public Analyzer(List<JavaClass> classes) {
        this.classes = classes;
    }

    // ------------------------------------------------------------------ main method

    /** Main method: finds every endpoint of the project. */
    public List<Endpoint> analyze() {
        List<Endpoint> result = new ArrayList<>();
        for (JavaClass controller : findControllers()) {
            // the endpoints of a controller are read in the next steps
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
}
