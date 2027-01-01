package nz.irforge.data

/**
 * Port of tools/canon.py (token-based button-name classifier). Parity-tested against every name in the IRDB.
 * Splits a label into words, maps spellings to meanings, and only classifies when every word is understood.
 */
object CanonMatcher {
    private val WORDS = HashMap<String, String>()
    private fun w(meaning: String, vararg sp: String) { for (s in sp) WORDS[s] = meaning }

    init {
        w("power", "power", "pwr", "powa", "standby", "stby", "stndby")
        w("on", "on", "ein"); w("off", "off", "aus")
        w("onoff", "onoff", "onstby", "anaus", "einaus")
        w("vol", "vol", "volume", "vl", "vlm")
        w("ch", "ch", "chan", "channel", "chn", "prog", "program", "page", "pg", "preset", "pset", "station", "sta", "tune", "tuning")
        w("track", "track", "trk", "chapter", "chap")
        w("up", "up", "upp", "inc", "increase", "raise")
        w("down", "down", "dn", "dwn", "dwm", "dow", "dwon", "donw", "dec", "decrease", "lower")
        w("plus", "plus"); w("minus", "minus")
        w("mute", "mute", "muting")
        w("left", "left", "lft"); w("right", "right", "rgt", "rght", "rigth")
        w("ok", "ok", "okay", "enter", "ent", "select", "sel", "confirm", "center", "centre")
        w("menu", "menu", "mnu")
        w("back", "back", "return", "ret", "exit", "esc", "cancel", "rtn")
        w("home", "home", "smarthub", "smart", "hub")
        w("input", "input", "source", "src", "inp", "av", "inputselect", "tvav", "avtv", "tvvideo", "hdmi")
        w("info", "info", "information", "display", "disp", "osd", "status")
        w("guide", "guide", "epg")
        w("play", "play"); w("pause", "pause", "still"); w("playpause", "playpause", "pp")
        w("stop", "stop"); w("next", "next", "nxt"); w("prev", "prev", "previous", "prv")
        w("ff", "ff", "ffwd", "fwd", "forward", "fastforward", "fastfwd", "fo")
        w("rew", "rew", "rewind", "rw", "rev", "reverse", "backward", "fr")
        w("skip", "skip"); w("search", "search", "srch", "scan")
        w("rec", "rec", "record", "recording")
        w("eject", "eject", "openclose", "tray", "open", "close")
        w("temp", "temp", "temperature", "heat")
        w("warmer", "warmer"); w("cooler", "cooler")
        w("mode", "mode", "func", "function")
        w("fan", "fan", "speed", "fanspeed", "wind")
        w("swing", "swing", "turn", "osc", "oscillate", "oscillation", "oscillating", "rotate", "rotation")
        w("timer", "timer", "sleep", "sleeptimer", "offtimer")
        w("bright", "bright", "brightness", "bri", "brt", "light")
        w("dim", "dim")
        w("subtitle", "subtitle", "subtitles", "subt", "subs", "cc", "caption", "captions")
        w("sub", "sub")
        w("settings", "settings", "setting", "setup", "options", "option", "opt", "tools")
        w("red", "red"); w("green", "green"); w("yellow", "yellow"); w("blue", "blue")
        w("repeat", "repeat", "rpt", "again")
        w("text", "text", "teletext", "ttx", "txt")
        w("zoom", "zoom")
    }

    private val DEVICE = setOf("tv", "stb", "dvd", "vcr", "vtr", "cd", "sat", "cbl", "cable", "aux", "tuner", "sirius", "ld", "md",
        "tape", "bd", "bluray", "main", "system", "remote", "box", "receiver", "projector", "proj", "monitor",
        "whole", "unit", "zone", "raw", "alt", "all", "audio", "top", "popup", "pop", "disc", "the")
    private val NAV = setOf("cursor", "curser", "cur", "nav", "arrow", "dir", "direction")
    private val KEYWORD = setOf("key", "btn", "button", "kp", "num", "digit", "number", "no", "nr", "assert", "toggle", "tog", "fast")
    private val CONTEXT = DEVICE + NAV + KEYWORD
    private val LETTERS = mapOf("c" to "nav", "f" to "fwd", "r" to "bwd", "p" to "ch", "v" to "v", "a" to "deck", "b" to "deck",
        "u" to "u", "d" to "d", "t" to "t")
    private val POWER_DENY = setOf("save", "saving", "mode", "level", "light", "led", "supply", "eco", "meter", "bass", "zoom", "focus",
        "ful", "pip", "picture", "pic", "fan", "sub", "lamp", "management", "manage", "setting", "settings",
        "saver", "auto", "outlet", "indicator")
    private val POWER_EXTRA = setOf("input", "rec", "timer", "mute", "info", "ok", "play", "search", "skip", "fan", "red", "green", "blue", "yellow")
    private val TRANSPORT = setOf("skip", "track", "search", "ff", "rew", "next", "prev")

