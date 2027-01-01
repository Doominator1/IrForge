package nz.irforge

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nz.irforge.data.*

class RemoteView(
    val key: String, val title: String, val brand: String, val category: String, val subtitle: String,
    val buttons: List<Btn>, val custom: CustomRemote? = null,
)

class App : Application() {
    lateinit var settings: Settings; private set
    lateinit var engine: Engine; private set
    lateinit var haptics: Haptics; private set
    lateinit var custom: CustomStore; private set
    val db = mutableStateOf<IrDb?>(null)
    val dbError = mutableStateOf<String?>(null)
    val tree = mutableStateOf<FolderTree?>(null)

    override fun onCreate() {
        super.onCreate()
        I = this
        settings = Settings(this)
        haptics = Haptics(this, settings)
        engine = Engine(this, settings)
        engine.haptics = haptics
        custom = CustomStore(this)
        engine.scope.launch {
            try {
                val d = withContext(Dispatchers.IO) { IrDb.get(this@App) }
                val t = withContext(Dispatchers.Default) { FolderTree(d) }
                db.value = d; tree.value = t
            }
            catch (e: Exception) { dbError.value = e.toString() }
        }
    }

    fun dbButtons(d: IrDb, r: DbRemote): List<Btn> = List(r.buttonCount) { k ->
        val i = r.firstButton + k
        Btn(d.buttonName(i), d.buttonCanon(i), d.signalOffset(i)) { d.signal(i) }
    }

    fun resolve(key: String): RemoteView? {
        custom.byKey(key)?.let { c ->
            return RemoteView(c.key, c.name, "Custom", c.category, "${c.buttons.size} buttons · learned/custom",
                CanonMatcher.ofRemote(c.buttons.map { it.name }).let { cs -> c.buttons.mapIndexed { i, e -> Btn(e.name, cs[i], e.signal) { e.signal } } }, c)
        }
        val d = db.value ?: return null
        val r = d.byKey(key) ?: return null
        return RemoteView(r.key, r.name, r.brand, d.categories[r.category],
            "${r.buttonCount} buttons · ${if (r.converted) "converted" else "curated"} · ${r.path}", dbButtons(d, r))
    }

    companion object { lateinit var I: App; private set }
}
