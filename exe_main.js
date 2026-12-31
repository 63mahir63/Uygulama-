const { app, BrowserWindow, protocol, shell, Menu, ipcMain, clipboard, dialog, safeStorage, session } = require('electron');
const path = require('path');
const fs = require('fs');
const http = require('http');
const crypto = require('crypto');

const TUR = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.json': 'application/json',
  '.wasm': 'application/wasm', '.zip': 'application/zip' };
const KOK = path.join(__dirname, 'web');
let AYAR = null;
try { AYAR = JSON.parse(fs.readFileSync(path.join(__dirname, 'ayar.json'), 'utf8')); } catch (e) { }
let w = null, oturum = null, bekleyen = null, siliniyor = false;

protocol.registerSchemesAsPrivileged([{ scheme: 'app', privileges: { standard: true, secure: true, supportFetchAPI: true } }]);

/* ---- Oturum ---- */
const dosyaYolu = () => path.join(app.getPath('userData'), 'oturum.bin');
function oturumYaz() {
  try {
    if (!oturum) { fs.rmSync(dosyaYolu(), { force: true }); return; }
    if (safeStorage.isEncryptionAvailable()) fs.writeFileSync(dosyaYolu(), safeStorage.encryptString(JSON.stringify(oturum)));
  } catch (e) { }
}
function oturumOku() {
  try { oturum = JSON.parse(safeStorage.decryptString(fs.readFileSync(dosyaYolu()))); } catch (e) { oturum = null; }
}
const kullanici = () => oturum ? { name: oturum.name, email: oturum.email, uid: oturum.uid, photo: oturum.photo } : null;

async function istek(url, secenek) {
  const r = await fetch(url, Object.assign({ signal: AbortSignal.timeout(20000) }, secenek));
  const j = await r.json().catch(() => ({}));
  if (!r.ok) {
    const h = (Array.isArray(j) ? j[0] : j).error || {};
    const e = new Error([h.status, h.message || h].filter(Boolean).join(': ') || ('HTTP ' + r.status));
    e.kod = r.status;
    throw e;
  }
  return j;
}
const form = (o) => ({ method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams(o).toString() });
const jsonPost = (o) => ({ method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(o) });

async function jeton() {
  if (!oturum) throw new Error('Giriş yapılmamış');
  if (Date.now() < oturum.biter) return oturum.idToken;
  const j = await istek('https://securetoken.googleapis.com/v1/token?key=' + AYAR.apiKey,
    form({ grant_type: 'refresh_token', refresh_token: oturum.refresh }));
  oturum.idToken = j.id_token; oturum.refresh = j.refresh_token; oturum.biter = Date.now() + (j.expires_in - 60) * 1000;
  oturumYaz();
  return oturum.idToken;
}

/* Google girişi: tarayıcıda açılır, 127.0.0.1 üzerinden uygulamaya döner (PKCE) */
function googleKodu() {
  if (bekleyen) bekleyen('Yeniden başlatıldı');
  return new Promise((tamam, hata) => {
    const dogrulayici = crypto.randomBytes(48).toString('base64url');
    const durum = crypto.randomBytes(16).toString('hex');
    let adres = '', zaman;
    const sunucu = http.createServer((q, c) => {
      const p = new URL(q.url, adres).searchParams;
      if (p.get('state') !== durum) { c.writeHead(404); c.end(); return; }
      c.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      c.end('<h2>Tamam. Kolaykod uygulamasına dönebilirsin.</h2>');
      bitir(p.get('code') ? null : 'Giriş iptal edildi', p.get('code'));
    });
    function bitir(h, kod) {
      clearTimeout(zaman); sunucu.close(); bekleyen = null;
      if (h) hata(new Error(h)); else tamam({ kod, dogrulayici, adres });
    }
    bekleyen = bitir;
    sunucu.listen(0, '127.0.0.1', () => {
      adres = 'http://127.0.0.1:' + sunucu.address().port;
      zaman = setTimeout(() => bitir('Zaman aşımı'), 180000);
      shell.openExternal('https://accounts.google.com/o/oauth2/v2/auth?' + new URLSearchParams({
        client_id: AYAR.clientId, redirect_uri: adres, response_type: 'code', scope: 'openid email profile',
        state: durum, prompt: 'select_account', code_challenge_method: 'S256',
        code_challenge: crypto.createHash('sha256').update(dogrulayici).digest('base64url') }));
    });
  });
}
async function firebaseGiris() {
  const { kod, dogrulayici, adres } = await googleKodu();
  const g = await istek('https://oauth2.googleapis.com/token', form({ code: kod, client_id: AYAR.clientId,
    client_secret: AYAR.clientSecret, code_verifier: dogrulayici, redirect_uri: adres, grant_type: 'authorization_code' }));
  const f = await istek('https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=' + AYAR.apiKey,
    jsonPost({ postBody: 'id_token=' + g.id_token + '&providerId=google.com', requestUri: adres, returnSecureToken: true }));
  return { uid: f.localId, name: f.displayName || '', email: f.email || '', photo: f.photoUrl || 'null',
    idToken: f.idToken, refresh: f.refreshToken, biter: Date.now() + (f.expiresIn - 60) * 1000 };
}