    private val SYMBOLS = listOf(">>|" to " next ", "|<<" to " prev ", ">||" to " playpause ", "||" to " pause ", "[]" to " stop ",
        ">>" to " ff ", "<<" to " rew ", ">" to " play ", "<" to " ", "^" to " up ", "+" to " plus ")
    private val COMPOUND = listOf(
        Regex("""on\s*/\s*off|on[_\- ]off|off[_\- .]on|off\s*/\s*on""") to " onoff ",
        Regex("""on\s*/\s*stby""") to " onstby ",
        Regex("""(?<![a-z])an[\s_/\-]*aus""") to " anaus ",
        Regex("""ein[\s_/\-]*aus""") to " einaus ",
        Regex("""prev[\s_\-]*menu""") to " back ",
        Regex("""play\s*/\s*pause""") to " playpause ",
        Regex("""open\s*/\s*close""") to " openclose ",
        Regex("""tv\s*/\s*av""") to " tvav ",
        Regex("""av\s*/\s*tv""") to " avtv ",
        Regex("""tv\s*/\s*video""") to " tvvideo ",
        Regex("""stand[\s_\-]*by""") to " standby ",
        Regex("""set[\s_\-]*up""") to " setup ",
        Regex("""sub[\s_\-]*titles?""") to " subtitle ",
        Regex("""turn[\s_\-]*(?=on|off)""") to " ",
        Regex("""smart[\s_\-]*hub""") to " smarthub ",
        Regex("""top[\s_\-]*menu""") to " menu ",
        Regex("""(?<![a-z])z(one)?[\s_\-]*\d(?!\d)""") to " zone ",
        Regex("""(?<![a-z])mz(?![a-z])""") to " zone ",
        Regex("""(?<![a-z])(num|digit|key|btn|no)(\d)""") to "$1 $2",
        Regex("""(hdmi|input)[\s_\-]*\d+""") to " $1 ",
    )
    private val CAMEL = Regex("""([a-z])([A-Z][a-z])""")
    private val TRAIL_MINUS = Regex("""-(?=[\s_)\]'"]*$)""")
    private val SPLIT = Regex("""[^a-z0-9]+""")
    private val ALNUM_DIGITS = Regex("""([a-z]{2,})(\d+)""")

    private fun isDigits(t: String) = t.isNotEmpty() && t.all { it in '0'..'9' }

    fun tokens(name: String): List<String> {
        var s = CAMEL.replace(name.trim(), "$1 $2").lowercase()
        for ((a, b) in COMPOUND) s = a.replace(s, b)
        s = TRAIL_MINUS.replace(s, " minus ")
        for ((a, b) in SYMBOLS) s = s.replace(a, b)
        val out = ArrayList<String>()
        for (t in s.split(SPLIT)) {
            if (t.isEmpty()) continue
            if (t in WORDS || t in CONTEXT || t in LETTERS || isDigits(t)) { out.add(t); continue }
            var split: List<String>? = null
            ALNUM_DIGITS.matchEntire(t)?.let { m -> if (m.groupValues[1] in WORDS || m.groupValues[1] in CONTEXT) split = listOf(m.groupValues[1], m.groupValues[2]) }
            if (split == null && t.length > 3 && t.last() in "ud" && t.dropLast(1) in setOf("vol", "ch")) split = listOf(t.dropLast(1), t.takeLast(1))
            if (split == null) for (i in 2 until t.length - 1) {
                val a = t.substring(0, i); val b = t.substring(i)
                if ((a in WORDS || a in CONTEXT) && (b in WORDS || b in KEYWORD || b in NAV) && !(a in CONTEXT && b in CONTEXT)) { split = listOf(a, b); break }
            }
            if (split == null && t.length > 2 && t[0] in "fr" && t.substring(1) in setOf("scan", "srch", "skip", "trk")) split = listOf(t.substring(0, 1), t.substring(1))
            out.addAll(split ?: listOf(t))
        }
        return out
    }

    private fun c(n: String) = Canon.valueOf(n)

