"""Token-based button-name classifier. Source of truth; CanonMatcher.kt is a line-by-line port that is
parity-tested against every name in the IRDB.

Pipeline: normalise symbols/compounds -> split into words (camelCase, separators, glued known words) ->
map spellings to meanings -> apply strict combination rules. Any word we don't understand makes the
result OTHER (no guessing), except power keys which tolerate device names (AV_POWER, VDP_POWER)."""
import re

CANON = ["OTHER", "POWER", "POWER_ON", "POWER_OFF", "VOL_UP", "VOL_DOWN", "MUTE", "CH_UP", "CH_DOWN",
         "UP", "DOWN", "LEFT", "RIGHT", "OK", "MENU", "BACK", "HOME", "INPUT", "PLAY", "PAUSE",
         "STOP", "NEXT", "PREV", "FFWD", "REWIND", "RECORD", "INFO", "GUIDE", "EJECT",
         "TEMP_UP", "TEMP_DOWN", "MODE", "FAN_SPEED", "SWING", "TIMER", "BRIGHT_UP", "BRIGHT_DOWN",
         "D0", "D1", "D2", "D3", "D4", "D5", "D6", "D7", "D8", "D9", "PLAY_PAUSE", "SUBTITLE", "SETTINGS",
         "RED", "GREEN", "YELLOW", "BLUE", "REPEAT", "TEXT", "ZOOM"]
CI = {c: i for i, c in enumerate(CANON)}

WORDS = {}
def _w(meaning, *sp):
    for s in sp: WORDS[s] = meaning
_w("power", "power", "pwr", "powa", "standby", "stby", "stndby")
_w("on", "on", "ein")
_w("off", "off", "aus")
_w("onoff", "onoff", "onstby", "anaus", "einaus")
_w("vol", "vol", "volume", "vl", "vlm")
_w("ch", "ch", "chan", "channel", "chn", "prog", "program", "page", "pg", "preset", "pset", "station", "sta",
   "tune", "tuning")
_w("track", "track", "trk", "chapter", "chap")
_w("up", "up", "upp", "inc", "increase", "raise")
_w("down", "down", "dn", "dwn", "dwm", "dow", "dwon", "donw", "dec", "decrease", "lower")
_w("plus", "plus"); _w("minus", "minus")
_w("mute", "mute", "muting")
_w("left", "left", "lft"); _w("right", "right", "rgt", "rght", "rigth")
_w("ok", "ok", "okay", "enter", "ent", "select", "sel", "confirm", "center", "centre")
_w("menu", "menu", "mnu")
_w("back", "back", "return", "ret", "exit", "esc", "cancel", "rtn")
_w("home", "home", "smarthub", "smart", "hub")
_w("input", "input", "source", "src", "inp", "av", "inputselect", "tvav", "avtv", "tvvideo", "hdmi")
_w("info", "info", "information", "display", "disp", "osd", "status")
_w("guide", "guide", "epg")
_w("play", "play"); _w("pause", "pause", "still"); _w("playpause", "playpause", "pp")
_w("stop", "stop"); _w("next", "next", "nxt"); _w("prev", "prev", "previous", "prv")
_w("ff", "ff", "ffwd", "fwd", "forward", "fastforward", "fastfwd", "fo")
_w("rew", "rew", "rewind", "rw", "rev", "reverse", "backward", "fr")
_w("skip", "skip"); _w("search", "search", "srch", "scan")
_w("rec", "rec", "record", "recording")
_w("eject", "eject", "openclose", "tray", "open", "close")
_w("temp", "temp", "temperature", "heat")
_w("warmer", "warmer"); _w("cooler", "cooler")
_w("mode", "mode", "func", "function")
_w("fan", "fan", "speed", "fanspeed", "wind")
_w("swing", "swing", "turn", "osc", "oscillate", "oscillation", "oscillating", "rotate", "rotation")
_w("timer", "timer", "sleep", "sleeptimer", "offtimer")
_w("bright", "bright", "brightness", "bri", "brt", "light")
_w("dim", "dim")
_w("subtitle", "subtitle", "subtitles", "subt", "subs", "cc", "caption", "captions")
_w("sub", "sub")
_w("settings", "settings", "setting", "setup", "options", "option", "opt", "tools")
_w("red", "red"); _w("green", "green"); _w("yellow", "yellow"); _w("blue", "blue")
_w("repeat", "repeat", "rpt", "again")
_w("text", "text", "teletext", "ttx", "txt")
_w("zoom", "zoom")

