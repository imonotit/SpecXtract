package specxtract;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import specxtract.model.Field;
import specxtract.model.JavaClass;
import specxtract.model.Method;
import specxtract.model.Param;

/**
 * Small program to try the pipeline so far.
 *
 *   java -cp out specxtract.Main samples                       Lexer: print every token
 *   java -cp out specxtract.Main --parse samples               Lexer + Parser: print every class found
 *   java -cp out specxtract.Main --parse samples/AuthController.java   (a single file works too)
 */
public class Main {

    public static void main(String[] args) throws IOException {
        boolean parse = args.length == 2 && args[0].equals("--parse");
        if (args.length != 1 && !parse) {
            System.out.println("Usage: java -cp out specxtract.Main <file-or-folder>");
            System.out.println("       java -cp out specxtract.Main --parse <file-or-folder>");
            return;
        }

        Path path = Paths.get(args[parse ? 1 : 0]);
        List<Path> files = Files.isDirectory(path) ? findJavaFiles(path) : List.of(path);

        if (parse) {
            printClasses(files);
        } else {
            printTokens(files);
        }
    }

    // ------------------------------------------------------------ Lexer output

    private static void printTokens(List<Path> files) throws IOException {
        int total = 0;
        for (Path file : files) {
            List<Token> tokens = new Lexer(read(file)).tokenize();    // <-- the Lexer runs here

            System.out.println("=== " + file + "  (" + tokens.size() + " tokens)");
            for (Token t : tokens) {
                System.out.println("  line " + t.line + "   " + t);
            }
            total += tokens.size();
        }
        System.out.println("\nTotal: " + files.size() + " file(s), " + total + " tokens");
    }

    // ------------------------------------------------------------ Parser output

    private static void printClasses(List<Path> files) throws IOException {
        List<JavaClass> all = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        for (Path file : files) {
            List<Token> tokens = new Lexer(read(file)).tokenize();    // stage 1
            Parser parser = new Parser(tokens, file.toString());      // stage 2
            all.addAll(parser.parse());
            warnings.addAll(parser.getWarnings());
        }

        for (JavaClass c : all) printClass(c);

        System.out.println(all.size() + " classes parsed, " + warnings.size() + " warnings");
        for (String w : warnings) System.out.println("WARNING " + w);
    }

    private static void printClass(JavaClass c) {
        String ext = c.superClass != null ? " extends " + c.superClass : "";
        System.out.println(c.kind + " " + c.name + ext + "   [" + c.file + ":" + c.line + "]");
        if (!c.annotations.isEmpty()) System.out.println("  annotations: " + c.annotations);
        if (!c.enumConstants.isEmpty()) System.out.println("  constants:   " + c.enumConstants);

        for (Field f : c.fields) {
            System.out.println("  field  " + f.type + " " + f.name + notes(f.annotations));
        }
        for (Method m : c.methods) {
            System.out.println("  method " + m.returnType + " " + m.name + notes(m.annotations));
            for (Param p : m.params) {
                System.out.println("         param " + p.type + " " + p.name + notes(p.annotations));
            }
        }
        System.out.println();
    }

    private static String notes(List<?> annotations) {
        return annotations.isEmpty() ? "" : "   " + annotations;
    }

    // ------------------------------------------------------------ helpers

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    /** Finds every .java file inside a folder, including sub-folders. */
    private static List<Path> findJavaFiles(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .collect(Collectors.toList());
        }
    }
}
