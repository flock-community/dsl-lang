package community.flock.dsl.intellij

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.lsp.api.LspClient
import com.intellij.platform.lsp.api.LspIntegrationProvider
import com.intellij.platform.lsp.api.ProjectWideLspClientDescriptor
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
 * One server per project, for its `.dsl` files. Highlighting, syntax errors, the structure and folding are all
 * what the IDE does by default with the answers of the server, so nothing here is about the DSL.
 */
internal class DslLspClientDescriptor(project: Project) : ProjectWideLspClientDescriptor(project, "DSL") {
    override fun isSupportedFile(file: VirtualFile): Boolean = DslPlugin.isDsl(file)

    /** `java -jar dsl-lsp.jar`, with the Java runtime the IDE itself runs on: the server talks over stdin and stdout. */
    override fun createCommandLine(): GeneralCommandLine {
        val java = Path.of(System.getProperty("java.home"), "bin", "java")
        return GeneralCommandLine(java.pathString, "-jar", DslPlugin.serverJar.pathString)
            .withCharset(Charsets.UTF_8)
    }
}
