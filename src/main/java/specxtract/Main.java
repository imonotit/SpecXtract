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

import specxtract.model.Endpoint;
import specxtract.model.EndpointParam;
import specxtract.model.Field;
import specxtract.model.JavaClass;
import specxtract.model.Method;
import specxtract.model.Param;

/**
 * Small program to try the pipeline so far.
 *
 *   java -cp out specxtract.Main samples                       Lexer: print every token
 *   java -cp out specxtract.Main --parse samples               Lexer + Parser: print every class found
 *   java -cp out specxtract.Main --analyze samples             Lexer + Parser + Analyzer: print every endpoint
 *   java -cp out specxtract.Main --openapi samples             the whole pipeline: print the OpenAPI JSON
 *   java -cp out specxtract.Main --openapi samples --output openapi.json   ... or write it to a file
 *   java -cp out specxtract.Main --parse samples/AuthController.java   (a single file works too)
 */
public class Main {

    public static void main(String[] args) throws IOException {
        boolean parse = args.length == 2 && args[0].equals("--parse");
        boolean analyze = args.length == 2 && args[0].equals("--analyze");
        boolean openapi = args.length >= 2 && args[0].equals("--openapi")
                && (args.length == 2 || (args.length == 4 && args[2].equals("--output")));
        String outputFile = (openapi && args.length == 4) ? args[3] : null;
        if (args.length != 1 && !parse && !analyze && !openapi) {
            System.out.println("Usage: java -cp out specxtract.Main <file-or-folder>");
            System.out.println("       java -cp out specxtract.Main --parse <file-or-folder>");
            System.out.println("       java -cp out specxtract.Main --analyze <file-or-folder>");
            System.out.println("       java -cp out specxtract.Main --openapi <file-or-folder> [--output <file>]");
            return;
        }

        Path path = Paths.get(args[(parse || analyze || openapi) ? 1 : 0]);
        List<Path> files = Files.isDirectory(path) ? findJavaFiles(path) : List.of(path);

        if (openapi) {
            writeOpenApi(files, outputFile);
        } else if (analyze) {
            printEndpoints(files);
        } else if (parse) {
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

    // ------------------------------------------------------------ Analyzer output

    private static void printEndpoints(List<Path> files) throws IOException {
        List<JavaClass> all = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        for (Path file : files) {
            List<Token> tokens = new Lexer(read(file)).tokenize();    // stage 1
            Parser parser = new Parser(tokens, file.toString());      // stage 2
            all.addAll(parser.parse());
            warnings.addAll(parser.getWarnings());
        }

        // stage 3: the Analyzer gets the classes of ALL files, because a request body class
        // is often declared in another file than the controller
        Analyzer analyzer = new Analyzer(all);
        List<Endpoint> endpoints = analyzer.analyze();
        warnings.addAll(analyzer.getWarnings());

        for (Endpoint e : endpoints) printEndpoint(e);

        System.out.println(endpoints.size() + " endpoints found, " + warnings.size() + " warnings");
        for (String w : warnings) System.out.println("WARNING " + w);
    }

    private static void printEndpoint(Endpoint e) {
        System.out.println(e.httpMethod + " " + e.path + "   (" + e.controller + "." + e.handler + ")");
        for (EndpointParam p : e.params) {
            System.out.println("  " + p.location + " " + p.name + " : " + p.type
                    + (p.required ? " (required)" : " (optional)"));
            printFields(p, "      ");
        }
        System.out.println("  response: " + e.responseStatus + " "
                + (e.responseType == null ? "(no body)" : e.responseType));
        System.out.println();
    }

    /** The fields of a request body, indented; nested classes are indented further. */
    private static void printFields(EndpointParam p, String indent) {
        for (EndpointParam f : p.fields) {
            String enums = f.enumValues.isEmpty() ? "" : " " + f.enumValues;
            System.out.println(indent + f.name + " : " + f.type + (f.required ? " (required)" : "") + enums);
            printFields(f, indent + "  ");
        }
    }

    // ------------------------------------------------------------ OpenAPI output

    private static void writeOpenApi(List<Path> files, String outputFile) throws IOException {
        List<String> warnings = new ArrayList<>();
        List<JavaClass> all = parseAll(files, warnings);                  // stage 1 + 2

        Analyzer analyzer = new Analyzer(all);                            // stage 3
        List<Endpoint> endpoints = analyzer.analyze();
        warnings.addAll(analyzer.getWarnings());

        OpenApiWriter writer = new OpenApiWriter();                       // stage 4
        String json = writer.write(endpoints);
        warnings.addAll(writer.getWarnings());

        if (outputFile == null) {
            System.out.println(json);
        } else {
            Files.write(Paths.get(outputFile), json.getBytes(StandardCharsets.UTF_8));
            System.out.println("Wrote " + outputFile + ": " + endpoints.size() + " endpoints, "
                    + warnings.size() + " warnings");
        }
        for (String w : warnings) System.err.println("WARNING " + w);     // stderr: keeps the JSON clean
    }

    /** Runs the Lexer and the Parser on every file and collects the classes of all of them. */
    private static List<JavaClass> parseAll(List<Path> files, List<String> warnings) throws IOException {
        List<JavaClass> all = new ArrayList<>();
        for (Path file : files) {
            List<Token> tokens = new Lexer(read(file)).tokenize();
            Parser parser = new Parser(tokens, file.toString());
            all.addAll(parser.parse());
            warnings.addAll(parser.getWarnings());
        }
        return all;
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