DEVICE = {"tv", "stb", "dvd", "vcr", "vtr", "cd", "sat", "cbl", "cable", "aux", "tuner", "sirius", "ld", "md",
          "tape", "bd", "bluray", "main", "system", "remote", "box", "receiver", "projector", "proj", "monitor",
          "whole", "unit", "zone", "raw", "alt", "all", "audio", "top", "popup", "pop", "disc", "the"}
NAV = {"cursor", "curser", "cur", "nav", "arrow", "dir", "direction"}
KEYWORD = {"key", "btn", "button", "kp", "num", "digit", "number", "no", "nr", "assert", "toggle", "tog", "fast"}
CONTEXT = DEVICE | NAV | KEYWORD
LETTERS = {"c": "nav", "f": "fwd", "r": "bwd", "p": "ch", "v": "v", "a": "deck", "b": "deck", "u": "u", "d": "d", "t": "t"}
POWER_DENY = {"save", "saving", "mode", "level", "light", "led", "supply", "eco", "meter", "bass", "zoom", "focus",
              "ful", "pip", "picture", "pic", "fan", "sub", "lamp", "management", "manage", "setting", "settings",
              "saver", "auto", "outlet", "indicator"}
POWER_EXTRA = {"input", "rec", "timer", "mute", "info", "ok", "play", "search", "skip", "fan", "red", "green", "blue", "yellow"}
TRANSPORT = {"skip", "track", "search", "ff", "rew", "next", "prev"}

SYMBOLS = [(">>|", " next "), ("|<<", " prev "), (">||", " playpause "), ("||", " pause "), ("[]", " stop "),
           (">>", " ff "), ("<<", " rew "), (">", " play "), ("<", " "), ("^", " up "), ("+", " plus ")]
COMPOUND = [(r'on\s*/\s*off|on[_\- ]off|off[_\- .]on|off\s*/\s*on', ' onoff '), (r'on\s*/\s*stby', ' onstby '),
            (r'(?<![a-z])an[\s_/\-]*aus', ' anaus '), (r'ein[\s_/\-]*aus', ' einaus '), (r'prev[\s_\-]*menu', ' back '), (r'play\s*/\s*pause', ' playpause '),
            (r'open\s*/\s*close', ' openclose '), (r'tv\s*/\s*av', ' tvav '), (r'av\s*/\s*tv', ' avtv '),
            (r'tv\s*/\s*video', ' tvvideo '), (r'stand[\s_\-]*by', ' standby '), (r'set[\s_\-]*up', ' setup '),
            (r'sub[\s_\-]*titles?', ' subtitle '), (r'turn[\s_\-]*(?=on|off)', ' '), (r'smart[\s_\-]*hub', ' smarthub '), (r'top[\s_\-]*menu', ' menu '),
            (r'(?<![a-z])z(one)?[\s_\-]*\d(?!\d)', ' zone '), (r'(?<![a-z])mz(?![a-z])', ' zone '),
            (r'(?<![a-z])(num|digit|key|btn|no)(\d)', r'\1 \2'), (r'(hdmi|input)[\s_\-]*\d+', r' \1 ')]

def tokens(name):
    s = re.sub(r'([a-z])([A-Z][a-z])', r'\1 \2', name.strip()).lower()
    for a, b in COMPOUND: s = re.sub(a, b, s)
    s = re.sub(r'-(?=[\s_)\]\'"]*$)', ' minus ', s)
    for a, b in SYMBOLS: s = s.replace(a, b)
    out = []
    for t in re.split(r'[^a-z0-9]+', s):
        if not t: continue
        if t in WORDS or t in CONTEXT or t in LETTERS or t.isdigit():
            out.append(t); continue
        split = None
        m = re.fullmatch(r'([a-z]{2,})(\d+)', t)
        if m and (m.group(1) in WORDS or m.group(1) in CONTEXT):
            split = [m.group(1), m.group(2)]
        if not split and len(t) > 3 and t[-1] in "ud" and t[:-1] in ("vol", "ch"):
            split = [t[:-1], t[-1]]                       # VOLu, VOLD
        for i in range(2, len(t) - 1):
            if split: break
            a, b = t[:i], t[i:]
            if (a in WORDS or a in CONTEXT) and (b in WORDS or b in KEYWORD or b in NAV) and not (a in CONTEXT and b in CONTEXT):
                split = [a, b]
        if split is None and len(t) > 2 and t[0] in "fr" and t[1:] in ("scan", "srch", "skip", "trk"):
            split = [t[0], t[1:]]
        out += split or [t]
    return out

