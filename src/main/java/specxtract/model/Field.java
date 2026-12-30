package specxtract.model;

import java.util.List;

/** A class field, e.g. @NotNull private String username; */
public class Field extends Annotated {
    public final String name;
    public final String type;

    /**
     * The value of a constant, for example  static final String URL = BASE + "/calendars";
     * Kept as a list of parts: a string literal starts with a double quote (the quote is only a marker),
     * any other part is a name (BASE or Constants.BASE).
     * null when the initializer is more than strings and names, or when there is none.
     */
    public List<String> initializer;

    public Field(String name, String type) {
        this.name = name;
        this.type = type;
    }
}
