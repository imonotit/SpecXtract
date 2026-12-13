package specxtract;

import java.util.ArrayList;
import java.util.List;

import specxtract.Token.Type;
import specxtract.model.JavaClass;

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

    private final List<Token> tokens;                           // all tokens of one file
    private final String fileName;                              // only used in messages
    private int pos = 0;                                        // the token we are looking at now
    private final List<JavaClass> classes = new ArrayList<>();  // the result

    public Parser(List<Token> tokens, String fileName) {
        this.tokens = tokens;
        this.fileName = fileName;
    }

    // ------------------------------------------------------------------ file level

    /** Main method: goes through the tokens and returns every class found. */
    public List<JavaClass> parse() {
        while (!atEnd()) {
            if (isIdent("package") || isIdent("import")) {
                skipToSemicolon();                  // package a.b;   import x.Y;
            } else {
                consume();                          // everything else: not handled yet
            }
        }
        return classes;
    }

    // ------------------------------------------------------------------ skipping and checking helpers

    /** Skips everything up to and including the next ';'. */
    private void skipToSemicolon() {
        while (!is(Type.SEMI) && !atEnd()) consume();
        match(Type.SEMI);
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
