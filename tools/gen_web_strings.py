"""Converts the Android string tables (strings_he.py / strings_en.py) to JSON for the web app.
Placeholders: %1$s / %2$d → {1} {2}; bare %s / %d → {1}, {2}… in order; %% → %."""
import importlib.util, json, re
def load(p):
    spec = importlib.util.spec_from_file_location("m", p); m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m.S
def conv(v):
    n = [0]
    def rep(m):
        if m.group(0) == '%%': return '%'
        if m.group(1): return '{' + m.group(1) + '}'
        n[0] += 1; return '{' + str(n[0]) + '}'
    return re.sub(r'%%|%(?:(\d+)\$)?[sd]', rep, v)
for lang in ("he", "en"):
    S = load(f"strings_{lang}.py")
    json.dump({k: conv(v) for k, v in sorted(S.items())}, open(f"../web/src/i18n/{lang}.json", "w"), ensure_ascii=False, indent=0)
print("ok")
