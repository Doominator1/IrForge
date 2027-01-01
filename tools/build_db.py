#!/usr/bin/env python3
"""Compile Flipper-IRDB into a compact binary asset (irdb.bin) for the Android app.

Format (little endian):
  magic 'TQDB' u32 version
  u32 nStrings  { u16 len, utf8 }
  u32 nCats     { u32 nameStr, u32 remoteCount }
  u32 nRemotes  { u32 name, u32 brand, u16 cat, u8 source, u32 path, u32 firstBtn, u16 nBtn }
  u32 nButtons  { u32 name, u8 canon, u32 sigOff }
  u32 blobLen   blob: signal records
     parsed: u8 0, u8 proto, u32 addr, u32 cmd
     raw:    u8 1, varint freq, varint duty*1000, varint n, n x varint(us)
"""
import os, re, sys, struct, hashlib, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import canon

ROOT = sys.argv[1]
OUT = sys.argv[2]

PROTOS = ["NEC", "NECext", "NEC42", "NEC42ext", "Samsung32", "RC5", "RC5X", "RC6",
          "SIRC", "SIRC15", "SIRC20", "Kaseikyo", "RCA", "Pioneer"]
PROTO_IDX = {p.lower(): i for i, p in enumerate(PROTOS)}

# ---------- canonical button classes (index must match Kotlin Canon enum) ----------
CANON = ["OTHER", "POWER", "POWER_ON", "POWER_OFF", "VOL_UP", "VOL_DOWN", "MUTE", "CH_UP", "CH_DOWN",
         "UP", "DOWN", "LEFT", "RIGHT", "OK", "MENU", "BACK", "HOME", "INPUT", "PLAY", "PAUSE",
         "STOP", "NEXT", "PREV", "FFWD", "REWIND", "RECORD", "INFO", "GUIDE", "EJECT",
         "TEMP_UP", "TEMP_DOWN", "MODE", "FAN_SPEED", "SWING", "TIMER", "BRIGHT_UP", "BRIGHT_DOWN",
         "D0", "D1", "D2", "D3", "D4", "D5", "D6", "D7", "D8", "D9", "PLAY_PAUSE", "SUBTITLE", "SETTINGS",
         "RED", "GREEN", "YELLOW", "BLUE", "REPEAT", "TEXT", "ZOOM"]
CI = {c: i for i, c in enumerate(CANON)}

def norm(s):
    return re.sub(r'[^a-z0-9+\-<>|/]', '', s.lower().replace('_', '').replace(' ', ''))

