package specxtract;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import specxtract.Token.Type;
import specxtract.model.Annotation;
import specxtract.model.Field;
import specxtract.model.JavaClass;
import specxtract.model.Method;
import specxtract.model.Param;

/**
 * STAGE 2 of SpecXtract: the Parser.
 *
 *   Input : the token list made by the Lexer
 *   Output: JavaClass objects (with their fields, method signatures and annotations)
 *
 * Idea: walk through the tokens one by one and recognise the Java structure:
 * "this is a class", "this is an annotation", "this is a method" ...
 * Method bodies are never parsed: they are skipped by counting { and }.
 */
public class Parser {

    /** Thrown when the tokens are not what we expected at this place. */
    public static class ParseException extends RuntimeException {
        public final int line;

        public ParseException(String message, int line) {
            super(message);
            this.line = line;
        }
    }

    /** Words that may stand in front of a declaration. They carry no information for us. */
    private static final Set<String> MODIFIERS = Set.of(
            "public", "private", "protected", "static", "final", "abstract", "synchronized",
            "native", "transient", "volatile", "strictfp", "default", "sealed");

    private final List<Token> tokens;                           // all tokens of one file
    private final String fileName;                              // only used in messages
    private int pos = 0;                                        // the token we are looking at now
    private final List<JavaClass> classes = new ArrayList<>();  // the result
    private final List<String> warnings = new ArrayList<>();    // problems found while parsing

    public Parser(List<Token> tokens, String fileName) {
        this.tokens = tokens;
        this.fileName = fileName;
    }

    public List<String> getWarnings() {
        return warnings;
    }

    // ------------------------------------------------------------------ file level

    /** Main method: goes through the tokens and returns every class found. */
    public List<JavaClass> parse() {
        while (!atEnd()) {
            int start = pos;
            try {
                if (isIdent("package") || isIdent("import")) {
                    skipToSemicolon();              // package a.b;   import x.Y;
                } else {
                    List<Annotation> anns = parseAnnotations();   // @RestController ...
                    skipModifiers();                // public, static, final ...
                    if (isTypeKeyword()) parseTypeDecl(anns);
                    else consume();                 // anything else is not interesting
                }
            } catch (ParseException e) {
                warn(e);                            // remember the problem ...
                recover(start);                     // ... and continue after the broken part
            }
            if (pos == start) consume();            // always make progress
        }
        return classes;
    }

    // ------------------------------------------------------------------ class level

    /** class Name<T> extends A implements B, C { ... } */
    private void parseTypeDecl(List<Annotation> anns) {
        if (is(Type.AT)) {                          // @interface: an annotation type, not needed
            consume();
            consume();
            expectIdent();
            skipBlock();
            return;
        }

        JavaClass cls = new JavaClass();
        cls.file = fileName;
        cls.line = cur().line;
        cls.annotations.addAll(anns);
        cls.kind = consume().text;                  // class | interface | enum | record
        cls.name = expectIdent();
        if (is(Type.LT)) parseTypeArgs();           // type parameters: <T extends Foo>
        if (cls.kind.equals("record")) {            // record components act as fields
            for (Param p : parseParams()) {
                Field f = new Field(p.name, p.type);
                f.annotations.addAll(p.annotations);
                cls.fields.add(f);
            }
        }

        if (isIdent("extends")) {
            consume();
            if (cls.kind.equals("interface")) {
                do { cls.interfaces.add(parseType()); } while (match(Type.COMMA));
            } else {
                cls.superClass = parseType();
            }
        }
        if (isIdent("implements")) {
            consume();
            do { cls.interfaces.add(parseType()); } while (match(Type.COMMA));
        }
        if (isIdent("permits")) {
            while (!is(Type.LBRACE) && !atEnd()) consume();
        }

        classes.add(cls);                           // added before the body, so nested classes come after it
        parseClassBody(cls);
    }

    /** The part between { and }: enum constants first (for enums), then every member. */
    private void parseClassBody(JavaClass cls) {
        expect(Type.LBRACE);
        if (cls.kind.equals("enum")) parseEnumConstants(cls);

        while (!is(Type.RBRACE) && !atEnd()) {
            int start = pos;
            try {
                parseMember(cls);
            } catch (ParseException e) {
                warn(e);                            // one broken member must not stop the whole file
                recover(start);
            }
            if (pos == start) consume();            // always make progress
        }
        expect(Type.RBRACE);
    }

