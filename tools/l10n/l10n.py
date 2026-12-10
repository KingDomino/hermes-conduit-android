#!/usr/bin/env python3
"""Port of the iOS String Catalogs' translations to the Android app.

  l10n.py wrap  --ios <hermes-conduit checkout>   one-off codemod: wraps UI strings in tr()/trf()
  l10n.py gen   --ios <hermes-conduit checkout>   (re)generates res/values*/l10n_strings.xml,
                                                  the locale list and docs/superpowers/L10N.md

iOS keys are the English strings; so are ours. `gen` finds every string literal
in the app that equals (after %@/%lld -> %s) an iOS catalog key and copies the
iOS translations for the 13 other shipped languages. Nothing is machine
translated: a string iOS doesn't have stays English.
"""
import argparse, glob, hashlib, os, re, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ktlex, catalog

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
SRC = os.path.join(ROOT, 'app/src/main/java/app/conduit/android')
RES = os.path.join(ROOT, 'app/src/main/res')
FOLDER = {'de': 'values-de', 'es': 'values-es', 'fr': 'values-fr', 'id': 'values-in', 'it': 'values-it',
          'ja': 'values-ja', 'ko': 'values-ko', 'pl': 'values-pl', 'pt-BR': 'values-pt-rBR',
          'ru': 'values-ru', 'tr': 'values-tr', 'zh-Hans': 'values-b+zh+Hans', 'zh-Hant': 'values-b+zh+Hant'}

def res_name(pattern):
    return 'l_' + hashlib.sha1(pattern.encode('utf-8')).hexdigest()[:12]

def pattern_of(lit):
    out = []
    for kind, v in lit.parts:
        if kind == 't':
            if '%' in v.replace('%s', ''): return None      # %s: an already-wrapped trf pattern
            out.append(v)
        else: out.append('%s')
    p = ''.join(out)
    if p == '%s' or not re.search(r'[^\W\d_]', p.replace('%s', '')): return None
    if re.fullmatch(r'[a-z0-9_.\-/]+', p): return None         # identifier-like: default, text, on...
    if p != p.strip() or '\n' in p: return None
    return p

def kt_files(sub=''):
    return sorted(glob.glob(os.path.join(SRC, sub, '**/*.kt'), recursive=True))

# ---------------------------------------------------------------- wrap
NOT_DISPLAY_PRE = re.compile(
    r'(?:\b(?:Log\.\w|header|addHeader|getString|putString|putExtra|getStringExtra|startsWith|endsWith|contains|equals|testTag|'
    r'removePrefix|removeSuffix|split|Regex|toRegex|replace|getBoolean|getInt|Uri\.parse|parse|SimpleDateFormat|'
    r'ofPattern|format|requireNotNull|require|check|error|IllegalArgumentException|IllegalStateException)\(\s*$)'
    r'|(?:\b(?:id|key|route|tag|type|kind|mode|name|value|url|path|uri|action|scheme|host|prefKey|testTag|'
    r'contentType|mime|channel|channelId|group|const val \w+)\s*(?::[^=]+)?=\s*$)'
    r'|(?:@\w+\(\s*$)|(?:==\s*$)|(?:!=\s*$)|(?:\bin\s*$)|(?:\bconst\s+val\s+\w+(?:\s*:\s*\w+)?\s*=\s*$)')
DECL = re.compile(r'^(?P<ind> {0,4})(?:(?:private|internal|public|protected|override|const|lateinit|inline|tailrec|suspend|operator|infix|abstract|open|data|sealed|enum|companion|annotation|@\w+(?:\([^)]*\))?)\s+)*(?P<kw>fun|val|var|class|object|interface)\b')

