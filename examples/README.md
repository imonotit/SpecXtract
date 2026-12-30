# Examples

Small Spring Boot style projects to try SpecXtract on. They are never run, the tool only reads the source files.

## library-api

Three controllers (books, members, login), request and response classes, an enum and a parent class.
`expected-openapi.json` is what SpecXtract produced for it. It is kept to notice when a change of the code
changes the output. It is **not** an independent ground truth.

Run it from the project folder (after building, see the main README):

```
java -cp out specxtract.Main --openapi examples/library-api --output actual.json
```

Compare with the saved output.
Windows (PowerShell): `Compare-Object (Get-Content actual.json) (Get-Content examples\library-api\expected-openapi.json)`
Mac / Linux: `diff actual.json examples/library-api/expected-openapi.json`
No output means the two files are the same.