    fun of(name: String): Canon {
        val toks = tokens(name)
        if (toks.isEmpty()) return Canon.OTHER
        if (toks == listOf("u")) return Canon.UP
        if (toks == listOf("p", "p")) return Canon.PLAY_PAUSE
        if (toks == listOf("c", "c")) return Canon.SUBTITLE
        if (toks == listOf("f", "f") || toks == listOf("f", "ff")) return Canon.FFWD
        if (toks == listOf("f", "r")) return Canon.REWIND
        val colour = toks.filter { it in setOf("r", "g", "y", "b") }
        if (colour.size == 1 && toks.size > 1 && toks.all { it in setOf("tv", "key", "btn", "button") || it == colour[0] })
            return mapOf("r" to Canon.RED, "g" to Canon.GREEN, "y" to Canon.YELLOW, "b" to Canon.BLUE)[colour[0]]!!
        if (toks == listOf("v", "plus")) return Canon.VOL_UP
        if (toks == listOf("v", "minus")) return Canon.VOL_DOWN

        val words = toks.mapNotNull { WORDS[it] }
        var letters = toks.mapNotNull { LETTERS[it] }
        val digits = toks.filter { isDigits(it) }
        val unknown = toks.filter { it !in WORDS && it !in CONTEXT && it !in LETTERS && !isDigits(it) }
        val hasDevice = toks.any { it in DEVICE }
        var S = words.toMutableSet()

        val PW = setOf("power", "on", "off", "onoff")
        val extras = S - PW
        fun powerOf(s: Set<String>): Canon = when {
            "onoff" in s || ("on" in s && "off" in s) -> Canon.POWER
            "off" in s -> Canon.POWER_OFF
            "on" in s -> Canon.POWER_ON
            else -> Canon.POWER
        }
        if ("power" in S && POWER_EXTRA.containsAll(extras) && extras.size + unknown.size <= 2 && S.none { it in setOf("up", "down", "plus", "minus") }
            && unknown.none { it in POWER_DENY } && !("fan" in extras && (S.contains("on") || S.contains("off")))) {
            return powerOf(S intersect PW)
        }
        if (S == setOf("onoff") && letters.isEmpty() && digits.isEmpty() && unknown.size <= 1) return Canon.POWER
        if (S.any { it in PW } && PW.containsAll(S) && letters.isEmpty()) {
            if ("power" !in S && (unknown.isNotEmpty() || digits.isNotEmpty())) return Canon.OTHER
            if (unknown.isNotEmpty() && (unknown.size > 2 || unknown.any { it in POWER_DENY })) return Canon.OTHER
            return powerOf(S)
        }
        if (unknown.isNotEmpty()) return Canon.OTHER

        if (digits.isNotEmpty()) {
            if (digits.size == 1 && digits[0].length == 1 && S.isEmpty() && letters.isEmpty() && toks.all { it in KEYWORD || it == "tv" || isDigits(it) })
                return c("D" + digits[0])
            return Canon.OTHER
        }

        val dirs = setOf("up", "down", "plus", "minus")
        if ("u" in letters || "d" in letters) {
            if (S.any { it in setOf("vol", "ch", "temp") } && S.none { it in dirs } && !("u" in letters && "d" in letters)) S.add(if ("u" in letters) "up" else "down")
            else return Canon.OTHER
        }
        if ("t" in letters) { if (S.isNotEmpty() && setOf("up", "down").containsAll(S)) S.add("temp") else return Canon.OTHER }
        if ("v" in letters) { if (S.any { it == "vol" || it == "ch" }) S.add("down") else return Canon.OTHER }
        if ("ch" in letters) { if (S.isNotEmpty() && dirs.containsAll(S)) S.add("ch") else return Canon.OTHER }
        if ("nav" in letters && !(S.isNotEmpty() && setOf("up", "down", "left", "right", "ok").containsAll(S))) return Canon.OTHER
        if (("fwd" in letters || "bwd" in letters) && S.isNotEmpty() && setOf("ff", "rew").containsAll(S)) letters = letters.filter { it != "fwd" && it != "bwd" }
        if ("fwd" in letters || "bwd" in letters) {
            if (S.none { it in setOf("skip", "track", "search") } || ("fwd" in letters && "bwd" in letters)) return Canon.OTHER
            S.add(if ("fwd" in letters) "next" else "prev")
        }
        if ("deck" in letters && S.none { it in TRANSPORT || it in setOf("play", "pause", "stop", "rec", "repeat") }) return Canon.OTHER
        if (S.isEmpty()) return Canon.OTHER

        val sym = S.contains("plus") || S.contains("minus")
        val up = S.contains("up") || S.contains("plus"); val dn = S.contains("down") || S.contains("minus")
        if (up && dn) return Canon.OTHER
        val core = S - setOf("up", "down", "plus", "minus", "on", "off", "onoff")
        val mods = S.any { it == "on" || it == "off" || it == "onoff" }
        fun first(m: String) = toks.indexOfFirst { WORDS[it] == m }

        if (core == setOf("mute")) return Canon.MUTE
        if (core == setOf("vol") && !mods) return if (up) Canon.VOL_UP else if (dn) Canon.VOL_DOWN else Canon.OTHER
        if (core == setOf("ch") && !mods) return if (up) Canon.CH_UP else if (dn) Canon.CH_DOWN else Canon.OTHER
        if (core == setOf("ch", "next") && !(up || dn) && first("ch") < first("next")) return Canon.CH_UP
        if (core == setOf("ch", "prev") && !(up || dn) && first("ch") < first("prev")) return Canon.CH_DOWN
        if (core == setOf("temp") && !mods) return if (up) Canon.TEMP_UP else if (dn) Canon.TEMP_DOWN else Canon.OTHER
        if (core == setOf("bright") && !mods) return if (up) Canon.BRIGHT_UP else if (dn) Canon.BRIGHT_DOWN else Canon.OTHER
        if (core == setOf("input") || core == setOf("input", "ok")) return Canon.INPUT
        if (core == setOf("fan") && !mods) return if (hasDevice) Canon.OTHER else Canon.FAN_SPEED
        if (core == setOf("dim") && !mods && (up || dn)) return if (up) Canon.BRIGHT_UP else Canon.BRIGHT_DOWN
        if (core.isNotEmpty() && (TRANSPORT + "back").containsAll(core) && !mods && core.any { it in TRANSPORT }) {
            val fwd = core.any { it == "ff" || it == "next" } || up
            val bwd = core.any { it == "rew" || it == "prev" || it == "back" } || dn
            if (fwd == bwd) return Canon.OTHER
            if ("search" in core || setOf("ff", "rew").containsAll(core)) return if (fwd) Canon.FFWD else Canon.REWIND
            return if (fwd) Canon.NEXT else Canon.PREV
        }
        val devOk = toks.filter { it in DEVICE }.all { it == "tv" || it == "remote" }
        if (up || dn) {
            if (sym || (core - "menu").isNotEmpty() || (hasDevice && !devOk) || mods) return Canon.OTHER
            return if (up) Canon.UP else Canon.DOWN
        }
        if ((core == setOf("left") || core == setOf("right") || core == setOf("left", "menu") || core == setOf("right", "menu")) && !mods)
            return if (hasDevice && !devOk) Canon.OTHER else if ("left" in core) Canon.LEFT else Canon.RIGHT
        if ((core == setOf("play", "pause") || core == setOf("playpause")) && !mods) return Canon.PLAY_PAUSE
        if (core == setOf("sub") || core == setOf("subtitle") || core == setOf("sub", "subtitle")) return Canon.SUBTITLE
        if (core == setOf("home", "menu") && !mods) return Canon.HOME
        if (core == setOf("menu", "settings") && !mods) return Canon.SETTINGS
        if (core == setOf("warmer") && !mods) return Canon.TEMP_UP
        if (core == setOf("cooler") && !mods) return Canon.TEMP_DOWN
        if (core == setOf("dim") && !mods) return Canon.BRIGHT_DOWN
        val single = mapOf("ok" to "OK", "menu" to "MENU", "back" to "BACK", "home" to "HOME", "info" to "INFO", "guide" to "GUIDE",
            "play" to "PLAY", "pause" to "PAUSE", "stop" to "STOP", "next" to "NEXT", "prev" to "PREV", "ff" to "FFWD",
            "rew" to "REWIND", "rec" to "RECORD", "eject" to "EJECT", "mode" to "MODE", "swing" to "SWING", "timer" to "TIMER",
            "settings" to "SETTINGS", "red" to "RED", "green" to "GREEN", "yellow" to "YELLOW", "blue" to "BLUE",
            "repeat" to "REPEAT", "text" to "TEXT", "zoom" to "ZOOM")
        if (core.size == 1) {
            val k = core.first()
            val v = single[k]
            if (v != null) {
                if (hasDevice && k in setOf("mode", "swing", "zoom") ||
                    (hasDevice && k == "settings" && toks.filter { it in DEVICE }.any { it != "tv" })) return Canon.OTHER
                return c(v)
            }
        }
        return Canon.OTHER
    }

    /** Per-remote pass (mirrors canon.classify_remote): lone A/B/C/D or R/G/Y/B letters become colour keys. */
    fun ofRemote(names: List<String>): List<Canon> {
        val out = names.map { of(it) }.toMutableList()
        val lone = HashMap<String, Int>()
        names.forEachIndexed { i, n -> val t = n.trim(); if (t.length == 1 && t[0].isLetter()) lone[t.lowercase()] = i }
        val cols = listOf(Canon.RED, Canon.GREEN, Canon.YELLOW, Canon.BLUE)
        for (keys in listOf(listOf("a", "b", "c", "d"), listOf("r", "g", "y", "b"))) {
            if (keys.count { it in lone } >= 3) {
                keys.forEachIndexed { j, k -> lone[k]?.let { if (out[it] == Canon.OTHER) out[it] = cols[j] } }
                break
            }
        }
        return out
    }
}