CANON_RULES = [
    ("POWER_ON", r'^(power|pwr)?on$|^poweron|^pon$|^on$|^turnon'),
    ("POWER_OFF", r'^(power|pwr)?off$|^poweroff|^poff$|^off$|^turnoff'),
    ("POWER", r'^(power|pwr|standby|stby|onoff|on/off|power/standby|standby/on|pwr/stby|powertoggle|power\d?|pwrtoggle|togglepower|sleepwake|onstandby)$'),
    ("VOL_UP", r'^(vol(ume)?(\+|up|plus|u)|v\+|volup\d*)$'),
    ("VOL_DOWN", r'^(vol(ume)?(-|down|dn|minus|d)|v-|voldown\d*|voldn)$'),
    ("MUTE", r'^(mute|muting|audiomute|mutetoggle)$'),
    ("CH_UP", r'^(ch(an(nel)?)?(\+|up|plus|next)|ch\+|p\+|prog\+|pageup|pgup|chup|preset\+|page\+)$'),
    ("CH_DOWN", r'^(ch(an(nel)?)?(-|down|dn|minus|prev)|ch-|p-|prog-|pagedown|pgdn|chdown|chdn|preset-|page-)$'),
    ("UP", r'^(up|cursorup|arrowup|navup|dirup|u)$'),
    ("DOWN", r'^(down|dn|dnarrow|cursordown|arrowdown|navdown|dirdown)$'),
    ("LEFT", r'^(left|cursorleft|arrowleft|navleft|dirleft)$'),
    ("RIGHT", r'^(right|cursorright|arrowright|navright|dirright)$'),
    ("OK", r'^(ok|enter|select|sel|confirm|center|cursorenter|ok/enter|enter/ok|ok/select)$'),
    ("MENU", r'^(menu|mainmenu|topmenu|setupmenu)$'),
    ("BACK", r'^(back|return|ret|exit|prev(ious)?menu|esc|cancel)$'),
    ("HOME", r'^(home|smarthub|smart)$'),
    ("INPUT", r'^(input|source|src|av|tvav|avtv|inputselect|tv/av|hdmi\d?|inputsource)$'),
    ("PLAY_PAUSE", r'^(playpause|play/pause|pp)$'),
    ("PLAY", r'^(play)$'),
    ("PAUSE", r'^(pause|still)$'),
    ("STOP", r'^(stop)$'),
    ("NEXT", r'^(next|skip\+|skipnext|skipfwd|nexttrack|track\+|>>\||skip>>|ftrk|trk\+|nextchapter)$'),
    ("PREV", r'^(prev|previous|skip-|skipprev|skipback|prevtrack|track-|skip<<|rtrk|trk-|prevchapter)$'),
    ("FFWD", r'^(ff|ffwd|fastforward|fastfo|fwd|forward|search\+|scan\+|fsrch|fscan|scan>>|search>>|>>)$'),
    ("REWIND", r'^(rew|rewind|rw|fr|rev|reverse|search-|scan-|rsrch|rscan|scan<<|search<<|<<)$'),
    ("RECORD", r'^(rec|record)$'),
    ("INFO", r'^(info|display|disp|osd|status)$'),
    ("GUIDE", r'^(guide|epg)$'),
    ("EJECT", r'^(eject|open|openclose|open/close|tray)$'),
    ("TEMP_UP", r'^(temp(erature)?(\+|up)|tup|warmer|heat\+)$'),
    ("TEMP_DOWN", r'^(temp(erature)?(-|down|dn)|tdown|cooler)$'),
    ("MODE", r'^(mode|func|function)$'),
    ("FAN_SPEED", r'^(speed|fan|fanspeed|speed\+|speed-|wind)$'),
    ("SWING", r'^(swing|osc|oscillat(e|ion)|rotate|rotation|turn)$'),
    ("TIMER", r'^(timer|sleep|sleeptimer|offtimer)$'),
    ("BRIGHT_UP", r'^(bright(ness)?(\+|up)|b\+|dim\+|light\+)$'),
    ("BRIGHT_DOWN", r'^(bright(ness)?(-|down|dn)|b-|dim-|dim|light-)$'),
    ("RED", r'^(red|r)$'), ("GREEN", r'^(green|g)$'), ("YELLOW", r'^(yellow|y)$'), ("BLUE", r'^(blue|b)$'),
    ("REPEAT", r'^(repeat|rpt|again)$'), ("TEXT", r'^(text|teletext|ttx|txt)$'), ("ZOOM", r'^(zoom|zm)$'),
    ("SUBTITLE", r'^(sub(title)?s?|cc|caption)$'),
    ("SETTINGS", r'^(settings|setup|options|option|tools)$'),
    # fuzzy fallbacks for device/zone-prefixed power keys (TV_POWER, Z2_POWER_ON, TV-POWER-OFF-2, Lg_on/off, Power_tcl)
    ("POWER_OFF", r'^(?!.*(save|saving|ful))[a-z0-9:\[\]()\-]*(power|pwr|stby|standby)-?off(?![a-z])'),
    ("POWER_ON", r'^(?!.*(save|saving|ful))[a-z0-9:\[\]()\-]*(power|pwr|stby|standby)-?-?on(?![a-z])'),
    ("POWER", r'^(?!.*(save|saving|mode|level|amp\b|light|led|supply|eco|meter|bass|zoom|focus|ful|pip|sub|zone|z\d))[a-z0-9:\[\]()\-]*(power|pwr|powa)(?!.*(off|on)$)'),
    ("POWER", r'^(tv|lg|vcr|vtr|dvd|sat|stb|cd|av|projector|proj|monitor|main)?-?(on/off|on/stby|onoff|an/?aus|ein/?aus|marche/?arret)$'),
]
CANON_RE = [(CI[c], re.compile(r)) for c, r in CANON_RULES]

STRIP_PRE = re.compile(r'^(tv|cursor|key|btn|button|kp|remote|nav)(?=.)')
STRIP_SUF = re.compile(r'(?<=.)(arrow|key|btn|button|on)$')

def canon_of(name):
    c = _canon(norm(name))
    if c: return c
    n = norm(name)
    for _ in range(2):
        n2 = STRIP_SUF.sub('', STRIP_PRE.sub('', n))
        if n2 == n: break
        n = n2
        c = _canon(n)
        if c: return c
    return 0

def _canon(n):
    m = re.fullmatch(r'(num|digit|key|btn)?(\d)', n)
    if m:
        return CI["D" + m.group(2)]
    for ci, rx in CANON_RE:
        if rx.search(n):
            return ci
    return 0

