package community.flock.dsl.intellij

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.lsp.api.LspClient
import com.intellij.platform.lsp.api.LspIntegrationProvider
import com.intellij.platform.lsp.api.ProjectWideLspClientDescriptor
import com.intellij.platform.lsp.api.customization.LspCustomization
import com.intellij.platform.lsp.api.customization.LspSemanticTokensSupport
import com.intellij.platform.lsp.api.lsWidget.LspClientWidgetItem
import java.nio.file.Path
import kotlin.io.path.pathString

/** Starts the language server when the first `.dsl` file of a project is opened. */
internal class DslLspIntegrationProvider : LspIntegrationProvider {
    override fun fileOpened(project: Project, file: VirtualFile, clientStarter: LspIntegrationProvider.LspClientStarter) {
        if (DslPlugin.isDsl(file)) clientStarter.ensureClientStarted(DslLspClientDescriptor(project))
    }

    override fun createWidgetItem(lspClient: LspClient, currentFile: VirtualFile?): LspClientWidgetItem =
        LspClientWidgetItem(lspClient, currentFile, DslPlugin.fileIcon)
}

/**
 * One server per project, for its `.dsl` files. Syntax errors, the structure and folding are all what the IDE does
 * by default with the answers of the server, and so is the highlighting, but for the color of a string.
 */
internal class DslLspClientDescriptor(project: Project) : ProjectWideLspClientDescriptor(project, "DSL") {
    override fun isSupportedFile(file: VirtualFile): Boolean = DslPlugin.isDsl(file)

    /** `java -jar dsl-lsp.jar`, with the Java runtime the IDE itself runs on: the server talks over stdin and stdout. */
    override fun createCommandLine(): GeneralCommandLine {
        val java = Path.of(System.getProperty("java.home"), "bin", "java")
        return GeneralCommandLine(java.pathString, "-jar", DslPlugin.serverJar.pathString)
            .withCharset(Charsets.UTF_8)
    }

    override val lspCustomization: LspCustomization = object : LspCustomization() {
        override val semanticTokensCustomizer = DslSemanticTokensSupport
    }
}

/**
 * The colors of the IDE for the semantic tokens of the server, with a string in one color, as the IDE shows a
 * string in any language. The server says of a dotted name in a string, such as "org.slf4j.Logger", what is a
 * package and what a class, and it has no other packages and classes than those. By default the IDE gives a package
 * the color of plain text, so that such a string would not look like a string at all.
 */
internal object DslSemanticTokensSupport : LspSemanticTokensSupport() {
    private val inString = setOf("namespace", "class")

    override fun getTextAttributesKey(tokenType: String, modifiers: List<String>): TextAttributesKey? =
        if (tokenType in inString) DefaultLanguageHighlighterColors.STRING
        else super.getTextAttributesKey(tokenType, modifiers)
}