    /** enum Role { ADMIN("a"), USER("u"); ... } */
    private void parseEnumConstants(JavaClass cls) {
        while (is(Type.IDENT) || is(Type.AT)) {
            parseAnnotations();
            cls.enumConstants.add(expectIdent());
            if (is(Type.LPAREN)) skipBalanced(Type.LPAREN, Type.RPAREN);   // constructor arguments
            if (is(Type.LBRACE)) skipBlock();                              // constant with its own body
            if (!match(Type.COMMA)) break;
        }
        match(Type.SEMI);
    }

    /** One member of a class body: field, method, constructor, nested class, initializer block. */
    private void parseMember(JavaClass cls) {
        if (match(Type.SEMI)) return;

        List<Annotation> anns = parseAnnotations();
        skipModifiers();
        anns.addAll(parseAnnotations());                            // after a modifier:  public @ResponseBody Foo f()
        skipModifiers();

        if (is(Type.LBRACE)) { skipBlock(); return; }               // static { ... } or { ... }
        if (isTypeKeyword()) { parseTypeDecl(anns); return; }       // nested class, enum, record ...
        if (is(Type.LT)) parseTypeArgs();                           // generic method:  <T> T foo()

        // constructor:  Name(...) { ... }      compact record constructor:  Name { ... }
        if (is(Type.IDENT) && cur().text.equals(cls.name)
                && (peek(1).type == Type.LPAREN || peek(1).type == Type.LBRACE)) {
            consume();
            if (is(Type.LPAREN)) skipBalanced(Type.LPAREN, Type.RPAREN);
            skipThrows();
            skipBlock();
            return;
        }

        int line = cur().line;
        String type = parseType();
        String name = expectIdent();

        if (is(Type.LPAREN)) {                                      // a method
            Method m = new Method(name, type, line);
            m.annotations.addAll(anns);
            m.params.addAll(parseParams());
            while (is(Type.LBRACKET)) {                             // old style:  int foo()[]
                consume();
                expect(Type.RBRACKET);
            }
            skipThrows();
            if (isIdent("default")) skipToSemicolon();              // annotation member:  String x() default "a";
            else if (is(Type.LBRACE)) skipBlock();                  // the method body is skipped
            else expect(Type.SEMI);                                 // abstract or interface method
            cls.methods.add(m);
        } else {
            parseFieldRest(cls, anns, type, name);
        }
    }

    /** What follows "type name" in a field: [] dimensions, "= initializer", more names after ',', then ';'. */
    private void parseFieldRest(JavaClass cls, List<Annotation> anns, String type, String name) {
        while (true) {
            String fieldType = type;
            while (is(Type.LBRACKET)) {
                consume();
                expect(Type.RBRACKET);
                fieldType += "[]";
            }
            Field f = new Field(name, fieldType);
            f.annotations.addAll(anns);
            cls.fields.add(f);

            if (is(Type.EQ)) {
                consume();
                int start = pos;
                skipInitializer();                  // stops at ';' or before the next name in  a = 1, b = 2;
                f.initializer = constantParts(start, pos);   // useful for constants such as BASE = "/api"
            }
            if (match(Type.COMMA)) {                // private String a, b;
                name = expectIdent();
                continue;
            }
            break;
        }
        expect(Type.SEMI);
    }

    // ------------------------------------------------------------------ parameters and types

    /** The parameter list of a method: (@PathVariable("id") Long id, String... tags) */
    private List<Param> parseParams() {
        List<Param> list = new ArrayList<>();
        expect(Type.LPAREN);
        while (!is(Type.RPAREN) && !atEnd()) {
            List<Annotation> anns = parseAnnotations();
            skipModifiers();                                       // final
            anns.addAll(parseAnnotations());                       // final @Valid Foo f
            String type = parseType();
            if (is(Type.DOT)) {                                    // varargs:  String... names
                while (is(Type.DOT)) consume();
                type += "[]";
            }
            String name = expectIdent();
            while (is(Type.LBRACKET)) {                            // String names[]
                consume();
                expect(Type.RBRACKET);
                type += "[]";
            }
            Param p = new Param(name, type);
            p.annotations.addAll(anns);
            list.add(p);
            if (!match(Type.COMMA)) break;
        }
        expect(Type.RPAREN);
        return list;
    }

    /** Reads a type as text: String, java.util.List<User>, Map<String,List<X>>, int[] ... */
    private String parseType() {
        StringBuilder sb = new StringBuilder(expectIdent());
        while (is(Type.DOT) && peek(1).type == Type.IDENT) {       // qualified name a.b.C
            consume();
            sb.append('.').append(consume().text);
        }
        if (is(Type.LT)) sb.append(parseTypeArgs());
        while (is(Type.LBRACKET) && peek(1).type == Type.RBRACKET) {
            consume();
            consume();
            sb.append("[]");
        }
        return sb.toString();
    }

