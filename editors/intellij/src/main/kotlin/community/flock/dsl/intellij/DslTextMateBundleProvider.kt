package community.flock.dsl.intellij

import org.jetbrains.plugins.textmate.api.TextMateBundleProvider

/**
 * Makes `.dsl` a file type of the IDE with the grammar and language configuration of the VS Code extension. That
 * gives comments and strings their colors before the server answers, and the editor its brackets, quotes and
 * comment actions. All other colors are the semantic tokens of the server.
 */
internal class DslTextMateBundleProvider : TextMateBundleProvider {
    override fun getBundles(): List<TextMateBundleProvider.PluginBundle> =
        listOf(TextMateBundleProvider.PluginBundle("dsl", DslPlugin.textMateBundle))
}
