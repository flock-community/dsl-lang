package community.flock.dsl.intellij

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.testFramework.LightVirtualFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.util.concurrent.TimeUnit
import kotlin.io.path.isRegularFile

/** Runs in an IDE with the plugin as it is installed: its classes, and the server and the bundle next to them. */
class DslPluginTest : BasePlatformTestCase() {

    fun testTheServerThatComesWithThePluginAnswers() {
        val process = DslLspClientDescriptor(project).createCommandLine().createProcess()
        try {
            val request = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"capabilities":{}}}"""
            process.outputStream.run {
                write("Content-Length: ${request.toByteArray().size}\r\n\r\n$request".toByteArray())
                flush()
            }
            val reader = process.inputStream.bufferedReader()
            val length = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }
                .first { it.startsWith("Content-Length: ") }.substringAfter(": ").toInt()
            val answer = String(CharArray(length).also { chars ->
                var read = 0
                while (read < length) read += reader.read(chars, read, length - read)
            })
            // What the IDE shows of a .dsl file: colors, the structure and folding. Syntax errors are pushed.
            listOf("semanticTokensProvider", "documentSymbolProvider", "foldingRangeProvider").forEach {
                assertTrue("$it is missing in $answer", it in answer)
            }
        } finally {
            process.destroy()
            assertTrue(process.waitFor(10, TimeUnit.SECONDS))
        }
    }

    fun testTheTextMateBundleComesWithThePlugin() {
        val bundle = DslTextMateBundleProvider().getBundles().single().path
        listOf("package.json", "language-configuration.json", "syntaxes/dsl.tmLanguage.json").forEach {
            assertTrue("$it is missing in $bundle", bundle.resolve(it).isRegularFile())
        }
    }

    fun testAStringHasOneColor() {
        val tokens = DslLspClientDescriptor(project).lspCustomization.semanticTokensCustomizer as DslSemanticTokensSupport
        listOf("string", "namespace", "class").forEach {
            assertSame(it, DefaultLanguageHighlighterColors.STRING, tokens.getTextAttributesKey(it, emptyList()))
        }
        assertNotSame(DefaultLanguageHighlighterColors.STRING, tokens.getTextAttributesKey("function", emptyList()))
    }

    fun testOnlyDslFilesAreForTheServerAndHaveTheIcon() {
        val descriptor = DslLspClientDescriptor(project)
        val icons = DslFileIconProvider()
        val dsl = LightVirtualFile("rules.dsl", "")
        val kotlin = LightVirtualFile("rules.kts", "")
        assertTrue(descriptor.isSupportedFile(dsl))
        assertFalse(descriptor.isSupportedFile(kotlin))
        assertSame(DslPlugin.fileIcon, icons.getIcon(dsl, 0, project))
        assertNull(icons.getIcon(kotlin, 0, project))
    }
}
