package community.flock.dsl.lsp

private external fun require(module: String): dynamic

private val fs: dynamic by lazy { require("node:fs") }

internal actual fun readFile(path: String): String? = try {
    fs.readFileSync(path, "utf8").unsafeCast<String>()
} catch (e: Throwable) {
    null
}
