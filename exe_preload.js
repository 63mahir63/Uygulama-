/* APK'daki "Android" köprüsünün masaüstü karşılığı. Giriş ayarı yoksa hiç kurulmaz. */
const { contextBridge, ipcRenderer } = require('electron');
if (ipcRenderer.sendSync('ayarli')) {
  const g = (ad, ...a) => { ipcRenderer.send('kopru', ad, ...a); };
  contextBridge.exposeInMainWorld('Android', {
    masaustu: true,
    currentUser: () => ipcRenderer.sendSync('kullanici'),
    version: () => ipcRenderer.sendSync('surum'),
    googleLogin: () => g('googleLogin'),
    googleLogout: () => g('googleLogout'),
    deleteAccount: () => g('deleteAccount'),
    cloudPull: () => g('cloudPull'),
    cloudPush: (d, t) => g('cloudPush', String(d), String(t)),
    fs: (id, op, yol, json) => g('fs', String(id), String(op), String(yol), String(json)),
    openUrl: (u) => g('openUrl', String(u)),
    copy: (t) => g('copy', String(t)),
    saveFile: (n, t) => g('saveFile', String(n), String(t))
  });
}
