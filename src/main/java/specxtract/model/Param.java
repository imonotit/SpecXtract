package specxtract.model;

/** A method parameter, e.g. @RequestBody LoginRequest req. */
public class Param extends Annotated {
    public final String name;
    public final String type;    // as written: "Long", "List<User>", "String[]"

    public Param(String name, String type) {
        this.name = name;
        this.type = type;
    }
}
