package community.flock.dsl.lsp

import community.flock.dsl.language.schema.Keyword
import community.flock.dsl.language.schema.Schema
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** The text of the file at [path], or null when there is no such file or it cannot be read. */
internal expect fun readFile(path: String): String?

/** The schema of a script: the file it is in, and either what it says or why it cannot be used. */
class SchemaSource(val path: String, val text: String, val schema: Schema?, val error: String?)

/**
 * Finds the schema of a script. The schema of `byterails.dsl` is a `byterails.json`, in one of three places:
 *
 * 1. `.dsl/byterails.json`, the schema the project has of its own: in the `.dsl` folder next to the script, or else
 *    in that of the nearest folder above it that has one.
 * 2. `build/dsl/byterails.json` or `target/dsl/byterails.json`, where a plugin of Gradle or Maven writes the schema
 *    of its DSL.
 * 3. `node_modules/<package>/.dsl/byterails.json`, the schema an npm package comes with, for the packages that the
 *    `package.json` of the project depends on.
 *
 * A script with a kind in its name, `shop.intent.dsl`, that has no `shop.intent.json` in any of them takes
 * `intent.json`, looked for in the same places.
 *
 * A schema of the project goes before the others, wherever it is above the script. The others are looked for in
 * the folder of the script first and then in each folder above it, the build folders before the packages.
 *
 * ```json
 * {
 *   "root": ["byterails"],
 *   "keywords": {
 *     "byterails": { "block": ["pkg"] },
 *     "pkg": { "arguments": ["string"], "block": ["allow"], "required": ["allow"], "description": "A package and what it may use" },
 *     "allow": {}
 *   }
 * }
 * ```
 */
class Schemas(private val read: (path: String) -> String?) {
    @Serializable
    private class SchemaFile(val root: List<String>, val keywords: Map<String, KeywordFile>)

    @Serializable
    private class KeywordFile(
        val block: List<String>? = null,
        val description: String? = null,
        val arguments: List<String>? = null,
        val required: List<String> = emptyList(),
        val single: List<String> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The schema of the script at [uri], or null when it has none. A script with a kind in its name, `shop.intent.dsl`,
     * takes the schema of its own name, `shop.intent.json`, or else that of its kind, `intent.json`: so a DSL of many
     * scripts has one schema.
     */
    fun of(uri: String): SchemaSource? {
        val file = path(uri) ?: return null
        val name = file.substringAfterLast('/').substringBeforeLast('.').ifEmpty { return null }
        val folders = generateSequence(file.substringBeforeLast('/', "")) { if ('/' in it) it.substringBeforeLast('/') else null }.toList()
        val kind = name.substringAfterLast('.', "").ifEmpty { null }
        return listOfNotNull(name, kind).firstNotNullOfOrNull { named(it, folders) }
    }

    /** The schema called [name], looked for from the first of [folders], that of the script, upwards. */
    private fun named(name: String, folders: List<String>): SchemaSource? {
        for (folder in folders) {
            val path = "$folder/$SCHEMA_FOLDER/$name.json"
            read(path)?.let { return parse(path, it) }
        }
        folders.forEachIndexed { index, folder ->
            for (path in BUILD_FOLDERS.map { "$folder/$it/$name.json" }) read(path)?.let { return parse(path, it) }
            ofPackages(folder, folders.drop(index), name)?.let { return it }
        }
        return null
    }

    /**
     * The schema that a package of the `package.json` in [folder] comes with. A package is in the `node_modules` of
     * that folder or of a folder [above] it, as Node.js finds it. Two packages with a schema of this name is one
     * too many: which of them is meant is not for the server to say.
     */
    private fun ofPackages(folder: String, above: List<String>, name: String): SchemaSource? {
        val found = packages(read("$folder/package.json") ?: return null).mapNotNull { pkg ->
            above.firstNotNullOfOrNull { modules ->
                val path = "$modules/node_modules/$pkg/$SCHEMA_FOLDER/$name.json"
                read(path)?.let { path to it }
            }
        }
        val (path, text) = found.firstOrNull() ?: return null
        if (found.size == 1) return parse(path, text)
        val others = found.drop(1).joinToString(" and ") { it.first }
        return SchemaSource(
            path,
            found.joinToString("\n") { it.second },
            null,
            "$others ${if (found.size == 2) "is a schema" else "are schemas"} of this script too; put the one to use in a $SCHEMA_FOLDER folder of the project",
        )
    }

    /** The names of the packages a `package.json` depends on; none when it cannot be read. */
    private fun packages(packageJson: String): List<String> {
        val file = try {
            json.parseToJsonElement(packageJson) as? JsonObject
        } catch (e: SerializationException) {
            null
        } ?: return emptyList()
        return DEPENDENCIES.flatMap { (file[it] as? JsonObject)?.keys.orEmpty() }.distinct()
            // A name is a folder, or a scope and a folder: @scope/name
            .filter { pkg -> pkg.split('/').let { parts -> parts.size <= 2 && parts.none { it.isEmpty() || it == "." || it == ".." || '\\' in it } } }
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
        val schema = Schema(
            file.root,
            file.keywords.map { (name, keyword) -> Keyword(name, keyword.block, keyword.description, keyword.arguments, keyword.required, keyword.single) },
        )
        val undefined = schema.undefined()
        if (undefined.isNotEmpty()) {
            val (where, name) = undefined.first()
            return SchemaSource(path, text, null, "$where names '$name', which is not in keywords")
        }
        schema.unknownArguments().firstOrNull()?.let { (name, kind) ->
            return SchemaSource(path, text, null, "the arguments of '$name' name '$kind', which is not one of ${Keyword.ARGUMENTS.joinToString()}")
        }
        schema.outsideBlock().firstOrNull()?.let { (where, name) ->
            return SchemaSource(path, text, null, "the $where names '$name', which is not in its block")
        }
        return SchemaSource(path, text, schema, null)
    }

    companion object {
        const val SCHEMA_FOLDER = ".dsl"

        /** Where the plugins of Gradle and Maven write a schema, in the folder of a project. */
        val BUILD_FOLDERS = listOf("build/dsl", "target/dsl")

        private val DEPENDENCIES = listOf("dependencies", "devDependencies", "optionalDependencies", "peerDependencies")

        /**
         * What to watch to know that a schema changed. Editors do not watch `node_modules`, so for the schemas of
         * packages it is the `package.json` and the lock files that tell.
         */
        val WATCHED = listOf("**/$SCHEMA_FOLDER/*.json") + BUILD_FOLDERS.map { "**/$it/*.json" } +
            listOf("package.json", "package-lock.json", "pnpm-lock.yaml", "yarn.lock").map { "**/$it" }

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
