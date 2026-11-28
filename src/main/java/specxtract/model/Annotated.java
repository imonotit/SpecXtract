package specxtract.model;

import java.util.ArrayList;
import java.util.List;

/** Base class for anything that can carry annotations: class, field, method, parameter. */
public abstract class Annotated {
    public final List<Annotation> annotations = new ArrayList<>();

    public Annotation find(String annotationName) {
        for (Annotation a : annotations) {
            if (a.name.equals(annotationName)) return a;
        }
        return null;
    }

    public boolean has(String annotationName) {
        return find(annotationName) != null;
    }
}
