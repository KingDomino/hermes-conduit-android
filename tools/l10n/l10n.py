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
            if '%' in v: return None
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
    r'(?:\b(?:Log\.\w|getString|putString|putExtra|getStringExtra|startsWith|endsWith|contains|equals|testTag|'
    r'removePrefix|removeSuffix|split|Regex|toRegex|replace|getBoolean|getInt|Uri\.parse|parse|SimpleDateFormat|'
    r'ofPattern|format|requireNotNull|require|check|error|IllegalArgumentException|IllegalStateException)\(\s*$)'
    r'|(?:\b(?:id|key|route|tag|type|kind|mode|name|value|url|path|uri|action|scheme|host|prefKey|testTag|'
    r'contentType|mime|channel|channelId|group|const val \w+)\s*(?::[^=]+)?=\s*$)'
    r'|(?:@\w+\(\s*$)|(?:==\s*$)|(?:!=\s*$)|(?:\bin\s*$)|(?:\bconst\s+val\s+\w+(?:\s*:\s*\w+)?\s*=\s*$)')
DECL = re.compile(r'^(?P<ind> {0,4})(?:(?:private|internal|public|protected|override|const|lateinit|inline|tailrec|abstract|open|data|sealed|enum|companion|annotation|@\w+(?:\([^)]*\))?)\s+)*(?P<kw>fun|val|var|class|object|interface)\b')

def stale_scope(src, pos):
    """True when [pos] sits in a property initializer that runs once (top level or class member)."""
    lines = src[:pos].split('\n')
    col0 = None; col4 = None
    for line in reversed(lines):
        m = DECL.match(line)
        if not m: continue
        ind = len(m.group('ind')); kw = m.group('kw')
        if ind == 4 and col4 is None: col4 = kw
        if ind == 0: col0 = kw; break
    if any(re.match(r'^(?:\w+ )*enum class\b', l) for l in reversed(lines) if l and not l.startswith(' ')):
        # enum entries are built once, at class load
        last0 = next(l for l in reversed(lines) if l and not l.startswith(' ') and re.match(r'^(?:@\w+(?:\([^)]*\))?\s+)*(?:\w+ )*(?:fun|val|var|class|object|interface)\b', l))
        if 'enum class' in last0 and not any(re.match(r'^    (?:\w+ )*fun\b', l) for l in lines[lines.index(last0):]): return True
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

# ---------------------------------------------------------------- gen
def xml_text(s):
    s = s.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')
    s = s.replace('\\', '\\\\').replace('"', '\\"').replace('\n', '\\n').replace('\t', '\\t')
    return '"' + s + '"'

def ph_count(s): return len(re.findall(r'%(?:\d+\$)?s', s))

def cmd_gen(cat):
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
    write('values', {names[p]: p for p in used})
    dropped = []
    for lang, folder in FOLDER.items():
        e = {}
        for p in used:
            val = to_android(cat[p][1][lang])
            if ph_count(val) != ph_count(p): dropped.append((lang, p)); continue
            e[names[p]] = val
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
    for f in kt_files('ui'):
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
    ap = argparse.ArgumentParser(); ap.add_argument('mode', choices=['wrap', 'gen']); ap.add_argument('--ios', required=True)
    a = ap.parse_args()
    cat = {k: v for k, v in catalog.load(a.ios).items()}
    if a.mode == 'wrap': cmd_wrap(cat)
    else: cmd_report(cat, cmd_gen(cat))