/* ---- Firestore (REST) ---- */
function yaz(v) {
  if (v === null || v === undefined) return { nullValue: null };
  if (typeof v === 'boolean') return { booleanValue: v };
  if (typeof v === 'number') return Number.isInteger(v) ? { integerValue: String(v) } : { doubleValue: v };
  if (typeof v === 'string') return { stringValue: v };
  if (Array.isArray(v)) return { arrayValue: { values: v.map(yaz) } };
  return { mapValue: { fields: alanlar(v) } };
}
const alanlar = (o) => Object.fromEntries(Object.entries(o).map(([k, v]) => [k, yaz(v)]));
function oku(v) {
  if ('integerValue' in v) return Number(v.integerValue);
  if ('mapValue' in v) return cozum(v.mapValue.fields);
  if ('arrayValue' in v) return (v.arrayValue.values || []).map(oku);
  if ('nullValue' in v) return null;
  return Object.values(v)[0];
}
const cozum = (f) => Object.fromEntries(Object.entries(f || {}).map(([k, v]) => [k, oku(v)]));
const taban = () => 'https://firestore.googleapis.com/v1/projects/' + AYAR.projectId + '/databases/(default)/documents';
async function db(ek, secenek = {}) {
  const t = await jeton();
  return istek(taban() + ek, Object.assign({}, secenek, { headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t } }));
}
const belgeYolu = (y) => '/' + y.split('/').map(encodeURIComponent).join('/');
async function getir(y) {
  try { const d = await db(belgeYolu(y)); return { exists: true, data: cozum(d.fields) }; }
  catch (e) { if (e.kod === 404) return { exists: false }; throw e; }
}
async function kaydet(y, veri) {
  const maske = Object.keys(veri).map((k) => 'updateMask.fieldPaths=' + encodeURIComponent(k)).join('&');
  await db(belgeYolu(y) + '?' + maske, { method: 'PATCH', body: JSON.stringify({ fields: alanlar(veri) }) });
}
async function listele(koleksiyon, sira, sinir) {
  const r = await db(':runQuery', { method: 'POST', body: JSON.stringify({ structuredQuery: {
    from: [{ collectionId: koleksiyon }], orderBy: [{ field: { fieldPath: sira }, direction: 'DESCENDING' }], limit: sinir } }) });
  return r.filter((x) => x.document).map((x) => ({ id: x.document.name.split('/').pop(), data: cozum(x.document.fields) }));
}