def stale_scope(src, pos):
    """True when [pos] sits in a property initializer that runs once (top level or class member)."""
    lines = src[:pos].split('\n')
    allines = src.split('\n')
    col0 = None; col4 = None
    for i in range(len(lines) - 1, -1, -1):
        line = lines[i]
        m = DECL.match(line)
        if not m: continue
        ind = len(m.group('ind')); kw = m.group('kw')
        if kw in ('val', 'var') and (re.search(r'\bget\(\)', line) or (i + 1 < len(allines) and allines[i + 1].strip().startswith('get()'))):
            kw = 'fun'                       # a getter runs on every read
        if ind == 4 and col4 is None: col4 = kw
        if ind == 0: col0 = kw; break
    if any(re.match(r'^(?:\w+ )*enum class\b', l) for l in reversed(lines) if l and not l.startswith(' ')):
        # enum entries are built once, at class load
        last0 = next(l for l in reversed(lines) if l and not l.startswith(' ') and re.match(r'^(?:@\w+(?:\([^)]*\))?\s+)*(?:\w+ )*(?:fun|val|var|class|object|interface)\b', l))
        if 'enum class' in last0 and (re.match(r'^\s*\w+\(', lines[-1]) or re.match(r'^\s*[\"\w]', lines[-1]) and not lines[-1].lstrip().startswith(('val','fun','get','return')) and lines[-1].count('(')==0 and lines[-1].count('{')==0 or 'enum class' in lines[-1]) and not any(re.match(r'^    (?:\w+ )*fun\b', l) for l in lines[lines.index(last0):]): return True
    if col0 in ('fun',): return False
    if col0 in ('val', 'var'): return True
    return col4 in ('val', 'var')            # in a class/object: a member val (not a fun)

ALLOW_EXPR = r'(?:[a-z]\w*\.)?(?:label|help|title|subtitle|description|detail|hint|caption|message|placeholder|displayName|displayLabel|menuTitle|header|footer)'
TEXT_EXPR = re.compile(r'(\bText\(\s*(?:text\s*=\s*)?)(' + ALLOW_EXPR + r')(\s*[,)])')

def kstr(text):
    return '"' + text.replace('\\', '\\\\').replace('"', '\\"').replace('$', '\\$').replace('\n', '\\n').replace('\t', '\\t') + '"'

def wrap_file(path, cat, report):
    src = open(path).read()
    lits = ktlex.lex(src)
    edits = []   # (start, end, new)
    for lit in lits:
        pat = pattern_of(lit)
        if pat is None or pat not in cat: continue
        pre = src[max(0, lit.start - 60):lit.start]
        pre_s = pre.rstrip()
        post = src[lit.end:lit.end + 80]
        line_rest = post.split('\n')[0]
        if re.search(r'\btrf?\(\s*$', pre_s): continue
        if NOT_DISPLAY_PRE.search(pre_s + ' ') or NOT_DISPLAY_PRE.search(pre_s):
            report['skipped_context'].append((path, pat)); continue
        if re.match(r'\s*(->|==|!=|\.equals|\bto\b|\bin\b)', post) or re.match(r'\s*(,\s*"[^"\n]*"\s*)*->', line_rest):
            report['skipped_context'].append((path, pat)); continue
        if stale_scope(src, lit.start):
            report['stale'].append((os.path.relpath(path, SRC), pat)); continue
        if lit.has_tpl:
            args = ', '.join(v.strip() for k, v in lit.parts if k == 'e')
            new = 'trf(%s, %s)' % (kstr(pat), args)
            report['uses_trf'] = True
        else:
            new = 'tr(%s)' % kstr(pat)
        edits.append((lit.start, lit.end, new, 'trf' if lit.has_tpl else 'tr'))
    for m in TEXT_EXPR.finditer(src):
        edits.append((m.start(2), m.end(2), 'tr(%s)' % m.group(2), 'tr'))
    if not edits: return 0
    # the dynamic edits can overlap nothing, but check
    edits.sort(key=lambda e: e[0])
    for a, b in zip(edits, edits[1:]):
        assert a[1] <= b[0], (path, a, b)
    out = src
    for s, e, new, _ in reversed(edits): out = out[:s] + new + out[e:]
    need = []
    if any(e[3] == 'tr' for e in edits) and 'import app.conduit.android.data.tr\n' not in out: need.append('import app.conduit.android.data.tr')
    if any(e[3] == 'trf' for e in edits) and 'import app.conduit.android.data.trf\n' not in out: need.append('import app.conduit.android.data.trf')
    if need:
        m = re.search(r'^import ', out, re.M)
        if m: out = out[:m.start()] + '\n'.join(need) + '\n' + out[m.start():]
        else:
            m = re.search(r'^package .*\n', out, re.M)
            out = out[:m.end()] + '\n' + '\n'.join(need) + '\n' + out[m.end():]
    open(path, 'w').write(out)
    return len(edits)

