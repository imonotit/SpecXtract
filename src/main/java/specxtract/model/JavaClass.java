package specxtract.model;

import java.util.ArrayList;
import java.util.List;

/** A class, interface, enum or record found in a source file. */
public class JavaClass extends Annotated {
    public String name;
    public String kind;                 // "class", "interface", "enum" or "record"
    public String file;                 // source file it came from
    public int line;
    public String superClass;           // null if there is no "extends"
    public final List<String> interfaces = new ArrayList<>();
    public final List<Field> fields = new ArrayList<>();
    public final List<Method> methods = new ArrayList<>();
    public final List<String> enumConstants = new ArrayList<>();
}