    /** Reads <...> with any nesting. '>' tokens are separate, so >> needs no special case. */
    private String parseTypeArgs() {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        Token prev = null;
        do {
            Token t = consume();
            if (t.type == Type.EOF) throw error("unterminated type arguments");
            if (t.type == Type.LT) depth++;
            else if (t.type == Type.GT) depth--;
            boolean prevWord = prev != null && (prev.type == Type.IDENT || prev.text.equals("?"));
            if (prevWord && t.type == Type.IDENT) sb.append(' ');  // "? extends Foo"
            sb.append(t.text);
            prev = t;
        } while (depth > 0);
        return sb.toString();
    }

    // ------------------------------------------------------------------ annotations

    /** Reads every annotation in front of a declaration: @RestController @RequestMapping(...) */
    private List<Annotation> parseAnnotations() {
        List<Annotation> list = new ArrayList<>();
        while (is(Type.AT) && !(peek(1).type == Type.IDENT && peek(1).text.equals("interface"))) {
            consume();                                             // @
            String name = expectIdent();
            while (is(Type.DOT) && peek(1).type == Type.IDENT) {   // @a.b.Name  ->  Name
                consume();
                name = consume().text;
            }
            Annotation a = new Annotation(name);
            if (is(Type.LPAREN)) parseAnnotationArgs(a);
            list.add(a);
        }
        return list;
    }

    /** The part in brackets: ("/x")   (value = "/x", required = false)   ({"/a", "/b"}) */
    private void parseAnnotationArgs(Annotation a) {
        expect(Type.LPAREN);
        while (!is(Type.RPAREN) && !atEnd()) {
            String key = "value";                                  // a single unnamed argument is "value"
            if (is(Type.IDENT) && peek(1).type == Type.EQ) {       // key = value
                key = consume().text;
                consume();
            }
            a.args.put(key, parseAnnotationValue());
            if (!match(Type.COMMA)) break;
        }
        expect(Type.RPAREN);
    }

    /** One value, or an array of values in { }. */
    private List<String> parseAnnotationValue() {
        List<String> values = new ArrayList<>();
        if (is(Type.LBRACE)) {                                     // array: {"/a", "/b"}
            consume();
            while (!is(Type.RBRACE) && !atEnd()) {
                values.add(parseValueExpr());
                if (!match(Type.COMMA)) break;
            }
            expect(Type.RBRACE);
        } else {
            values.add(parseValueExpr());
        }
        return values;
    }

    /**
     * Reads one value up to the next ',' ')' or '}'.
     * A plain string gives its content. Anything else (RequestMethod.POST, BASE + "/x")
     * is kept as raw text for the Analyzer to resolve later.
     */
    private String parseValueExpr() {
        List<Token> parts = new ArrayList<>();
        int depth = 0;
        while (!atEnd()) {
            Token t = cur();
            if (depth == 0 && (t.type == Type.COMMA || t.type == Type.RPAREN || t.type == Type.RBRACE)) break;
            if (t.type == Type.LPAREN || t.type == Type.LBRACE) depth++;
            if (t.type == Type.RPAREN || t.type == Type.RBRACE) depth--;
            parts.add(consume());
        }
        if (parts.size() == 1 && parts.get(0).type == Type.STRING) return parts.get(0).text;
        StringBuilder sb = new StringBuilder();
        for (Token t : parts) sb.append(t.type == Type.STRING ? "\"" + t.text + "\"" : t.text);
        return sb.toString();
    }

    // ------------------------------------------------------------------ skipping and checking helpers

    /** Skips everything up to and including the next ';'. */
    private void skipToSemicolon() {
        while (!is(Type.SEMI) && !atEnd()) consume();
        match(Type.SEMI);
    }

    /** Skips modifiers such as public, static, final in front of a declaration. */
    private void skipModifiers() {
        while (true) {
            if (is(Type.IDENT) && MODIFIERS.contains(cur().text)) {
                consume();
            } else if (isIdent("non") && peek(1).text.equals("-") && peek(2).text.equals("sealed")) {
                consume();                          // non-sealed
                consume();
                consume();
            } else {
                break;
            }
        }
    }

    /** Skips "throws A, B" if present. */
    private void skipThrows() {
        if (isIdent("throws")) {
            consume();
            do { parseType(); } while (match(Type.COMMA));
        }
    }

