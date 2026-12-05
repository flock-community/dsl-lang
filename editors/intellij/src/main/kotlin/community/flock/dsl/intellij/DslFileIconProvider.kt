package community.flock.dsl.intellij

import com.intellij.ide.FileIconProvider
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import javax.swing.Icon

/** The dsl-lang icon for `.dsl` files, which are TextMate files to the IDE and would get the icon of those. */
internal class DslFileIconProvider : FileIconProvider {
    override fun getIcon(file: VirtualFile, flags: Int, project: Project?): Icon? =
        if (DslPlugin.isDsl(file)) DslPlugin.fileIcon else null
}
