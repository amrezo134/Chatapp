// Chatapp للكمبيوتر: غلاف بسيط بيفتح نسخة الويب (دايمًا آخر نسخة) في نافذة مستقلة.
const { app, BrowserWindow, shell, Menu } = require("electron");
const path = require("path");
const URL_APP = "https://amrezo134.github.io/Chatapp/";

if (!app.requestSingleInstanceLock()) { app.quit(); }

let win;
function create() {
  Menu.setApplicationMenu(null);
  win = new BrowserWindow({
    width: 1100, height: 760, minWidth: 420, minHeight: 500, title: "Chatapp", autoHideMenuBar: true,
    webPreferences: { contextIsolation: true, nodeIntegration: false, sandbox: true }
  });
  win.loadURL(URL_APP);
  win.webContents.on("did-fail-load", (_e, code, _d, url, isMain) => { if (isMain && code !== -3 && url.startsWith(URL_APP)) win.loadFile(path.join(__dirname, "offline.html")); });
  // أي لينك برا التطبيق يتفتح في المتصفح العادي
  win.webContents.setWindowOpenHandler(({ url }) => { if (/^https?:/.test(url)) shell.openExternal(url); return { action: "deny" }; });
  win.webContents.on("will-navigate", (e, url) => { if (!url.startsWith(URL_APP) && !url.startsWith("file:")) { e.preventDefault(); if (/^https?:/.test(url)) shell.openExternal(url); } });
}
app.on("second-instance", () => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } });
app.whenReady().then(create);
app.on("window-all-closed", () => app.quit());
