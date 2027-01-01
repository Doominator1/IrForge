package nz.irforge.data

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import nz.irforge.ir.IrFile
import java.io.File
import java.util.UUID

class CustomRemote(val id: String, val name: String, val category: String, val buttons: List<IrFile.Entry>) {
    val key get() = "custom:$id"
}

/** User-made remotes stored as Flipper-compatible .ir files under filesDir/remotes. */
class CustomStore(ctx: Context) {
    private val dir = File(ctx.filesDir, "remotes").apply { mkdirs() }
    val remotes = mutableStateListOf<CustomRemote>()

    init { reload() }

    fun reload() {
        val l = (dir.listFiles { f -> f.name.endsWith(".ir") } ?: emptyArray()).mapNotNull { f ->
            try {
                val t = f.readText()
                CustomRemote(f.name.removeSuffix(".ir"), IrFile.meta(t, "name") ?: f.name.removeSuffix(".ir"),
                    IrFile.meta(t, "category") ?: "Custom", IrFile.parse(t))
            } catch (_: Exception) { null }
        }.sortedBy { it.name.lowercase() }
        remotes.clear(); remotes.addAll(l)
    }

    fun get(id: String) = remotes.firstOrNull { it.id == id }
    fun byKey(key: String) = if (key.startsWith("custom:")) get(key.substring(7)) else null

    fun save(r: CustomRemote): CustomRemote {
        val text = IrFile.write(r.name, mapOf("name" to r.name, "category" to r.category), r.buttons)
        val f = File(dir, "${r.id}.ir"); val tmp = File(dir, "${r.id}.ir.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.writeText(text); tmp.delete() } // atomic where possible
        val i = remotes.indexOfFirst { it.id == r.id }
        if (i >= 0) remotes[i] = r else remotes.add(r)
        remotes.sortBy { it.name.lowercase() }
        return r
    }

    fun create(name: String, category: String = "Custom", buttons: List<IrFile.Entry> = emptyList()) =
        save(CustomRemote(UUID.randomUUID().toString().substring(0, 8), name.ifBlank { "My remote" }, category, buttons))

    fun delete(id: String) { File(dir, "$id.ir").delete(); remotes.removeAll { it.id == id } }

    fun exportText(r: CustomRemote) = IrFile.write(r.name, mapOf("name" to r.name, "category" to r.category), r.buttons)
}