def cmd_wrap(cat):
    report = {'skipped_context': [], 'stale': []}
    total = 0
    for f in kt_files('ui'):
        if f.endswith('AppLanguageController.kt') or f.endswith('AppearanceSettingsScreen.kt'): continue
        n = wrap_file(f, cat, report); total += n
        if n: print('%4d %s' % (n, os.path.relpath(f, SRC)))
    print('wrapped', total, '| left in initializers', len(report['stale']), '| context-skipped', len(report['skipped_context']))

# ---------------------------------------------------------------- stale fixes
CONST_LINE = re.compile(r'^(?P<ind>\s*)(?P<mods>(?:(?:private|internal|public|protected|override)\s+)*)(?:const\s+)?val\s+(?P<name>\w+)(?:\s*:\s*String)?\s*=\s*(?P<lit>"(?:[^"\\$\n]|\\.)*")\s*$')

def fix_consts(path, cat):
    src = open(path).read(); out = []; n = 0
    for line in src.split('\n'):
        m = CONST_LINE.match(line)
        if m:
            lits = ktlex.lex(m.group('lit'))
            p = pattern_of(lits[0]) if lits else None
            if p and p in cat:
                out.append('%s%sval %s: String get() = tr(%s)' % (m.group('ind'), m.group('mods'), m.group('name'), m.group('lit')))
                n += 1; continue
        out.append(line)
    if n:
        t = '\n'.join(out)
        if 'import app.conduit.android.data.tr\n' not in t and not re.search(r'^package app\.conduit\.android\.data\s*$', t, re.M):
            m = re.search(r'^import ', t, re.M)
            t = t[:m.start()] + 'import app.conduit.android.data.tr\n' + t[m.start():]
        open(path, 'w').write(t)
    return n

def split_top(text):
    parts = []; depth = 0; cur = []; i = 0
    while i < len(text):
        c = text[i]
        if c == '"':
            j = i + 1
            while text[j] != '"':
                j += 2 if text[j] == '\\' else 1
            cur.append(text[i:j + 1]); i = j + 1; continue
        if c in '([{': depth += 1
        if c in ')]}': depth -= 1
        if c == ',' and depth == 0: parts.append(''.join(cur)); cur = []
        else: cur.append(c)
        i += 1
    if ''.join(cur).strip(): parts.append(''.join(cur))
    return parts

def match_close(text, i):
    depth = 0
    while i < len(text):
        c = text[i]
        if c == '"':
            i += 1
            while text[i] != '"': i += 2 if text[i] == '\\' else 1
        elif c in '([{': depth += 1
        elif c in ')]}':
            depth -= 1
            if depth == 0: return i
        i += 1
    raise ValueError('unbalanced')

def fix_enums(path, cat):
    src = open(path).read(); n = 0
    pos = 0
    while True:
        m = re.compile(r'enum class (\w+)\(').search(src, pos)
        if not m: break
        pos = m.end()
        try:
            hdr_end = match_close(src, m.end() - 1)
            params = split_top(src[m.end():hdr_end])
            b0 = src.index('{', hdr_end); b1 = match_close(src, b0)
            body = src[b0 + 1:b1]
            semi = None
            depth = 0; k = 0
            while k < len(body):
                c = body[k]
                if c == '"':
                    k += 1
                    while body[k] != '"': k += 2 if body[k] == '\\' else 1
                elif c in '([{': depth += 1
                elif c in ')]}': depth -= 1
                elif c == ';' and depth == 0: semi = k; break
                k += 1
            entries_txt = body[:semi] if semi is not None else body
            entries = []
            for e in split_top(entries_txt):
                em = re.match(r'\s*(?:/\*.*?\*/\s*|//[^\n]*\n\s*)*(\w+)\s*\((.*)\)\s*$', e, re.S)
                if em: entries.append(split_top(em.group(2)))
        except (ValueError, IndexError):
            print('  skipped enum in', os.path.basename(path), m.group(1)); continue
        targets = []
        for i, prm in enumerate(params):
            pm = re.match(r'\s*val\s+(\w+)\s*:\s*String\s*(=.*)?$', prm, re.S)
            if not pm: continue
            ok = False
            for a in entries:
                if i < len(a):
                    lits = ktlex.lex(a[i].strip())
                    if len(lits) == 1 and lits[0].start == 0 and lits[0].end == len(a[i].strip()):
                        p = pattern_of(lits[0])
                        if p and p in cat: ok = True
            if ok: targets.append((i, pm.group(1)))
        if not targets: continue
        new_params = list(params)
        getters = []
        for i, name in targets:
            new_params[i] = params[i].replace('val ' + name, 'private val %sEn' % name, 1)
            getters.append('    val %s: String get() = tr(%sEn)' % (name, name))
        new_hdr = ','.join(new_params)
        if semi is None:
            body2 = body.rstrip() + ';\n' + '\n'.join(getters) + '\n'
        else:
            body2 = body[:semi + 1] + '\n' + '\n'.join(getters) + body[semi + 1:]
        src = src[:m.end()] + new_hdr + src[hdr_end:b0 + 1] + body2 + src[b1:]
        pos = m.end()
        n += len(targets)
        # tr import (data package needs none)
    if n:
        if 'import app.conduit.android.data.tr\n' not in src and not re.search(r'^package app\.conduit\.android\.data\s*$', src, re.M):
            mm = re.search(r'^import ', src, re.M)
            src = src[:mm.start()] + 'import app.conduit.android.data.tr\n' + src[mm.start():]
        open(path, 'w').write(src)
    return n