    /**
     * Reads the tokens of an initializer as   "text" + NAME + Other.NAME   and returns the parts.
     * Returns null if there is anything else in it (a method call, a number ...).
     */
    private List<String> constantParts(int from, int to) {
        List<String> parts = new ArrayList<>();
        boolean expectOperand = true;
        for (int i = from; i < to; i++) {
            Token t = tokens.get(i);
            if (expectOperand) {
                if (t.type == Type.STRING) {
                    parts.add("\"" + t.text);
                } else if (t.type == Type.IDENT) {
                    StringBuilder name = new StringBuilder(t.text);
                    while (i + 2 < to && tokens.get(i + 1).type == Type.DOT && tokens.get(i + 2).type == Type.IDENT) {
                        name.append('.').append(tokens.get(i + 2).text);
                        i += 2;
                    }
                    parts.add(name.toString());
                } else {
                    return null;
                }
                expectOperand = false;
            } else {
                if (t.type != Type.SYMBOL || !t.text.equals("+")) return null;
                expectOperand = true;
            }
        }
        return (parts.isEmpty() || expectOperand) ? null : parts;
    }

    /**
     * Skips the value after '=' in a field, up to (not including) the ';'.
     * It also stops before the next name of   int a = 1, b = 2;   A comma is only that kind of separator
     * when "name =" follows. Other commas belong to generics, like new HashMap<String, String>().
     */
    private void skipInitializer() {
        int depth = 0;
        while (!atEnd()) {
            Type t = cur().type;
            if (depth == 0 && (t == Type.SEMI || t == Type.RBRACE)) break;
            if (depth == 0 && t == Type.COMMA && peek(1).type == Type.IDENT && peek(2).type == Type.EQ) break;
            if (t == Type.LPAREN || t == Type.LBRACE || t == Type.LBRACKET) depth++;
            if (t == Type.RPAREN || t == Type.RBRACE || t == Type.RBRACKET) depth--;
            consume();
        }
    }

    /** Skips a { ... } block, counting nested braces. This is how method bodies are skipped. */
    private void skipBlock() {
        skipBalanced(Type.LBRACE, Type.RBRACE);
    }

    /** Skips from an opening bracket to its matching closing bracket. */
    private void skipBalanced(Type open, Type close) {
        expect(open);
        int depth = 1;
        while (depth > 0) {
            Token t = consume();
            if (t.type == Type.EOF) throw new ParseException("unbalanced brackets", t.line);
            if (t.type == open) depth++;
            else if (t.type == close) depth--;
        }
    }

    /** Is the current token the start of a class, interface, enum, record or @interface? */
    private boolean isTypeKeyword() {
        if (is(Type.AT)) return peek(1).type == Type.IDENT && peek(1).text.equals("interface");
        if (!is(Type.IDENT)) return false;
        String s = cur().text;
        if (s.equals("class") || s.equals("interface") || s.equals("enum")) return true;
        return s.equals("record") && peek(1).type == Type.IDENT
                && (peek(2).type == Type.LPAREN || peek(2).type == Type.LT);
    }

    // ------------------------------------------------------------------ error recovery

    /** After an error: skip to the end of the broken member, but do not eat the class's closing '}'. */
    private void recover(int start) {
        if (pos == start) consume();
        int depth = 0;
        while (!atEnd()) {
            Type t = cur().type;
            if (t == Type.LBRACE) {
                depth++;
            } else if (t == Type.RBRACE) {
                if (depth == 0) return;             // end of the enclosing class: leave it for the caller
                depth--;
                if (depth == 0) {
                    consume();
                    return;
                }
            } else if (t == Type.SEMI && depth == 0) {
                consume();
                return;
            }
            consume();
        }
    }

    private void warn(ParseException e) {
        warnings.add(fileName + ":" + e.line + ": " + e.getMessage());
    }

    // ------------------------------------------------------------------ token helpers

    /** The token we are looking at now. */
    private Token cur() {
        return tokens.get(pos);
    }

    /** Look ahead without moving: peek(1) is the next token. */
    private Token peek(int n) {
        return tokens.get(Math.min(pos + n, tokens.size() - 1));
    }

    /** Return the current token and move to the next one (never moves past EOF). */
    private Token consume() {
        Token t = tokens.get(pos);
        if (pos < tokens.size() - 1) pos++;
        return t;
    }

    private boolean atEnd() {
        return cur().type == Type.EOF;
    }

    private boolean is(Type t) {
        return cur().type == t;
    }

    private boolean isIdent(String text) {
        return is(Type.IDENT) && cur().text.equals(text);
    }

    /** If the current token has this type: consume it and return true. */
    private boolean match(Type t) {
        if (is(t)) {
            consume();
            return true;
        }
        return false;
    }

    /** The current token must have this type, otherwise it is an error. */
    private Token expect(Type t) {
        if (!is(t)) throw error("expected " + t + " but found '" + cur().text + "'");
        return consume();
    }

    private String expectIdent() {
        return expect(Type.IDENT).text;
    }

    private ParseException error(String msg) {
        return new ParseException(msg, cur().line);
    }
}
