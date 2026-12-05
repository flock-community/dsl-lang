package community.flock.dsl.language;

import community.flock.dsl.language.schema.Keyword;
import community.flock.dsl.language.schema.Schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The library as a Java application uses it: this is Java on purpose, and runs against the jar that is published. */
class DslTest {

    private static final String SERVICE = """
            service("orders") {
                replicas(3)
                routes {
                    post("/orders", auth = true, level = Level.STRICT)
                }
            }
            """;

    @Test
    void readsCallsArgumentsAndBlocks() {
        DslFile file = Dsl.parse(SERVICE).requireValid();

        DslCall service = file.call("service");
        assertEquals("orders", service.argument(0).asString());
        assertEquals(3, service.call("replicas").argument(0).asInt());
        assertEquals(List.of("replicas", "routes"), service.getCalls().stream().map(DslCall::getName).toList());

        DslCall post = file.allCalls("post").get(0);
        assertEquals(Boolean.TRUE, post.argument("auth").asBoolean());
        assertEquals("level", post.getArguments().get(2).getName());
        assertNull(post.argument("missing"));
        assertEquals(4, post.getRange().getStart().getLine());
        assertEquals(9, post.getRange().getStart().getColumn());
    }

    @Test
    void valuesAreTypes() {
        DslCall post = Dsl.parse(SERVICE).allCalls("post").get(0);
        String described = "";
        for (DslArgument argument : post.getArguments()) {
            DslValue value = argument.getValue();
            if (value instanceof DslString string) {
                described += "string " + string.getValue();
            } else if (value instanceof DslBoolean bool) {
                described += ", boolean " + bool.getValue();
            } else if (value instanceof DslQualified qualified) {
                described += ", name " + qualified.getPath();
            }
        }
        assertEquals("string /orders, boolean true, name Level.STRICT", described);
        assertInstanceOf(DslContainer.class, post);
    }

    @Test
    void parsesAFile(@TempDir Path directory) throws IOException {
        DslFile sample = Dsl.parse(Path.of(System.getProperty("dsl.sample")));
        assertTrue(sample.isValid());
        DslCall byterails = sample.call("byterails");
        assertEquals(37, byterails.calls("pkg").size());
        assertEquals("api", byterails.call("pkg").argument(0).asString());
        assertFalse(sample.getComments().isEmpty());

        Path latin = Files.writeString(directory.resolve("latin.dsl"), "name(\"café\")", StandardCharsets.ISO_8859_1);
        assertEquals("café", Dsl.parse(latin, StandardCharsets.ISO_8859_1).call("name").argument(0).asString());
    }

    @Test
    void aScriptWithMistakesHasProblems() {
        DslFile file = Dsl.parse("service(\"orders\" {\n}");
        assertFalse(file.isValid());
        DslProblem problem = file.getProblems().get(0);
        assertEquals(DslSeverity.ERROR, problem.getSeverity());
        assertEquals(1, problem.getRange().getStart().getLine());

        DslSyntaxException exception = assertThrows(DslSyntaxException.class, file::requireValid);
        assertEquals(file.getProblems(), exception.getProblems());
        assertTrue(exception.getMessage().startsWith("1:"));
    }

    @Test
    void aSchemaSaysWhichKeywordsGoWhere() {
        Schema schema = new Schema(List.of("service"), List.of(
                new Keyword("service", List.of("replicas", "routes")),
                new Keyword("replicas"),
                new Keyword("routes", List.of("post"), "The routes of a service."),
                new Keyword("post")));
        assertTrue(Dsl.parse(SERVICE, schema).isValid());
        assertEquals("The routes of a service.", schema.get("routes").getDescription());

        DslFile file = Dsl.parse("""
                service("orders") {
                    replica(3)
                    post("/orders")
                    replicas(3) { }
                    "text"
                }
                routes { }
                service("payments"
                """, schema);
        assertEquals(
                List.of(
                        "2:5: Unknown keyword 'replica'. Allowed here: replicas, routes",
                        "3:5: 'post' is not allowed in 'service'. Allowed here: replicas, routes",
                        "4:17: 'replicas' does not take a block",
                        "5:5: Expected a keyword. Allowed here: replicas, routes",
                        "7:1: 'routes' is not allowed at the top of the file. Allowed here: service",
                        "8:9: Missing ')' to end the arguments of the call"),
                file.getProblems().stream().map(DslProblem::toString).toList());
        assertEquals(
                List.of(
                        DslProblem.UNKNOWN_KEYWORD,
                        DslProblem.MISPLACED_KEYWORD,
                        DslProblem.UNEXPECTED_BLOCK,
                        DslProblem.UNEXPECTED_STATEMENT,
                        DslProblem.MISPLACED_KEYWORD,
                        DslProblem.SYNTAX),
                file.getProblems().stream().map(DslProblem::getCode).toList());
        assertEquals(List.of(false, false, false, false, false, true), file.getProblems().stream().map(DslProblem::isSyntax).toList());
        assertThrows(DslSyntaxException.class, file::requireValid);

        // Without a schema, which functions there are is up to the DSL
        assertTrue(Dsl.parse("anything { goes(\"here\") }").isValid());
    }

    @Test
    void aSchemaSaysWhichKeywordsAreRequired() {
        Schema schema = new Schema(List.of("service"), List.of(
                new Keyword("service", List.of("replicas", "routes"), "A service.", null, List.of("replicas")),
                new Keyword("replicas"),
                new Keyword("routes", List.of())));
        assertTrue(Dsl.parse("service { replicas(3) }", schema).isValid());
        DslProblem problem = Dsl.parse("service { routes { } }", schema).getProblems().get(0);
        assertEquals("1:1: 'service' requires 'replicas' in its block", problem.toString());
        assertEquals(DslProblem.MISSING_KEYWORD, problem.getCode());

        Schema once = new Schema(List.of("service"), List.of(
                new Keyword("service", List.of("replicas"), null, null, List.of("replicas"), List.of("replicas")),
                new Keyword("replicas")));
        assertTrue(Dsl.parse("service { replicas(3) }", once).isValid());
        DslProblem repeated = Dsl.parse("service { replicas(3); replicas(4) }", once).getProblems().get(0);
        assertEquals("1:24: 'replicas' may stand in 'service' only once", repeated.toString());
        assertEquals(DslProblem.REPEATED_KEYWORD, repeated.getCode());
    }

    @Test
    void aFileIsCheckedAgainstASchema(@TempDir Path directory) throws IOException {
        Schema schema = new Schema(List.of("name"), List.of(new Keyword("name")));
        Path script = Files.writeString(directory.resolve("names.dsl"), "name(\"café\")\nnam(\"thé\")");
        assertEquals("2:1: Unknown keyword 'nam'. Allowed here: name", Dsl.parse(script, schema).getProblems().get(0).toString());
        assertEquals(1, Dsl.parse(script, StandardCharsets.UTF_8, schema).getProblems().size());
    }
}
