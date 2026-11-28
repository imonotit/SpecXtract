package specxtract.model;

import java.util.ArrayList;
import java.util.List;

/** A method signature. The method body is never stored. */
public class Method extends Annotated {
    public final String name;
    public final String returnType;
    public final int line;
    public final List<Param> params = new ArrayList<>();

    public Method(String name, String returnType, int line) {
        this.name = name;
        this.returnType = returnType;
        this.line = line;
    }
}
