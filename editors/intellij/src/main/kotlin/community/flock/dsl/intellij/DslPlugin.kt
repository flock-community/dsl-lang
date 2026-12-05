package community.flock.dsl.intellij

import com.intellij.ide.plugins.cl.PluginAwareClassLoader
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.vfs.VirtualFile
import java.nio.file.Path
import javax.swing.Icon

/** What the plugin is made of: the files that come with it, next to `lib/` in its folder. */
internal object DslPlugin {
    private const val FOLDER = "dsl-lang"

    /** The icon of a `.dsl` file; `dsl_dark.svg` is picked by the IDE in a dark theme. */
    val fileIcon: Icon = IconLoader.getIcon("/icons/dsl.svg", DslPlugin::class.java)

    /** The JVM build of the language server. */
    val serverJar: Path get() = folder.resolve("server").resolve("dsl-lsp.jar")

    /** The grammar and language configuration of the VS Code extension, as a TextMate bundle. */
    val textMateBundle: Path get() = folder.resolve("textmate").resolve("dsl")

    /**
     * Where the IDE loaded the plugin from. A test loads the classes of the plugin from the build instead, and
     * then the plugin is in the plugins folder of the IDE under the name the build gives it.
     */
    private val folder: Path
        get() = (DslPlugin::class.java.classLoader as? PluginAwareClassLoader)?.pluginDescriptor?.pluginPath
            ?: PathManager.getPluginsDir().resolve(FOLDER)

    fun isDsl(file: VirtualFile): Boolean = !file.isDirectory && file.extension.equals("dsl", ignoreCase = true)
}
