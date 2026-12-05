import re, sys, importlib.util
from xml.sax.saxutils import escape
def load(p):
    spec = importlib.util.spec_from_file_location("m", p); m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m.S
keys = [k.strip() for k in open(sys.argv[1]) if k.strip()]
fmt = re.compile(r'%(\d+\$)?[sd]')
ok = True
for lang, src, out in [("he", "strings_he.py", "../app/src/main/res/values/strings.xml"), ("en", "strings_en.py", "../app/src/main/res/values-en/strings.xml")]:
    S = load(src)
    missing = [k for k in keys if k not in S]
    extra = [k for k in S if k not in keys]
    if missing: print(lang, "MISSING", missing); ok = False
    if extra: print(lang, "unused", extra)
    lines = ['<?xml version="1.0" encoding="utf-8"?>', '<resources>']
    for k in sorted(S):
        v = S[k]
        formatted = bool(fmt.search(v))
        attr = '' if formatted or '%' not in v else ' formatted="false"'
        v = escape(v).replace("\\", "\\\\").replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n")
        if v.startswith("@") or v.startswith("?"): v = "\\" + v
        lines.append(f'    <string name="{k}"{attr}>{v}</string>')
    lines.append('</resources>')
    open(out, "w").write("\n".join(lines) + "\n")
# placeholder count parity
he, en = load("strings_he.py"), load("strings_en.py")
for k in keys:
    if k in he and k in en and sorted(fmt.findall(he[k])) != sorted(fmt.findall(en[k])) and len(fmt.findall(he[k])) != len(fmt.findall(en[k])):
        print("ARG MISMATCH", k); ok = False
print("ok" if ok else "problems")