# ---------- categories ----------
FOLDER_CAT = {
    "ACs": "Air Conditioners", "Air_Purifiers": "Air Purifiers", "Audio_and_Video_Receivers": "AV Receivers",
    "Bidet": "Bidets", "Blu-Ray": "Blu-ray / DVD", "DVD_Players": "Blu-ray / DVD", "CCTV": "CCTV",
    "CD_Players": "CD / MiniDisc", "MiniDisc": "CD / MiniDisc", "Cable_Boxes": "Set-top / Cable / Sat",
    "DVB-T": "Set-top / Cable / Sat", "TV_Tuner": "Set-top / Cable / Sat", "Cameras": "Cameras",
    "Car_Multimedia": "Car Audio / Head Units", "Head_Units": "Car Audio / Head Units", "Clocks": "Clocks",
    "Computers": "Computers", "Consoles": "Consoles", "Converters": "Converters / Switches",
    "KVM": "Converters / Switches", "KVMs": "Converters / Switches", "Digital_Signs": "Digital Signs",
    "Dust_Collectors": "Miscellaneous", "Handicap_Ceiling_Lifts": "Miscellaneous", "SuperSonic": "Miscellaneous",
    "Window_cleaners": "Miscellaneous", "Miscellaneous": "Miscellaneous",
    "Fans": "Fans", "Fireplaces": "Fireplaces", "Heaters": "Heaters", "Humidifiers": "Humidifiers",
    "LED_Lighting": "LED / Lighting", "Laserdisc": "VCR / Laserdisc", "VCR": "VCR / Laserdisc",
    "Monitors": "Monitors", "Multimedia": "Media Players / Streaming", "Streaming_Devices": "Media Players / Streaming",
    "Picture_Frames": "Picture Frames", "Projectors": "Projectors", "SoundBars": "Soundbars",
    "Speakers": "Speakers / Amps", "TVs": "TVs", "Touchscreen_Displays": "Displays / Whiteboards",
    "Whiteboards": "Displays / Whiteboards", "Toys": "Toys", "Universal_TV_Remotes": "TVs",
    "Vacuum_Cleaners": "Vacuum Cleaners", "Videoconferencing": "Videoconferencing",
}

# keyword inference for _Converted_ (brand/model only). Order matters.
KW = [
    ("Air Conditioners", r'\b(ac|a/c|aircon|air ?con(ditioner)?|klima|split|hvac|inverter)\b'),
    ("Projectors", r'\b(proj(ector)?|beamer|lcd ?proj|dlp)\b'),
    ("Soundbars", r'\b(sound ?bar|soundbar|sb\d)'),
    ("AV Receivers", r'\b(avr|receiver|rcvr|av ?amp|tuner|surround|home ?theat(er|re)|hts|htib)\b'),
    ("Speakers / Amps", r'\b(amp|amplifier|preamp|pre-?amp|integrated|speaker|subwoofer|stereo|hifi|hi-fi)\b'),
    ("Blu-ray / DVD", r'\b(dvd|bd|blu-?ray|bluray|bdp|dvdr|dvd-?r)\b'),
    ("VCR / Laserdisc", r'\b(vcr|vhs|video ?recorder|laser ?disc|ld)\b'),
    ("CD / MiniDisc", r'\b(cd|cdp|minidisc|md|cassette|tape|deck)\b'),
    ("Set-top / Cable / Sat", r'\b(sat(ellite)?|stb|set ?top|cable|dvb|freeview|decoder|iptv|pvr|dvr|receiver box|tivo)\b'),
    ("Media Players / Streaming", r'\b(media ?player|streamer|android ?box|tv ?box|roku|apple ?tv|fire ?tv|kodi|htpc)\b'),
    ("Fans", r'\b(fan|ventilator)\b'),
    ("LED / Lighting", r'\b(led|light|lamp|rgb|strip|bulb)\b'),
    ("Cameras", r'\b(cam(era)?|camcorder)\b'),
    ("Heaters", r'\b(heater|heat)\b'),
    ("Monitors", r'\b(monitor)\b'),
    ("TVs", r'\b(tv|television|lcd|led ?tv|plasma|crt|hdtv)\b'),
]
KW = [
    ("Projectors", r'\\b(proj\\w*|beamer)'),
    ("Projectors", r'\b(vpl|plv|lp-?\w|emp-?\d|xg-?\w|pt-?[a-z]{1,2}\d|tw-?\d)'),
    ("AV Receivers", r'\b(str-?|avr-?|rx-?v|dsp-?a|ta-?|av-?\d|htr|vsx|sr\d|tx-?sr|tx-?nr)\w*'),
    ("Blu-ray / DVD", r'\b(dvp|bdp|dmr|dvd\w*|bd-?\w|rdr|hdd ?rec|dv-?\d|dvr-?\d)'),
    ("VCR / Laserdisc", r'\b(slv|hr-?[a-z]|nv-?[a-z]|vtr|ev[sos]-?\d|ag-?\d|hi-?8|vt-|video|cld)'),
    ("CD / MiniDisc", r'\b(cdp|cd-?\w|mds|md-?\d|tc-|rcd|dcd)'),
    ("TVs", r'\b(kdl|kd-|kv-|lc-?\d|ue\d|un\d|le\d|ln\d|tx-?\d|th-?\d|pdp|lcd|led|plasma|crt|\w*tv\w*)'),
    ("Set-top / Cable / Sat", r'\b(boks|box|dvb\w*|digital cable|explorer|hd ?box|skymaster|edision|telesystem)'),
    ("Speakers / Amps", r'\b(sub\d+|sound ?dock|ra-|ax-|pma|ma\d|a-?\d{3}|sa-?\w|su-?\w)'),
] + KW
KW_RE = [(c, re.compile(r, re.I)) for c, r in KW]

