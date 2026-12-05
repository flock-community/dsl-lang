package community.flock.dsl.intellij

import com.intellij.ide.plugins.PluginManager
import com.intellij.openapi.extensions.PluginId
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.vfs.VirtualFile
import java.nio.file.Path
import javax.swing.Icon

/** What the plugin is made of: the files that come with it, next to `lib/` in its folder. */
internal object DslPlugin {
    private const val ID = "community.flock.dsl"

    /** The icon of a `.dsl` file; `dsl_dark.svg` is picked by the IDE in a dark theme. */
    val fileIcon: Icon = IconLoader.getIcon("/icons/dsl.svg", DslPlugin::class.java)

    /** The JVM build of the language server. */
    val serverJar: Path get() = folder.resolve("server").resolve("dsl-lsp.jar")

    /** The grammar and language configuration of the VS Code extension, as a TextMate bundle. */
    val textMateBundle: Path get() = folder.resolve("textmate").resolve("dsl")

    private val folder: Path
        get() = checkNotNull(PluginManager.getInstance().findEnabledPlugin(PluginId.getId(ID))) { "Plugin $ID is not loaded" }.pluginPath

    fun isDsl(file: VirtualFile): Boolean = !file.isDirectory && file.extension.equals("dsl", ignoreCase = true)
}
