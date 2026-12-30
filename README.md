# SpecXtract

**Automatic REST API Documentation Extractor**

SpecXtract reads the source code of a Java Spring Boot backend, **without running it**, and writes an
OpenAPI 3 description of its REST API: every endpoint with its parameters, request body and response.

SPL1 project, Institute of Information Technology (IIT), University of Dhaka.
Student: Abdul Zohor Imon. Supervisor: Toukir Ahammed.

## Pipeline

```
Java source files -> Lexer -> Parser -> Analyzer -> Writer -> openapi.json
```

| Stage | What it does | Status |
|---|---|---|
| Lexer | Splits Java source text into tokens, skips comments | Done |
| Parser | Builds class, method, field and annotation objects | Done |
| Analyzer | Finds endpoints, parameters and responses from Spring annotations | Done |
| Writer | Writes the result as an OpenAPI JSON file | Done |
| Evaluation | Precision and recall against a hand-made ground truth | Planned |

## Example

Input:

```java
@RestController
@RequestMapping("/api")
public class AuthController {
    @PostMapping("/login")
    public String login(@RequestBody LoginRequest req) { ... }
}

public class LoginRequest {
    @NotNull private String username;
    @NotNull private String password;
}
```

Output (shortened):

```json
"/api/login": {
  "post": {
    "operationId": "login",
    "requestBody": { "required": true, "content": { "application/json": {
      "schema": { "$ref": "#/components/schemas/LoginRequest" } } } },
    "responses": { "200": { "description": "OK" } }
  }
}
...
"LoginRequest": {
  "type": "object",
  "properties": { "username": { "type": "string" }, "password": { "type": "string" } },
  "required": ["username", "password"]
}
```

## Build and run

Requires JDK 17 or newer.

Windows (PowerShell):

```powershell
javac -d out (Get-ChildItem -Recurse src -Filter *.java | ForEach-Object FullName)
java -cp out specxtract.Main --openapi samples --output openapi.json
```

Mac / Linux:

```bash
javac -d out $(find src -name "*.java")
java -cp out specxtract.Main --openapi samples --output openapi.json
```

The last argument of every command can be a folder or a single `.java` file.

| Command | Result |
|---|---|
| `Main <path>` | Lexer only: prints every token |
| `Main --parse <path>` | Lexer and Parser: prints the classes that were found |
| `Main --analyze <path>` | Plus Analyzer: prints the endpoints |
| `Main --openapi <path>` | The whole pipeline: prints the OpenAPI JSON |
| `Main --openapi <path> --output file.json` | The same, written to a file |

Things the tool could not resolve are printed as `WARNING` lines (on the error stream, so the JSON stays clean).

## What it understands

- `@RestController` and `@Controller`, `@RequestMapping` on the class (also several paths)
- `@GetMapping`, `@PostMapping`, `@PutMapping`, `@DeleteMapping`, `@PatchMapping`, `@RequestMapping(method = ...)`
- Handlers that are inherited from a parent class or an interface of the project
- Constants in paths, also constants built from other constants
- `@PathVariable`, `@RequestParam`, `@RequestHeader`, `@CookieValue` (with name, `required`, `defaultValue`)
- `@RequestBody`, expanded into its fields: inherited fields, nested classes, lists, enums, classes that contain themselves
- Required fields: `@NotNull`, `@NotEmpty`, `@NotBlank`, primitive types. `@JsonProperty` renames a field, `@JsonIgnore` removes it
- Response: `ResponseEntity<T>`, `void`, `@ResponseStatus`, and the fields of the response class

## Limitations

- Only Spring. JAX-RS (Jersey) and other frameworks are not read; the tool says so in a warning
- Method bodies are never read. So `ResponseEntity.status(201)`, `request.getParameter("x")` and error responses from exceptions are not found
- Parameters without annotation (for example `@ModelAttribute` forms) are skipped with a warning
- Interfaces that are generated at build time (for example by an OpenAPI generator) are not in the source, so their endpoints cannot be found
- Only the successful response is described, and always as `application/json`
- The Lexer does not understand Java text blocks (`"""`)
- Static fields are recognised by their name (`CONSTANT_NAME`, `serialVersionUID`), because the Parser does not keep modifiers

## Examples and tests

`examples/` has two small projects with the output the tool produced for them (see `examples/README.md`).
The tool was also tried on open-source Spring projects (Ur-Codebin, Quartz Manager, CatWatch, ProxyPrint and
the RealWorld example app), and the documents it wrote were checked with an OpenAPI validator.

## Project structure

```
src/main/java/specxtract/
  Token.java          one piece of code produced by the Lexer
  Lexer.java          stage 1: text -> tokens
  Parser.java         stage 2: tokens -> classes, fields, methods, annotations
  Analyzer.java       stage 3: classes -> endpoints
  OpenApiWriter.java  stage 4: endpoints -> OpenAPI document
  JsonWriter.java     turns maps and lists into JSON text
  Main.java           command line
  model/              data classes: JavaClass, Method, Field, Param, Annotation, Endpoint, EndpointParam
samples/              small files used for the first demos
examples/             example projects with expected output
```