def infer_by_buttons(canons, names):
    s = set(canons)
    lname = " ".join(n.lower() for n in names)
    if CI["TEMP_UP"] in s or CI["TEMP_DOWN"] in s or re.search(r'\b(cool|heat|dry|temp)', lname):
        return "Air Conditioners"
    if CI["EJECT"] in s and (CI["PLAY"] in s or CI["STOP"] in s):
        return "Blu-ray / DVD"
    if CI["CH_UP"] in s and CI["VOL_UP"] in s and CI["INPUT"] in s:
        return "TVs"
    if CI["SWING"] in s and CI["FAN_SPEED"] in s:
        return "Fans"
    if CI["PLAY"] in s and CI["STOP"] in s and (CI["NEXT"] in s or CI["FFWD"] in s):
        return "Media / Audio (guessed)"
    if CI["CH_UP"] in s and CI["VOL_UP"] in s:
        return "TV / STB (guessed)"
    return None

# ---------- parsing ----------
def parse_ir(path):
    sigs, cur = [], {}
    try:
        txt = open(path, encoding='utf-8', errors='replace').read()
    except Exception:
        return sigs
    def flush():
        if 'name' in cur and 'type' in cur:
            sigs.append(dict(cur))
        cur.clear()
    for line in txt.splitlines():
        line = line.strip()
        if not line or line.startswith('#'):
            if line.startswith('#'):
                flush()
            continue
        if ':' not in line:
            continue
        k, v = line.split(':', 1)
        k = k.strip().lower(); v = v.strip()
        if k == 'name' and 'name' in cur:
            flush()
        if k in ('name', 'type', 'protocol', 'address', 'command', 'frequency', 'duty_cycle', 'data'):
            cur[k] = v
    flush()
    return sigs

def hex4(s):
    b = bytes(int(x, 16) for x in s.split()[:4])
    b = b + b'\0' * (4 - len(b))
    return struct.unpack('<I', b)[0]

def varint(n, out):
    n = int(n)
    if n < 0: n = 0
    while True:
        b = n & 0x7f; n >>= 7
        if n: out.append(b | 0x80)
        else:
            out.append(b); return

def encode_sig(s):
    t = s['type'].strip().lower()
    if t == 'parsed':
        p = PROTO_IDX.get(s.get('protocol', '').strip().lower())
        if p is None: return None
        try:
            return bytes([0, p]) + struct.pack('<II', hex4(s.get('address', '0')), hex4(s.get('command', '0')))
        except Exception:
            return None
    if t == 'raw':
        try:
            vals = [abs(int(float(x))) for x in s.get('data', '').split()]
        except Exception:
            return None
        if len(vals) < 2: return None
        try: f = int(float(s.get('frequency', '38000')))
        except Exception: f = 38000
        try: d = int(round(float(s.get('duty_cycle', '0.33')) * 1000))
        except Exception: d = 330
        out = bytearray([1]); varint(f, out); varint(d, out); varint(len(vals), out)
        for v in vals: varint(v, out)
        return bytes(out)
    return None

strings, str_idx = [], {}
def S(x):
    if x not in str_idx:
        str_idx[x] = len(strings); strings.append(x)
    return str_idx[x]

