"""Minimal Kotlin lexer: finds top-level string literals (with templates)."""
import re

class Lit:
    def __init__(s, start, end, parts):
        s.start, s.end, s.parts = start, end, parts   # parts: ('t',decoded) | ('e',src)
    @property
    def has_tpl(s): return any(p[0]=='e' for p in s.parts)

ESC = {'n':'\n','t':'\t','r':'\r','b':'\b','"':'"',"'":"'",'\\':'\\','$':'$'}

def lex(src):
    out=[]; i=0; n=len(src)
    def skip_block(i):
        depth=1; i+=2
        while i<n and depth:
            if src.startswith('/*',i): depth+=1; i+=2
            elif src.startswith('*/',i): depth-=1; i+=2
            else: i+=1
        return i
    def skip_char(i):
        i+=1
        while i<n and src[i]!="'":
            i+= 2 if src[i]=='\\' else 1
        return i+1
    def parse_string(i, record):
        # src[i]=='"' and not triple; returns (end, parts, ok)
        start=i; i+=1; parts=[]; buf=[]; ok=True
        while i<n:
            c=src[i]
            if c=='"':
                if buf: parts.append(('t',''.join(buf)))
                return i+1, parts, ok
            if c=='\n': return i, parts, False
            if c=='\\':
                d=src[i+1]
                if d=='u':
                    buf.append(chr(int(src[i+2:i+6],16))); i+=6; continue
                if d in ESC: buf.append(ESC[d]); i+=2; continue
                ok=False; i+=2; continue
            if c=='$':
                if src[i+1]=='{':
                    if buf: parts.append(('t',''.join(buf))); buf=[]
                    j=i+2; depth=1
                    while j<n and depth:
                        ch=src[j]
                        if ch=='{': depth+=1; j+=1
                        elif ch=='}': depth-=1; j+=1
                        elif ch=='"':
                            if src.startswith('"""',j):
                                k=src.index('"""',j+3)+3; j=k
                            else: j,_,_=parse_string(j,False)
                        elif ch=="'": j=skip_char(j)
                        else: j+=1
                    parts.append(('e',src[i+2:j-1])); i=j; continue
                m=re.match(r'[A-Za-z_]\w*',src[i+1:i+80])
                if m:
                    if buf: parts.append(('t',''.join(buf))); buf=[]
                    parts.append(('e',m.group(0))); i+=1+len(m.group(0)); continue
            buf.append(c); i+=1
        return i, parts, False
    while i<n:
        if src.startswith('//',i):
            while i<n and src[i]!='\n': i+=1
        elif src.startswith('/*',i): i=skip_block(i)
        elif src.startswith('"""',i): i=src.index('"""',i+3)+3
        elif src[i]=='"':
            end,parts,ok=parse_string(i,True)
            if ok: out.append(Lit(i,end,parts))
            i=end
        elif src[i]=="'": i=skip_char(i)
        else: i+=1
    return out
