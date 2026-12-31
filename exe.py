"""Windows (.exe) sürümü için 'exe' klasörünü hazırlar. APK derlemesine dokunmaz."""
import glob, json, os, shutil, struct, sys
sys.stdout.reconfigure(encoding="utf-8")  # Windows konsolu Türkçe harfte çökmesin

def oku(p):
    return open(p, encoding="utf-8").read()

# 1) Sayfayı APK'daki gibi birleştir
s = oku("13.html")
a = s.find('<div id="gbox"')
if a == -1:
    a = s.find('<button id="gbtn"')
if a != -1:
    b = s.find("</script>", a)
    if b != -1:
        s = s[:a] + s[b + 9:]
gg = oku("ggl.html") + oku("gate.html")
for f in sorted(glob.glob("ek_*.html")):
    gg += oku(f)
g1, g2 = gg.find("<!--GATE-START-->"), gg.find("<!--GATE-END-->")
if g1 != -1 and g2 > g1:
    pre = gg[g1 + 17:g2]
    gg = gg[:g1] + gg[g2 + 15:]
    k = s.find(">", s.find("<body")) + 1
    s = s[:k] + pre + s[k:]
i = s.rfind("</body>")
if i == -1:
    i = len(s)
s = s[:i] + gg + s[i:]

def degistir(eski, yeni):
    global s
    if s.count(eski) != 1:
        raise SystemExit("Sayfada beklenen kod bulunamadı: " + eski[:60])
    s = s.replace(eski, yeni)

# Masaüstünde prompt() yok: sayfa içi soru penceresi
SOR = """<script>window.kdSor=function(m,v){return new Promise(function(ok){var o=document.createElement("div"),k=document.createElement("div"),i=document.createElement("input");
o.style.cssText="position:fixed;inset:0;z-index:200;background:#000a;display:flex;align-items:center;justify-content:center;padding:16px";
k.style.cssText="background:var(--card);color:var(--text);border-radius:16px;padding:16px;width:100%;max-width:340px";
k.textContent=m;i.value=v||"";i.style.cssText="width:100%;margin:10px 0;padding:10px;font-size:16px";k.appendChild(i);
function son(x){o.remove();ok(x)}
[["İptal",function(){son(null)}],["Tamam",function(){son(i.value)}]].forEach(function(d){var b=document.createElement("button");b.className="chip";b.textContent=d[0];b.style.marginRight="8px";b.onclick=d[1];k.appendChild(b)});
i.onkeydown=function(e){if(e.key==="Enter")son(i.value);if(e.key==="Escape")son(null)};
o.appendChild(k);document.body.appendChild(o);i.focus()})};</script>"""
degistir('y.onclick=function(e){e.stopPropagation();var nn=prompt("Yeni ad",n);', 'y.onclick=async function(e){e.stopPropagation();var nn=await kdSor("Yeni ad",n);')
degistir('function act(uid,s){var note="";', 'async function act(uid,s){var note="";')
degistir('note=prompt("Ret nedeni (isteğe bağlı)","")', 'note=await kdSor("Ret nedeni (isteğe bağlı)","")')
degistir('return A?"https://com.kodla.app/yt/"+id:', 'return A&&!A.masaustu?"https://com.kodla.app/yt/"+id:')
k = s.find(">", s.find("<body")) + 1
s = s[:k] + SOR + s[k:]

os.makedirs("exe/web", exist_ok=True)
open("exe/web/index.html", "w", encoding="utf-8").write(s)

# 2) Masaüstü penceresi ve giriş ayarı
shutil.copy("exe_main.js", "exe/main.js")
shutil.copy("exe_preload.js", "exe/preload.js")
ham = os.environ.get("MASAUSTU_JSON", "").strip()
if ham:
    m = json.loads(ham)["installed"]
    g = json.loads(oku("google-services.json"))
    json.dump({"clientId": m["client_id"], "clientSecret": m["client_secret"],
               "apiKey": g["client"][0]["api_key"][0]["current_key"],
               "projectId": g["project_info"]["project_id"]}, open("exe/ayar.json", "w"))
    print("Google girişi açık")
else:
    print("::warning::MASAUSTU_JSON yok, exe girişsiz derleniyor")

# 3) Simge (yalnız en az 256x256 PNG varsa)
simge = None
for p in sorted(glob.glob("*.png")):
    with open(p, "rb") as f:
        bas = f.read(24)
    w, h = struct.unpack(">II", bas[16:24])
    if w >= 256 and h >= 256:
        shutil.copy(p, "exe/icon.png")
        simge = "icon.png"
        break

# 4) Paket ayarı
win = {"target": "portable"}
if simge:
    win["icon"] = simge
paket = {
    "name": "kolaykod",
    "version": "1.0." + os.environ.get("GITHUB_RUN_NUMBER", "0"),
    "description": "Kolaykod",
    "author": "Kolaykod",
    "main": "main.js",
    "devDependencies": {"electron": "33.4.11", "electron-builder": "25.1.8"},
    "build": {
        "appId": "com.kodla.app",
        "productName": "Kolaykod",
        "files": ["main.js", "preload.js", "ayar.json", "web/**/*"],
        "win": win,
        "portable": {"artifactName": "Kolaykod.exe"},
    },
}
json.dump(paket, open("exe/package.json", "w", encoding="utf-8"), indent=2)
print("exe klasörü hazır. Simge:", simge or "varsayılan")
