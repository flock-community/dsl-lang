package community.flock.dsl.lsp

import community.flock.dsl.language.schema.Keyword
import community.flock.dsl.language.schema.Schema
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** The text of the file at [path], or null when there is no such file or it cannot be read. */
internal expect fun readFile(path: String): String?

/** The schema of a script: the file it is in, and either what it says or why it cannot be used. */
class SchemaSource(val path: String, val text: String, val schema: Schema?, val error: String?)

/**
 * Finds the schema of a script. The schema of `byterails.dsl` is `.dsl/byterails.json`: in the `.dsl` folder next
 * to the script, or else in that of the nearest folder above it that has one.
 *
 * ```json
 * {
 *   "root": ["byterails"],
 *   "keywords": {
 *     "byterails": { "block": ["pkg"] },
 *     "pkg": { "block": ["allow"], "description": "A package and what it may use" },
 *     "allow": {}
 *   }
 * }
 * ```
 */
class Schemas(private val read: (path: String) -> String?) {
    @Serializable
    private class SchemaFile(val root: List<String>, val keywords: Map<String, KeywordFile>)

    @Serializable
    private class KeywordFile(val block: List<String>? = null, val description: String? = null)

    private val json = Json { ignoreUnknownKeys = true }

    /** The schema of the script at [uri], or null when it has none. */
    fun of(uri: String): SchemaSource? {
        val file = path(uri) ?: return null
        val name = file.substringAfterLast('/').substringBeforeLast('.').ifEmpty { return null }
        var folder = file.substringBeforeLast('/', "")
        while (true) {
            val path = "$folder/$SCHEMA_FOLDER/$name.json"
            read(path)?.let { return parse(path, it) }
            if ('/' !in folder) return null
            folder = folder.substringBeforeLast('/')
        }
    }

    fun parse(path: String, text: String): SchemaSource {
        val file = try {
            json.decodeFromString(SchemaFile.serializer(), text)
        } catch (e: SerializationException) {
            // The first line says what is wrong; the rest repeats the JSON
            return SchemaSource(path, text, null, e.message?.lineSequence()?.firstOrNull()?.trim() ?: "it is not valid JSON")
        } catch (e: IllegalArgumentException) {
            return SchemaSource(path, text, null, e.message?.lineSequence()?.firstOrNull()?.trim() ?: "it is not a schema")
        }
        val schema = Schema(file.root, file.keywords.map { (name, keyword) -> Keyword(name, keyword.block, keyword.description) })
        val undefined = schema.undefined()
        if (undefined.isNotEmpty()) {
            val (where, name) = undefined.first()
            return SchemaSource(path, text, null, "$where names '$name', which is not in keywords")
        }
        return SchemaSource(path, text, schema, null)
    }

    companion object {
        const val SCHEMA_FOLDER = ".dsl"

        /** The path of a file: URI, with `/` between the folders: `/home/me/a.dsl`, `C:/Users/me/a.dsl`, `//server/share/a.dsl`. */
        fun path(uri: String): String? {
            if (!uri.startsWith("file://", ignoreCase = true)) return null
            val rest = uri.substring("file://".length).substringBefore('?').substringBefore('#')
            val host = rest.substringBefore('/')
            val path = decode(rest.substring(host.length)) ?: return null
            if (!path.startsWith('/')) return null
            return when {
                host.isNotEmpty() && !host.equals("localhost", ignoreCase = true) -> "//$host$path"
                // /C:/Users is C:/Users
                path.length >= 3 && path[1].isLetter() && path[2] == ':' -> path.substring(1)
                else -> path
            }
        }

        /** Resolves the %XX escapes, which are UTF-8 bytes. */
        private fun decode(text: String): String? {
            if ('%' !in text) return text
            val bytes = ArrayList<Byte>(text.length)
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '%') {
                    val byte = text.substring(i + 1, minOf(i + 3, text.length)).takeIf { it.length == 2 }?.toIntOrNull(16) ?: return null
                    bytes += byte.toByte()
                    i += 3
                } else {
                    c.toString().encodeToByteArray().forEach { bytes += it }
                    i++
                }
            }
            return bytes.toByteArray().decodeToString()
        }
    }
}
