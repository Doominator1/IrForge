package nz.irforge.data

/** Mirrors the Flipper-IRDB directory structure exactly (built from each remote's source path). */
class FolderNode(val path: String, val name: String) {
    val folders = ArrayList<FolderNode>()
    val files = ArrayList<DbRemote>()
    /** Remotes in this folder and every subfolder. */
    var total = 0; internal set
    val display: String get() = if (path.isEmpty()) "IRDB" else name.replace('_', ' ')
    /** Lowercased letter used by the A–Z rail. */
    fun sortKey(): String = display.trimStart('_', ' ').lowercase()
}

class FolderTree(db: IrDb) {
    val root = FolderNode("", "")
    private val byPath = HashMap<String, FolderNode>()

    init {
        byPath[""] = root
        for (r in db.remotes) {
            val parts = r.path.split('/')
            var node = root
            node.total++
            for (i in 0 until parts.size - 1) {
                val p = parts.subList(0, i + 1).joinToString("/")
                node = byPath.getOrPut(p) { FolderNode(p, parts[i]).also { node.folders.add(it) } }
                node.total++
            }
            node.files.add(r)
        }
        fun sort(n: FolderNode) {
            // _Converted_ last, then case-insensitive
            n.folders.sortWith(compareBy<FolderNode>({ it.name.startsWith("_") }, { it.sortKey() }))
            n.files.sortBy { fileName(it).lowercase() }
            n.folders.forEach(::sort)
        }
        sort(root)
    }

    fun get(path: String): FolderNode? = byPath[path]
    fun allFolders(): Collection<FolderNode> = byPath.values

    companion object {
        fun fileName(r: DbRemote) = r.path.substringAfterLast('/').removeSuffix(".ir").replace('_', ' ')
    }
}
