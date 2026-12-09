import json,glob,re
LANGS=['de','es','fr','id','it','ja','ko','pl','pt-BR','ru','tr','zh-Hans','zh-Hant']
PH=re.compile(r'%(?:\d+\$)?(?:@|lld|ld|d|u|lu)')
def norm(k): return PH.sub('%s',k)
def load(ios):
    cat={}   # normalized key -> (orig key, {lang: value})
    for f in sorted(glob.glob(ios+'/Conduit/**/*.xcstrings',recursive=True)):
        if 'InfoPlist' in f or 'AppShortcuts' in f: continue
        for k,v in json.load(open(f))['strings'].items():
            loc=v.get('localizations',{})
            tr={l:loc[l]['stringUnit']['value'] for l in LANGS if l in loc and 'stringUnit' in loc[l]}
            if len(tr)<len(LANGS): continue          # plural/variation entries etc.
            if re.search(r'%(?!\d*\$?(?:@|lld|ld|d|u|lu|%))',k): continue  # %f etc.
            nk=norm(k)
            cat.setdefault(nk,(k,tr))
    return cat
