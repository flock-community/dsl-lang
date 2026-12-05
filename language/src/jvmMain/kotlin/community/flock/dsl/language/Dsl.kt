package community.flock.dsl.language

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
}