/* ---- Sayfanın çağırdığı işler ---- */
function sayfa(ad, ...a) {
  if (!w) return;
  w.webContents.executeJavaScript('window.' + ad + '&&window.' + ad + '(' + a.map((x) => JSON.stringify(x)).join(',') + ')').catch(() => { });
}
const ISLER = {
  async googleLogin() {
    try { oturum = await firebaseGiris(); oturumYaz(); sayfa('onGoogleLogin', { user: kullanici() }); }
    catch (e) { sayfa('onGoogleLogin', { error: e.message }); }
  },
  googleLogout() { oturum = null; oturumYaz(); sayfa('onGoogleLogin', {}); },
  async deleteAccount() {
    try {
      const yeni = await firebaseGiris();
      if (!oturum || yeni.uid !== oturum.uid) throw new Error('Doğrulanamadı. Aynı Google hesabını seçmelisin.');
      oturum = yeni; siliniyor = true;
      await db(belgeYolu('requests/' + yeni.uid), { method: 'DELETE' });
      await db(belgeYolu('users/' + yeni.uid), { method: 'DELETE' });
      await istek('https://identitytoolkit.googleapis.com/v1/accounts:delete?key=' + AYAR.apiKey, jsonPost({ idToken: yeni.idToken }));
      oturum = null; oturumYaz(); sayfa('onDeleted', {});
    } catch (e) { sayfa('onDeleted', { error: e.message }); }
    siliniyor = false;
  },
  async cloudPull() {
    if (!oturum) return;
    try {
      const d = await getir('users/' + oturum.uid);
      const var_ = d.exists && typeof d.data.data === 'string';
      sayfa('onCloud', var_ ? { pull: true, exists: true, data: d.data.data, t: d.data.t || 0 } : { pull: true, exists: false });
    } catch (e) { sayfa('onCloud', { error: e.message }); }
  },
  async cloudPush(veri, ts) {
    if (!oturum || siliniyor) return;
    try { await kaydet('users/' + oturum.uid, { data: veri, t: Number(ts) }); sayfa('onCloud', { pushed: Number(ts) }); }
    catch (e) { sayfa('onCloud', { error: e.message }); }
  },
  async fs(id, op, yol, json) {
    if (siliniyor) return;
    try {
      const a = JSON.parse(json || '{}');
      let s;
      if (op === 'get') s = await getir(yol);
      else if (op === 'set') { await kaydet(yol, a.data); s = { ok: true }; }
      else if (op === 'list') s = { list: await listele(yol, a.order || 't', a.limit || 100) };
      else throw new Error('Bilinmeyen işlem');
      sayfa('onFs', id, s);
    } catch (e) { sayfa('onFs', id, { error: e.message }); }
  },
  openUrl(u) { disarida(u); },
  copy(t) { clipboard.writeText(t); },
  async saveFile(ad, metin) {
    const r = await dialog.showSaveDialog(w, { defaultPath: path.basename(ad) });
    if (!r.canceled) fs.promises.writeFile(r.filePath, metin, 'utf8').catch(() => { });
  }
};

function disarida(url) { if (url.startsWith('https://')) shell.openExternal(url); }
const bizden = (e) => e.senderFrame && e.senderFrame.url.startsWith('app://kodla/');
ipcMain.on('ayarli', (e) => { e.returnValue = !!AYAR; });
ipcMain.on('kullanici', (e) => { e.returnValue = bizden(e) && oturum ? JSON.stringify(kullanici()) : ''; });
ipcMain.on('surum', (e) => { e.returnValue = app.getVersion().split('.').pop(); });
ipcMain.on('kopru', (e, ad, ...a) => { if (bizden(e) && Object.hasOwn(ISLER, ad)) ISLER[ad](...a); });

app.whenReady().then(() => {
  oturumOku();
  protocol.handle('app', async (req) => {
    const yol = decodeURIComponent(new URL(req.url).pathname);
    const dosya = path.join(KOK, yol === '/' ? 'index.html' : yol);
    if (!dosya.startsWith(KOK + path.sep)) return new Response('', { status: 403 });
    try {
      const veri = await fs.promises.readFile(dosya);
      return new Response(veri, { headers: { 'Content-Type': TUR[path.extname(dosya)] || 'application/octet-stream' } });
    } catch (e) { return new Response('', { status: 404 }); }
  });
  /* YouTube oynatıcı bir kaynak adresi ister */
  session.defaultSession.webRequest.onBeforeSendHeaders({ urls: ['https://www.youtube.com/*'] }, (d, cb) => {
    d.requestHeaders.Referer = 'https://com.kodla.app/'; cb({ requestHeaders: d.requestHeaders });
  });
  Menu.setApplicationMenu(null);
  w = new BrowserWindow({ width: 480, height: 860, minWidth: 360, minHeight: 600, backgroundColor: '#1a1a1a',
    webPreferences: { preload: path.join(__dirname, 'preload.js') } });
  w.webContents.setWindowOpenHandler(({ url }) => { disarida(url); return { action: 'deny' }; });
  w.webContents.on('will-navigate', (e, url) => { if (!url.startsWith('app://')) { e.preventDefault(); disarida(url); } });
  w.on('focus', () => sayfa('KDP.refresh'));
  w.loadURL('app://kodla/index.html');
});
app.on('window-all-closed', () => app.quit());