SKIP_FILES = ('AppLanguageController.kt', 'AppearanceSettingsScreen.kt', 'AppStrings.kt', 'AppLanguage.kt', 'ProfileSettings.kt', 'Parse.kt')

def cmd_rest(cat):
    report = {'skipped_context': [], 'stale': []}
    for sub in ['ui', 'calls', 'voice', 'push', 'data', 'proto', 'net']:
        for f in kt_files(sub):
            if f.endswith(SKIP_FILES): continue
            a = wrap_file(f, cat, report); b = fix_consts(f, cat); c = fix_enums(f, cat)
            if a or b or c: print('%3d wrapped %2d consts %2d enum fields  %s' % (a, b, c, os.path.relpath(f, SRC)))

# ---------------------------------------------------------------- gen
def xml_text(s):
    s = s.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')
    s = s.replace('\\', '\\\\').replace('"', '\\"').replace('\n', '\\n').replace('\t', '\\t')
    return '"' + s + '"'

def ph_count(s): return len(re.findall(r'%(?:\d+\$)?s', s))

# Android-only wording where iOS reads the same for two different buttons.
OVERRIDES = {
    "New job": {"zh-Hant": "新增排程", "zh-Hans": "新建排程"},
}

def cmd_gen(cat):
    for _p, _t in OVERRIDES.items():
        if _p in cat: cat[_p][1].update(_t)
    used = {}
    for f in kt_files():
        for lit in ktlex.lex(open(f).read()):
            p = pattern_of(lit)
            if p and p in cat: used[p] = True
    names = {p: res_name(p) for p in used}
    assert len(set(names.values())) == len(names), 'resource name collision'
    def to_android(t):   # iOS specifiers -> %s / %1$s
        return re.sub(r'%(\d+\$)?(?:@|lld|ld|d|u|lu)', lambda m: '%' + (m.group(1) or '') + 's', t)
    def write(folder, entries):
        d = os.path.join(RES, folder); os.makedirs(d, exist_ok=True)
        lines = ['<?xml version="1.0" encoding="utf-8"?>',
                 '<!-- Generated by tools/l10n/l10n.py from the iOS String Catalogs. Do not edit by hand. -->',
                 '<resources>']
        for name, text in sorted(entries.items()):
            lines.append('    <string name="%s" formatted="false">%s</string>' % (name, xml_text(text)))
        lines.append('</resources>\n')
        open(os.path.join(d, 'l10n_strings.xml'), 'w').write('\n'.join(lines))
    def is_plural(p): return isinstance(cat[p][1].get('en'), dict)
    def forms(p, lang):
        v = cat[p][1][lang]
        return v if isinstance(v, dict) else {'other': v}
    dflt = {}
    for p in used:
        if is_plural(p):
            for c, t in forms(p, 'en').items(): dflt['%s_%s' % (names[p], c)] = to_android(t)
            dflt.setdefault('%s_other' % names[p], p)
        else: dflt[names[p]] = p
    write('values', dflt)
    dropped = []
    for lang, folder in FOLDER.items():
        e = {}
        for p in used:
            for c, t in forms(p, lang).items():
                val = to_android(t)
                ok = ph_count(val) <= ph_count(p) if is_plural(p) else ph_count(val) == ph_count(p)
                if not ok: dropped.append((lang, p)); continue
                e[('%s_%s' % (names[p], c)) if is_plural(p) else names[p]] = val
        write(folder, e)
    # locales for Android 13+ system settings, and keep the generated names from being shrunk
    os.makedirs(os.path.join(RES, 'xml'), exist_ok=True)
    tags = ['en', 'de', 'es', 'fr', 'id', 'it', 'ja', 'ko', 'pl', 'pt-BR', 'ru', 'tr', 'zh-Hans', 'zh-Hant']
    open(os.path.join(RES, 'xml/locales_config.xml'), 'w').write(
        '<?xml version="1.0" encoding="utf-8"?>\n<locale-config xmlns:android="http://schemas.android.com/apk/res/android">\n'
        + ''.join('    <locale android:name="%s" />\n' % t for t in tags) + '</locale-config>\n')
    os.makedirs(os.path.join(RES, 'raw'), exist_ok=True)
    open(os.path.join(RES, 'raw/keep_l10n.xml'), 'w').write(
        '<?xml version="1.0" encoding="utf-8"?>\n<resources xmlns:tools="http://schemas.android.com/tools"\n'
        '    tools:keep="@string/l_*" />\n')
    print('strings:', len(used), 'languages:', len(FOLDER), 'dropped (placeholder mismatch):', len(dropped))
    for d in dropped[:10]: print('  dropped', d)
    return used

