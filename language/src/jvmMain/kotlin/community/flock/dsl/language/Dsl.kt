package community.flock.dsl.language

import community.flock.dsl.language.schema.Schema
import java.io.IOException
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path

/**
 * Where to start: parses a script into a [DslFile].
 *
 * ```java
 * DslFile file = Dsl.parse(Path.of("service.dsl")).requireValid();
 * for (DslCall service : file.calls("service")) {
 *     String name = service.argument(0).asString();
 * }
 * ```
 *
 * Parsing never fails on what is in a script: mistakes are in [DslFile.problems], and [DslFile.requireValid]
 * throws for them.
 *
 * With a [Schema] of the DSL, a script is checked against it as the language server checks it in an editor: a
 * statement that is not a keyword of the schema, or one in a block where it does not belong, is a problem too.
 *
 * ```java
 * Schema schema = new Schema(List.of("service"), List.of(
 *     new Keyword("service", List.of("replicas")),
 *     new Keyword("replicas")));
 * DslFile file = Dsl.parse(Path.of("service.dsl"), schema).requireValid();
 * ```
 */
object Dsl {
    /** Parses the text of a script. */
    @JvmStatic
    fun parse(text: String): DslFile = parseDsl(text)

    /** Reads the file at [path] as UTF-8 and parses it. */
    @JvmStatic
    @Throws(IOException::class)
    fun parse(path: Path): DslFile = parse(path, Charsets.UTF_8)

    /** Reads the file at [path] in [charset] and parses it. */
    @JvmStatic
    @Throws(IOException::class)
    fun parse(path: Path, charset: Charset): DslFile = parseDsl(Files.readString(path, charset))

    /** Parses the text of a script, and checks it against the [schema] of its DSL. */
    @JvmStatic
    fun parse(text: String, schema: Schema): DslFile = parseDsl(text, schema)

    /** Reads the file at [path] as UTF-8, parses it, and checks it against the [schema] of its DSL. */
    @JvmStatic
    @Throws(IOException::class)
    fun parse(path: Path, schema: Schema): DslFile = parse(path, Charsets.UTF_8, schema)

    /** Reads the file at [path] in [charset], parses it, and checks it against the [schema] of its DSL. */
    @JvmStatic
    @Throws(IOException::class)
    fun parse(path: Path, charset: Charset, schema: Schema): DslFile = parseDsl(Files.readString(path, charset), schema)
}
