package specxtract.model;

/** A class field, e.g. @NotNull private String username; */
public class Field extends Annotated {
    public final String name;
    public final String type;

    public Field(String name, String type) {
        this.name = name;
        this.type = type;
    }
}
