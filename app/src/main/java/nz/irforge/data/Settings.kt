package nz.irforge.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import kotlin.reflect.KProperty

/** Persistent, Compose-observable settings. Every write is saved immediately (apply()). */
class Settings(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("irforge", Context.MODE_PRIVATE)
    private val registry = ArrayList<Pref<*>>()

    inner class Pref<T>(val key: String, val def: T) {
        val state: MutableState<T> = mutableStateOf(load())
        init { registry.add(this) }
        @Suppress("UNCHECKED_CAST")
        private fun load(): T = try {
            when (def) {
                is Boolean -> p.getBoolean(key, def) as T
                is Int -> p.getInt(key, def) as T
                is Float -> p.getFloat(key, def) as T
                is String -> (p.getString(key, def) ?: def) as T
                else -> def
            }
        } catch (_: Exception) { def }
        fun set(v: T) {
            if (state.value == v) return
            state.value = v
            p.edit().apply {
                when (v) { is Boolean -> putBoolean(key, v); is Int -> putInt(key, v); is Float -> putFloat(key, v); is String -> putString(key, v) }
            }.apply()
        }
        operator fun getValue(t: Any?, prop: KProperty<*>): T = state.value
        operator fun setValue(t: Any?, prop: KProperty<*>, v: T) = set(v)
        fun reset() = set(def)
    }

    // --- Output
    val backend = Pref("backend", "auto")            // auto | tiqiaa | builtin
    val carrierMode = Pref("carrierMode", "fixed")   // fixed (byte 0, reference driver) | table (experimental)
    val skipModeSwitch = Pref("skipMode", true)
    val frames = Pref("frames", 1)
    val necRepeats = Pref("necRepeats", 1)
    val usbVidPid = Pref("vidpid", "10c4:8468")
    val autoConnect = Pref("autoConnect", true)
    // --- Behaviour
    val haptics = Pref("haptics", true)
    val hapticLevel = Pref("hapticLevel", 2)          // 1 light, 2 normal, 3 strong
    val hapticPerCode = Pref("hapticPerCode", false) // pulse for every code while holding
    val keepScreenOn = Pref("keepScreenOn", true)
    val holdIntervalMs = Pref("holdInterval", 0)
    val spamIntervalMs = Pref("spamInterval", 0)
    val spamCount = Pref("spamCount", 0)
    /** Gap between codes for automated sweeps on Home (100 ms recommended; lower can be missed). */
    val sweepGapMs = Pref("sweepGap", 100)
    val carrierBurst = Pref("carrierBurst", 20000)
    val carrierGap = Pref("carrierGap", 0)              // 0 = infinite
    // --- Browsing / UI
    val showConverted = Pref("showConverted", true)
    val showRawNames = Pref("showRawNames", true)
    val gridColumns = Pref("gridCols", 3)
    val amoled = Pref("amoled", true)
    val showSignalInfo = Pref("signalInfo", false)
    val recentsMax = Pref("recentsMax", 30)
    // --- Capture
    val carrierFilterUs = Pref("carrierFilter", 50)
    val captureTimeoutS = Pref("capTimeout", 30)
    // --- Loop (last used config, JSON)
    val loopConfig = Pref("loopConfig", "")
    val loopPresets = Pref("loopPresets", "[]")
    // --- Lists
    val recents = Pref("recents", "[]")
    val favorites = Pref("favorites", "[]")

    fun resetAll() {
        val keep = setOf("recents", "favorites", "loopPresets")
        registry.filter { it.key !in keep }.forEach { it.reset() }
    }

    fun list(pref: Pref<String>): List<String> = try {
        val a = JSONArray(pref.state.value); List(a.length()) { a.getString(it) }
    } catch (_: Exception) { emptyList() }

    fun setList(pref: Pref<String>, l: List<String>) { pref.set(JSONArray(l).toString()) }

    fun pushRecent(key: String) {
        val l = list(recents).toMutableList(); l.remove(key); l.add(0, key)
        setList(recents, l.take(recentsMax.state.value.coerceIn(5, 200)))
    }
    fun isFav(key: String) = key in list(favorites)
    fun toggleFav(key: String) {
        val l = list(favorites).toMutableList(); if (!l.remove(key)) l.add(0, key); setList(favorites, l)
    }
}
