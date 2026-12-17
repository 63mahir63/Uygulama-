"""Kodla ders testi: her görevin 'Çözüm' ipucunu gerçek Python ile çalıştırır.
Kullanım: python3 test_lessons.py   (13.html ve runner.py aynı klasörde olmalı)
Başarısız görev varsa çıkış kodu 1 olur."""
import json, re, subprocess, sys, os, importlib.util

HERE = os.path.dirname(os.path.abspath(__file__))
html = open(os.path.join(HERE, "13.html"), encoding="utf-8").read()

def between(a, b, start=0):
    i = html.index(a, start)
    return html[i:html.index(b, i)]

parts = [
    between("var PYA={};", "/* Minik Python"),
    "\nT=function(f){try{f()}catch(e){}};\n",
    between("/* Yeni dersler */", "/* Yardımcılar */"),
    between("/* Yeni dersler: 18-22 */", "</script>"),
    between("/* Yeni dersler: 23-25 */", "</script>"),
    between("/* daha sıkı görev kontrolleri */", "\nrender();"),
]
tail = r'''
;var __r=[];
LESSONS.forEach(function(L,i){L.tasks.forEach(function(t,j){
 var cand=[t.hints[2]];if(t.start&&t.start.trim())cand.push(t.start+"\n"+t.hints[2]);if(j===0)cand.unshift(t.start);
 var ok=cand.map(function(c){try{return !!t.need.test(c)}catch(e){return false}});
 __r.push({l:i+1,t:j+1,title:L.t,cand:cand,ok:ok,exp:t.exp,tst:t.tst||null,inp:t.inp||[],py:!!L.py,n:L.tasks.length})})});
console.log(JSON.stringify(__r));
'''
open(os.path.join(HERE, "_t.js"), "w", encoding="utf-8").write("".join(parts) + tail)
r = subprocess.run(["node", os.path.join(HERE, "_t.js")], capture_output=True, text=True)
if r.returncode:
    print(r.stderr[:1500]); sys.exit(2)
tasks = json.loads(r.stdout)

spec = importlib.util.spec_from_file_location("runner", os.path.join(HERE, "runner.py"))
runner = importlib.util.module_from_spec(spec); spec.loader.exec_module(runner)

def run(code, inp):
    o = json.loads(runner.run(code, json.dumps(inp)))
    return o[0], o[2]
def nl(x): return re.sub(r"[ \t]+$", "", x, flags=re.M).rstrip()
def hard(exp, code):
    ls = exp.split("\n")
    if not all(re.fullmatch(r"-?\d+(\.\d+)?|True|False", x) for x in ls): return False
    return any(re.search(r"print\s*\(\s*[\"']?" + re.escape(x) + r"[\"']?\s*\)", code) for x in ls)

bad = 0
for t in tasks:
    passed = False; why = ""
    for code, okneed in zip(t["cand"], t["ok"]):
        out, err = run(code, t["inp"])
        if err: why = err.strip().splitlines()[-1]; continue
        if nl(out) != t["exp"]: why = "çıktı: %r (beklenen %r)" % (nl(out), t["exp"]); continue
        if not okneed: why = "need kuralı geçmiyor"; continue
        if hard(t["exp"], code): why = "sonuç elle yazılmış sayılıyor"; continue
        if t["tst"]:
            o2, e2 = run(code + "\n" + t["tst"][0], t["inp"])
            if e2 or nl(o2) != t["exp"] + "\n" + t["tst"][1]: why = "ek test geçmiyor"; continue
        passed = True; break
    if not passed:
        bad += 1
        print("HATA  ders %d (%s) görev %d: %s" % (t["l"], t["title"], t["t"], why))
print("%d görev denendi, %d sorunlu." % (len(tasks), bad))
sys.exit(1 if bad else 0)