blob = bytearray(); sig_off = {}
remotes, buttons = [], []
seen_remote = set()
stats = {}

def pretty(s):
    s = re.sub(r'\.ir$', '', s, flags=re.I).replace('_', ' ')
    return re.sub(r'\s+', ' ', s).strip()

files = []
for dp, dn, fn in os.walk(ROOT):
    dn.sort()
    for f in sorted(fn):
        if f.lower().endswith('.ir'):
            files.append(os.path.join(dp, f))

# main DB first so converted duplicates get dropped in favour of curated entries
files.sort(key=lambda p: (('/_Converted_/' in p), p))

for path in files:
    rel = os.path.relpath(path, ROOT)
    parts = rel.split(os.sep)
    sigs = parse_ir(path)
    enc = []
    for s in sigs:
        e = encode_sig(s)
        if e is not None:
            enc.append((s['name'].strip() or 'Unnamed', e))
    if not enc:
        continue
    key = hashlib.sha1(b'|'.join(e for _, e in sorted(enc, key=lambda x: x[1]))).digest()
    if key in seen_remote:
        stats['dupes'] = stats.get('dupes', 0) + 1
        continue
    seen_remote.add(key)
    names = [n for n, _ in enc]
    canons = canon.classify_remote(names)
    converted = parts[0] == '_Converted_'
    if not converted:
        top = parts[0]
        cat = FOLDER_CAT.get(top, pretty(top))
        brand = pretty(parts[1]) if len(parts) > 2 else "Generic"
        model = pretty(parts[-1])
        if len(parts) > 3:
            model = pretty(' '.join(parts[2:-1])) + ' / ' + model
    else:
        # _Converted_/<fmt>/<letter>/<brand>/[sub/]file.ir  (also oddballs)
        brand = pretty(parts[3]) if len(parts) > 4 else pretty(parts[-2]) if len(parts) > 2 else "Generic"
        model = pretty(' '.join(parts[4:])) if len(parts) > 4 else pretty(parts[-1])
        hay = (brand + ' ' + model).replace('-', ' ')
        cat = None
        for c, rx in KW_RE:
            if rx.search(hay):
                cat = c; break
        cat = cat or infer_by_buttons(canons, names) or "Unsorted (converted)"
    brand = brand.strip() or "Generic"
    brand = brand[:1].upper() + brand[1:]
    first = len(buttons)
    for (n, e), c in zip(enc, canons):
        off = sig_off.get(e)
        if off is None:
            off = len(blob); sig_off[e] = off; blob += e
        buttons.append((S(n), c, off))
    remotes.append([S(model), S(brand), cat, 1 if converted else 0, S(rel), first, len(enc)])
    stats[cat] = stats.get(cat, 0) + 1

assert CANON == canon.CANON
cats = sorted({r[2] for r in remotes}, key=lambda c: (c.startswith('Unsorted'), c.lower()))
cat_i = {c: i for i, c in enumerate(cats)}
cat_count = {c: 0 for c in cats}
for r in remotes:
    cat_count[r[2]] += 1
    r[2] = cat_i[r[2]]
# sort remotes: category, brand, model (case-insensitive) for fast grouped browsing
remotes.sort(key=lambda r: (r[2], strings[r[1]].lower(), strings[r[0]].lower()))

cat_str = [S(c) for c in cats]
with open(OUT, 'wb') as o:
    o.write(b'TQDB'); o.write(struct.pack('<I', 1))
    o.write(struct.pack('<I', len(strings)))
    for s in strings:
        b = s.encode('utf-8')[:65535]; o.write(struct.pack('<H', len(b))); o.write(b)
    o.write(struct.pack('<I', len(cats)))
    for c in cats:
        o.write(struct.pack('<II', str_idx[c], cat_count[c]))
    o.write(struct.pack('<I', len(remotes)))
    for r in remotes:
        o.write(struct.pack('<IIHBIIH', r[0], r[1], r[2], r[3], r[4], r[5], min(r[6], 65535)))
    o.write(struct.pack('<I', len(buttons)))
    for b in buttons:
        o.write(struct.pack('<IBI', b[0], b[1], b[2]))
    o.write(struct.pack('<I', len(blob))); o.write(blob)
print(json.dumps(stats, indent=1)); print(len(remotes), 'remotes', len(buttons), 'buttons', len(blob), 'blob', len(strings), 'strings')
print('canon coverage', sum(1 for b in buttons if b[1])/len(buttons))