def classify(name):
    toks = tokens(name)
    if not toks: return 0
    if toks == ["u"]: return CI["UP"]
    if toks in (["p", "p"],): return CI["PLAY_PAUSE"]
    if toks == ["c", "c"]: return CI["SUBTITLE"]
    if toks in (["f", "f"], ["f", "ff"]): return CI["FFWD"]
    if toks == ["f", "r"]: return CI["REWIND"]
    colour = [t for t in toks if t in ("r", "g", "y", "b")]
    if len(colour) == 1 and all(t in ("tv", "key", "btn", "button") or t == colour[0] for t in toks) and len(toks) > 1:
        return CI[{"r": "RED", "g": "GREEN", "y": "YELLOW", "b": "BLUE"}[colour[0]]]
    if toks == ["v", "plus"]: return CI["VOL_UP"]
    if toks == ["v", "minus"]: return CI["VOL_DOWN"]

    words = [WORDS[t] for t in toks if t in WORDS]
    letters = [LETTERS[t] for t in toks if t in LETTERS]
    digits = [t for t in toks if t.isdigit()]
    unknown = [t for t in toks if t not in WORDS and t not in CONTEXT and t not in LETTERS and not t.isdigit()]
    has_device = any(t in DEVICE for t in toks)
    S = set(words)

    # power (tolerates device names / codes / zone numbers)
    PW = {"power", "on", "off", "onoff"}
    extras = S - PW
    if "power" in S and extras <= POWER_EXTRA and len(extras) + len(unknown) <= 2 and not (S & {"up", "down", "plus", "minus"}) \
            and not any(u in POWER_DENY for u in unknown) and not ("fan" in extras and (S & {"on", "off"})):
        S = S & PW
        if "onoff" in S or ("on" in S and "off" in S): return CI["POWER"]
        if "off" in S: return CI["POWER_OFF"]
        if "on" in S: return CI["POWER_ON"]
        return CI["POWER"]
    if S == {"onoff"} and not letters and not digits and len(unknown) <= 1: return CI["POWER"]   # Lg_on/off
    if S & PW and S <= PW and not letters:
        if "power" not in S and (unknown or digits): return 0
        if unknown and (len(unknown) > 2 or any(u in POWER_DENY for u in unknown)): return 0
        if "onoff" in S or ("on" in S and "off" in S): return CI["POWER"]
        if "off" in S: return CI["POWER_OFF"]
        if "on" in S: return CI["POWER_ON"]
        return CI["POWER"]
    if unknown: return 0

    if digits:
        if len(digits) == 1 and len(digits[0]) == 1 and not S and not letters and all(t in KEYWORD or t == "tv" or t.isdigit() for t in toks):
            return CI["D" + digits[0]]
        return 0

    if "u" in letters or "d" in letters:                 # Vol_u / VOLD / CH_d
        if S & {"vol", "ch", "temp"} and not (S & {"up", "down", "plus", "minus"}) and not ("u" in letters and "d" in letters):
            S.add("up" if "u" in letters else "down")
        else: return 0
    if "t" in letters:                                   # T_UP / t_down (AC)
        if S and S <= {"up", "down"}: S.add("temp")
        else: return 0
    if "v" in letters:
        if S & {"vol", "ch"}: S.add("down")
        else: return 0
    if "ch" in letters:
        if S and S <= {"plus", "minus", "up", "down"}: S.add("ch")
        else: return 0
    if "nav" in letters and not (S and S <= {"up", "down", "left", "right", "ok"}): return 0
    if ("fwd" in letters or "bwd" in letters) and S <= {"ff", "rew"} and S:
        letters = [l for l in letters if l not in ("fwd", "bwd")]
    if "fwd" in letters or "bwd" in letters:
        if not (S & {"skip", "track", "search"}) or ("fwd" in letters and "bwd" in letters): return 0
        S.add("next" if "fwd" in letters else "prev")
    if "deck" in letters and not (S & (TRANSPORT | {"play", "pause", "stop", "rec", "repeat"})): return 0
    if not S: return 0

    sym = bool(S & {"plus", "minus"})
    up = bool(S & {"up", "plus"}); dn = bool(S & {"down", "minus"})
    if up and dn: return 0
    core = S - {"up", "down", "plus", "minus", "on", "off", "onoff"}
    mods = bool(S & {"on", "off", "onoff"})

    def first(meaning):
        return next(i for i, t in enumerate(toks) if WORDS.get(t) == meaning)

    if core == {"mute"}: return CI["MUTE"]
    if core == {"vol"} and not mods: return CI["VOL_UP"] if up else CI["VOL_DOWN"] if dn else 0
    if core == {"ch"} and not mods: return CI["CH_UP"] if up else CI["CH_DOWN"] if dn else 0
    if core == {"ch", "next"} and not (up or dn) and first("ch") < first("next"): return CI["CH_UP"]
    if core == {"ch", "prev"} and not (up or dn) and first("ch") < first("prev"): return CI["CH_DOWN"]
    if core == {"temp"} and not mods: return CI["TEMP_UP"] if up else CI["TEMP_DOWN"] if dn else 0
    if core == {"bright"} and not mods: return CI["BRIGHT_UP"] if up else CI["BRIGHT_DOWN"] if dn else 0
    if core in ({"input"}, {"input", "ok"}): return CI["INPUT"]
    if core == {"fan"} and not mods: return 0 if has_device else CI["FAN_SPEED"]
    if core == {"dim"} and not mods and (up or dn): return CI["BRIGHT_UP"] if up else CI["BRIGHT_DOWN"]
    if core and core <= TRANSPORT | {"back"} and not mods and (core & TRANSPORT):
        fwd = bool(core & {"ff", "next"}) or up
        bwd = bool(core & {"rew", "prev", "back"}) or dn
        if fwd == bwd: return 0
        if "search" in core or core <= {"ff", "rew"}: return CI["FFWD"] if fwd else CI["REWIND"]
        return CI["NEXT"] if fwd else CI["PREV"]
    if up or dn:
        dev_ok = all(t in ("tv", "remote") for t in toks if t in DEVICE)
        if sym or (core - {"menu"}) or (has_device and not dev_ok) or mods: return 0
        return CI["UP"] if up else CI["DOWN"]
    if core in ({"left"}, {"right"}, {"left", "menu"}, {"right", "menu"}) and not mods:
        return 0 if has_device and not all(t in ("tv", "remote") for t in toks if t in DEVICE) else CI["LEFT" if "left" in core else "RIGHT"]
    if core in ({"play", "pause"}, {"playpause"}) and not mods: return CI["PLAY_PAUSE"]
    if core in ({"sub"}, {"subtitle"}, {"sub", "subtitle"}): return CI["SUBTITLE"]
    if core == {"home", "menu"} and not mods: return CI["HOME"]
    if core == {"menu", "settings"} and not mods: return CI["SETTINGS"]
    if core == {"fan"} and not mods: return 0 if has_device else CI["FAN_SPEED"]
    if core == {"warmer"} and not mods: return CI["TEMP_UP"]
    if core == {"cooler"} and not mods: return CI["TEMP_DOWN"]
    if core == {"dim"} and not mods: return CI["BRIGHT_DOWN"]
    single = {"ok": "OK", "menu": "MENU", "back": "BACK", "home": "HOME", "info": "INFO", "guide": "GUIDE",
              "play": "PLAY", "pause": "PAUSE", "stop": "STOP", "next": "NEXT", "prev": "PREV", "ff": "FFWD",
              "rew": "REWIND", "rec": "RECORD", "eject": "EJECT", "mode": "MODE", "swing": "SWING", "timer": "TIMER",
              "settings": "SETTINGS", "red": "RED", "green": "GREEN", "yellow": "YELLOW", "blue": "BLUE",
              "repeat": "REPEAT", "text": "TEXT", "zoom": "ZOOM"}
    if len(core) == 1:
        k = next(iter(core))
        if k in single:
            if has_device and k in ("mode", "swing", "zoom") or (has_device and k == "settings" and any(t not in ("tv",) for t in toks if t in DEVICE)):
                return 0
            return CI[single[k]]
    return 0


def classify_remote(names):
    """Per-remote pass: lone letters are colour keys only when the remote has a full set of them.
    Samsung style A/B/C/D = red/green/yellow/blue; R/G/Y/B = red/green/yellow/blue."""
    out = [classify(n) for n in names]
    lone = {n.strip().lower(): i for i, n in enumerate(names) if len(n.strip()) == 1 and n.strip().isalpha()}
    for keys, cols in ((("a", "b", "c", "d"), ("RED", "GREEN", "YELLOW", "BLUE")), (("r", "g", "y", "b"), ("RED", "GREEN", "YELLOW", "BLUE"))):
        if sum(k in lone for k in keys) >= 3:
            for k, c in zip(keys, cols):
                if k in lone and out[lone[k]] == 0: out[lone[k]] = CI[c]
            break
    return out