def cmd_report(cat, used):
    """Words in the UI the iOS catalogs don't have (or that we left alone)."""
    miss = {}
    for f in kt_files():
        if f.endswith(SKIP_FILES[:-2]) and not f.endswith('ProfileSettings.kt'): continue
        src = open(f).read()
        for lit in ktlex.lex(src):
            p = pattern_of(lit)
            if p is None or p in cat: continue
            if not re.search(r'[A-Za-z]{3,}.* [A-Za-z]|^[A-Z][a-z]{3,}', p): continue
            pre = src[max(0, lit.start - 40):lit.start].rstrip()
            if not re.search(r'(Text\(|\b(?:text|title|label|placeholder|subtitle|contentDescription|description|hint|message|help|detail)\s*=|[A-Z]\w*\()$', pre): continue
            miss.setdefault(os.path.relpath(f, SRC), []).append(p)
    stale = {}
    for f in kt_files('ui'):
        src = open(f).read()
        for lit in ktlex.lex(src):
            p_ = pattern_of(lit)
            if p_ is None or p_ not in cat: continue
            if re.search(r'\btrf?\(\s*$', src[max(0, lit.start - 12):lit.start]): continue
            if stale_scope(src, lit.start):
                stale.setdefault(os.path.relpath(f, SRC), []).append(p_)
    out = ['# Localization status', '',
           'Generated by `python3 tools/l10n/l10n.py gen --ios <hermes-conduit>`; see the PR that added App language.', '',
           '## Not translated: the iOS catalogs have no entry', '',
           'Shown in English in every language until iOS has a translation to copy (port, don\'t invent).', '']
    for f, ps in sorted(miss.items()):
        out.append('### `%s`' % f)
        out += ['- ' + p.replace('\n', ' ') for p in dict.fromkeys(ps)]
        out.append('')
    out += ['## Translated in the catalogs but built once at launch', '',
            'These sit in top-level `val`s, objects or enum entries, which are built once, so a language pick would not',
            'reach them. Wrap them where they are drawn (`Text(tr(item.title))`) or turn the `val` into a `get()`.', '']
    for f, ps in sorted(stale.items()):
        out.append('### `%s`' % f)
        out += ['- ' + x.replace('\n', ' ') for x in dict.fromkeys(ps)]
        out.append('')
    open(os.path.join(ROOT, 'docs/superpowers/L10N-untranslated.md'), 'w').write('\n'.join(out))
    print('untranslated listed:', sum(len(set(v)) for v in miss.values()))

if __name__ == '__main__':
    ap = argparse.ArgumentParser(); ap.add_argument('mode', choices=['wrap', 'gen', 'rest']); ap.add_argument('--ios', required=True)
    a = ap.parse_args()
    cat = {k: v for k, v in catalog.load(a.ios).items()}
    if a.mode == 'wrap': cmd_wrap(cat)
    elif a.mode == 'rest': cmd_rest(cat)
    else: cmd_report(cat, cmd_gen(cat))
