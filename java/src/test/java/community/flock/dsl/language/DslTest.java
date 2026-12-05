package community.flock.dsl.language;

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
}
