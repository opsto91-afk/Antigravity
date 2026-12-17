'use strict';

const {
  app,
  BrowserWindow,
  Menu,
  WebContentsView,
  dialog,
  ipcMain,
  session,
  shell
} = require('electron');
const fs = require('node:fs');
const path = require('node:path');
const { pathToFileURL } = require('node:url');

const APP_TITLE = 'Arena Desktop';
const SESSION_PARTITION = 'persist:arena-desktop';
const TOOLBAR_HEIGHT = 64;
const ROUTES = Object.freeze({
  home: 'https://arena.ai/',
  agent: 'https://arena.ai/agent',
  leaderboard: 'https://arena.ai/leaderboard'
});

let mainWindow = null;
let arenaView = null;
let preferencesPath = null;
let currentState = { status: 'loading', detail: '' };
let lastKnownUrl = ROUTES.agent;
let remoteLoadFailed = false;

const hasSingleInstanceLock = app.requestSingleInstanceLock();
if (!hasSingleInstanceLock) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (!mainWindow || mainWindow.isDestroyed()) return;
    if (mainWindow.isMinimized()) mainWindow.restore();
    mainWindow.show();
    mainWindow.focus();
  });

  app.whenReady().then(() => {
    app.setAppUserModelId('ai.arena.desktop.unofficial');
    preferencesPath = path.join(app.getPath('userData'), 'preferences.json');
    configureArenaPermissions();
    installApplicationMenu();
    createWindow();

    app.on('activate', () => {
      if (BrowserWindow.getAllWindows().length === 0) createWindow();
    });
  }).catch((error) => {
    console.error('Could not start Arena Desktop:', error);
    app.quit();
  });
}

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});

function parseUrl(value) {
  try {
    return new URL(value);
  } catch {
    return null;
  }
}

function isArenaUrl(value) {
  const url = parseUrl(value);
  return Boolean(
    url &&
    url.protocol === 'https:' &&
    (url.hostname === 'arena.ai' || url.hostname.endsWith('.arena.ai'))
  );
}

function isKnownSignInUrl(value) {
  const url = parseUrl(value);
  if (!url || url.protocol !== 'https:') return false;

  const host = url.hostname.toLowerCase();
  const authHosts = [
    'accounts.google.com',
    'accounts.google.co.in',
    'oauth2.googleapis.com',
    'appleid.apple.com',
    'login.microsoftonline.com',
    'github.com'
  ];
  return authHosts.some((authHost) => host === authHost || host.endsWith(`.${authHost}`));
}

function isSafeExternalUrl(value) {
  const url = parseUrl(value);
  return Boolean(url && ['https:', 'http:', 'mailto:', 'tel:'].includes(url.protocol));
}

function pageLabel(value) {
  const url = parseUrl(value);
  if (!url || !isArenaUrl(value)) return 'Arena';
  if (url.pathname === '/agent' || url.pathname.startsWith('/agent/')) return 'Agent Mode';
  if (url.pathname === '/leaderboard' || url.pathname.startsWith('/leaderboard/')) return 'Leaderboard';
  return 'Arena';
}

function loadSavedUrl() {
  if (!preferencesPath) return ROUTES.agent;
  try {
    const saved = JSON.parse(fs.readFileSync(preferencesPath, 'utf8'));
    if (isArenaUrl(saved.lastUrl)) return saved.lastUrl;
  } catch {
    // A missing or malformed preference file just means we use Agent Mode.
  }
  return ROUTES.agent;
}

function rememberUrl(value) {
  if (!isArenaUrl(value)) return;
  lastKnownUrl = value;
  if (!preferencesPath) return;

  try {
    fs.mkdirSync(path.dirname(preferencesPath), { recursive: true });
    fs.writeFileSync(preferencesPath, JSON.stringify({ lastUrl: value }, null, 2), 'utf8');
  } catch (error) {
    console.warn('Could not save the last Arena page:', error.message);
  }
}

function sendToShell(channel, payload) {
  if (mainWindow && !mainWindow.isDestroyed() && !mainWindow.webContents.isDestroyed()) {
    mainWindow.webContents.send(channel, payload);
  }
}

function sendNavigationState() {
  const contents = arenaView && arenaView.webContents;
  if (!contents || contents.isDestroyed()) return;

  const url = contents.getURL();
  sendToShell('arena:navigation', {
    url,
    label: pageLabel(url),
    canGoBack: contents.canGoBack(),
    canGoForward: contents.canGoForward()
  });
}

function setRemoteState(status, detail = '') {
  currentState = { status, detail };
  sendToShell('arena:state', currentState);
}

function layoutArenaView() {
  if (!mainWindow || mainWindow.isDestroyed() || !arenaView) return;
  const [width, height] = mainWindow.getContentSize();
  arenaView.setBounds({
    x: 0,
    y: TOOLBAR_HEIGHT,
    width,
    height: Math.max(0, height - TOOLBAR_HEIGHT)
  });
}

function safeOpenExternal(value) {
  if (!isSafeExternalUrl(value)) return;
  shell.openExternal(value).catch((error) => {
    console.warn('Could not open external link:', error.message);
  });
}

function configureRemoteContents(contents) {
  contents.setWindowOpenHandler(({ url }) => {
    if (url === 'about:blank' || isArenaUrl(url) || isKnownSignInUrl(url)) {
      return {
        action: 'allow',
        overrideBrowserWindowOptions: {
          title: 'Sign in to Arena',
          width: 680,
          height: 780,
          minWidth: 480,
          minHeight: 520,
          autoHideMenuBar: true,
          backgroundColor: '#0c0d13',
          webPreferences: {
            partition: SESSION_PARTITION,
            nodeIntegration: false,
            contextIsolation: true,
            sandbox: true,
            webSecurity: true,
            allowRunningInsecureContent: false
          }
        }
      };
    }

    safeOpenExternal(url);
    return { action: 'deny' };
  });

  contents.on('will-navigate', (event, targetUrl) => {
    const url = parseUrl(targetUrl);
    if (!url || url.protocol !== 'https:') event.preventDefault();
  });

  contents.on('will-redirect', (event, targetUrl) => {
    const url = parseUrl(targetUrl);
    if (!url || url.protocol !== 'https:') event.preventDefault();
  });

  contents.on('did-create-window', (childWindow) => {
    childWindow.setMenu(null);
    childWindow.setMenuBarVisibility(false);
    configureRemoteContents(childWindow.webContents);
  });
}

function configureArenaPermissions() {
  const arenaSession = session.fromPartition(SESSION_PARTITION);
  arenaSession.setPermissionRequestHandler((requestingContents, permission, callback, details) => {
    const requestingUrl = details && details.requestingUrl
      ? details.requestingUrl
      : requestingContents.getURL();

    if (!isArenaUrl(requestingUrl)) {
      callback(false);
      return;
    }

    if (permission === 'clipboard-sanitized-write') {
      callback(true);
      return;
    }

    if (permission !== 'media' && permission !== 'notifications') {
      callback(false);
      return;
    }

    const mediaTypes = details && Array.isArray(details.mediaTypes) ? details.mediaTypes : [];
    const requestedMedia = [
      mediaTypes.includes('audio') ? 'microphone' : '',
      mediaTypes.includes('video') ? 'camera' : ''
    ].filter(Boolean).join(' and ');
    const permissionName = permission === 'notifications'
      ? 'send desktop notifications'
      : `use your ${requestedMedia || 'microphone or camera'}`;

    const options = {
      type: 'question',
      title: 'Arena permission request',
      message: `Allow Arena to ${permissionName}?`,
      detail: 'Access is only granted if you choose Allow.',
      buttons: ['Allow', 'Block'],
      defaultId: 1,
      cancelId: 1,
      noLink: true
    };

    const prompt = mainWindow && !mainWindow.isDestroyed()
      ? dialog.showMessageBox(mainWindow, options)
      : dialog.showMessageBox(options);

    prompt.then(({ response }) => callback(response === 0)).catch(() => callback(false));
  });
}

function createWindow() {
  const win = new BrowserWindow({
    width: 1360,
    height: 880,
    minWidth: 820,
    minHeight: 580,
    title: APP_TITLE,
    icon: path.join(__dirname, '..', 'assets', 'icon.png'),
    backgroundColor: '#0c0d13',
    show: false,
    autoHideMenuBar: false,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      nodeIntegration: false,
      contextIsolation: true,
      sandbox: true,
      webSecurity: true,
      allowRunningInsecureContent: false
    }
  });

  mainWindow = win;
  arenaView = new WebContentsView({
    webPreferences: {
      partition: SESSION_PARTITION,
      nodeIntegration: false,
      contextIsolation: true,
      sandbox: true,
      webSecurity: true,
      allowRunningInsecureContent: false,
      spellcheck: true
    }
  });
  arenaView.setBackgroundColor('#0c0d13');
  arenaView.setVisible(false);
  win.contentView.addChildView(arenaView);
  layoutArenaView();

  win.on('resize', layoutArenaView);
  win.on('enter-full-screen', layoutArenaView);
  win.on('leave-full-screen', layoutArenaView);
  win.on('closed', () => {
    if (mainWindow === win) {
      mainWindow = null;
      arenaView = null;
    }
  });

  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  const shellDocumentUrl = pathToFileURL(path.join(__dirname, 'renderer', 'index.html')).toString();
  win.webContents.on('will-navigate', (event, targetUrl) => {
    if (targetUrl !== shellDocumentUrl) event.preventDefault();
  });
  win.webContents.on('did-finish-load', () => {
    if (!win.isDestroyed()) win.show();
  });

  configureRemoteContents(arenaView.webContents);
  arenaView.webContents.on('did-start-navigation', (_event, _targetUrl, _isInPlace, isMainFrame) => {
    if (!isMainFrame) return;
    remoteLoadFailed = false;
    setRemoteState('loading');
  });
  arenaView.webContents.on('dom-ready', () => {
    if (!remoteLoadFailed && arenaView && !arenaView.webContents.isDestroyed()) arenaView.setVisible(true);
  });
  arenaView.webContents.on('did-finish-load', () => {
    if (remoteLoadFailed) return;
    if (arenaView && !arenaView.webContents.isDestroyed()) arenaView.setVisible(true);
    setRemoteState('ready');
    sendNavigationState();
  });
  arenaView.webContents.on('did-fail-load', (_event, errorCode, errorDescription, _validatedUrl, isMainFrame) => {
    if (!isMainFrame || errorCode === -3) return;
    remoteLoadFailed = true;
    if (arenaView && !arenaView.webContents.isDestroyed()) arenaView.setVisible(false);
    setRemoteState('error', friendlyNetworkError(errorCode, errorDescription));
  });
  arenaView.webContents.on('did-navigate', (_event, url) => {
    rememberUrl(url);
    win.setTitle(`${APP_TITLE} · ${pageLabel(url)}`);
    sendNavigationState();
  });
  arenaView.webContents.on('did-navigate-in-page', (_event, url, isMainFrame) => {
    if (!isMainFrame) return;
    rememberUrl(url);
    win.setTitle(`${APP_TITLE} · ${pageLabel(url)}`);
    sendNavigationState();
  });

  win.loadFile(path.join(__dirname, 'renderer', 'index.html')).catch((error) => {
    console.error('Could not load the app controls:', error);
    if (!win.isDestroyed()) win.show();
  });

  const startupUrl = loadSavedUrl();
  lastKnownUrl = startupUrl;
  remoteLoadFailed = false;
  arenaView.webContents.loadURL(startupUrl).catch((error) => {
    remoteLoadFailed = true;
    if (arenaView && !arenaView.webContents.isDestroyed()) arenaView.setVisible(false);
    setRemoteState('error', friendlyNetworkError(-1, error.message));
  });

  return win;
}

function friendlyNetworkError(errorCode, description) {
  const code = String(errorCode || '');
  if (code === '-106' || code === '-105' || code === '-118' || code === '-7') {
    return 'Arena could not be reached. Check your internet connection and try again.';
  }
  if (description && !/ERR_ABORTED/i.test(description)) {
    return 'Arena did not finish loading. Check your connection, then try again.';
  }
  return 'Check your internet connection, then try again.';
}

function navigateToRoute(route) {
  const destination = ROUTES[route];
  if (!destination || !arenaView || arenaView.webContents.isDestroyed()) return false;

  lastKnownUrl = destination;
  remoteLoadFailed = false;
  setRemoteState('loading');
  arenaView.setVisible(false);
  arenaView.webContents.loadURL(destination).catch((error) => {
    remoteLoadFailed = true;
    if (arenaView && !arenaView.webContents.isDestroyed()) arenaView.setVisible(false);
    setRemoteState('error', friendlyNetworkError(-1, error.message));
  });
  return true;
}

function retryLastPage() {
  if (!arenaView || arenaView.webContents.isDestroyed()) return false;
  const currentUrl = arenaView.webContents.getURL();
  const destination = isArenaUrl(currentUrl) ? currentUrl : lastKnownUrl;
  remoteLoadFailed = false;
  setRemoteState('loading');
  arenaView.setVisible(false);
  arenaView.webContents.loadURL(destination).catch((error) => {
    remoteLoadFailed = true;
    if (arenaView && !arenaView.webContents.isDestroyed()) arenaView.setVisible(false);
    setRemoteState('error', friendlyNetworkError(-1, error.message));
  });
  return true;
}

function openCurrentPageInBrowser() {
  if (!arenaView || arenaView.webContents.isDestroyed()) {
    safeOpenExternal(ROUTES.agent);
    return;
  }
  const url = arenaView.webContents.getURL();
  safeOpenExternal(isArenaUrl(url) ? url : lastKnownUrl);
}

function installIpcHandlers() {
  ipcMain.handle('arena:navigate', (_event, route) => navigateToRoute(route));
  ipcMain.handle('arena:back', () => {
    if (arenaView && arenaView.webContents.canGoBack()) arenaView.webContents.goBack();
  });
  ipcMain.handle('arena:forward', () => {
    if (arenaView && arenaView.webContents.canGoForward()) arenaView.webContents.goForward();
  });
  ipcMain.handle('arena:reload', (_event, hard) => {
    if (!arenaView || arenaView.webContents.isDestroyed()) return;
    if (hard) arenaView.webContents.reloadIgnoringCache();
    else arenaView.webContents.reload();
  });
  ipcMain.handle('arena:retry', () => retryLastPage());
  ipcMain.handle('arena:open-in-browser', () => openCurrentPageInBrowser());
  ipcMain.handle('arena:get-state', () => ({
    ...currentState,
    navigation: getNavigationSnapshot()
  }));
  ipcMain.on('shell:ready', (event) => {
    if (!mainWindow || event.sender !== mainWindow.webContents) return;
    event.sender.send('arena:state', currentState);
    event.sender.send('arena:navigation', getNavigationSnapshot());
  });
}

function getNavigationSnapshot() {
  const contents = arenaView && arenaView.webContents;
  if (!contents || contents.isDestroyed()) {
    return { url: '', label: 'Arena', canGoBack: false, canGoForward: false };
  }
  const url = contents.getURL();
  return {
    url,
    label: pageLabel(url),
    canGoBack: contents.canGoBack(),
    canGoForward: contents.canGoForward()
  };
}

function zoomBy(amount) {
  if (!arenaView || arenaView.webContents.isDestroyed()) return;
  const current = arenaView.webContents.getZoomFactor();
  arenaView.webContents.setZoomFactor(Math.max(0.5, Math.min(2, current + amount)));
}

function installApplicationMenu() {
  const isMac = process.platform === 'darwin';
  const template = [];

  if (isMac) {
    template.push({
      label: app.name,
      submenu: [
        { role: 'about' },
        { type: 'separator' },
        { role: 'services' },
        { type: 'separator' },
        { role: 'hide' },
        { role: 'hideOthers' },
        { role: 'unhide' },
        { type: 'separator' },
        { role: 'quit' }
      ]
    });
  }

  template.push({
    label: 'Arena',
    submenu: [
      { label: 'Arena Home', accelerator: 'CmdOrCtrl+1', click: () => navigateToRoute('home') },
      { label: 'Agent Mode', accelerator: 'CmdOrCtrl+2', click: () => navigateToRoute('agent') },
      { label: 'Leaderboard', accelerator: 'CmdOrCtrl+3', click: () => navigateToRoute('leaderboard') },
      { type: 'separator' },
      { label: 'Open Current Page in Browser', click: openCurrentPageInBrowser },
      { type: 'separator' },
      { role: 'quit' }
    ]
  });

  template.push({
    label: 'Navigate',
    submenu: [
      { label: 'Back', accelerator: 'Alt+Left', click: () => arenaView?.webContents.canGoBack() && arenaView.webContents.goBack() },
      { label: 'Forward', accelerator: 'Alt+Right', click: () => arenaView?.webContents.canGoForward() && arenaView.webContents.goForward() },
      { type: 'separator' },
      { label: 'Reload', accelerator: 'CmdOrCtrl+R', click: () => arenaView?.webContents.reload() },
      { label: 'Reload Without Cache', accelerator: 'CmdOrCtrl+Shift+R', click: () => arenaView?.webContents.reloadIgnoringCache() }
    ]
  });

  template.push({
    label: 'View',
    submenu: [
      { label: 'Zoom In', accelerator: 'CmdOrCtrl+=', click: () => zoomBy(0.1) },
      { label: 'Zoom Out', accelerator: 'CmdOrCtrl+-', click: () => zoomBy(-0.1) },
      { label: 'Reset Zoom', accelerator: 'CmdOrCtrl+0', click: () => arenaView?.webContents.setZoomFactor(1) },
      { type: 'separator' },
      { role: 'togglefullscreen' }
    ]
  });

  template.push({
    label: 'Help',
    submenu: [
      { label: 'Arena website', click: () => safeOpenExternal(ROUTES.home) },
      {
        label: 'About Arena Desktop',
        click: () => dialog.showMessageBox(mainWindow, {
          type: 'info',
          title: 'About Arena Desktop',
          message: 'Arena Desktop',
          detail: 'An unofficial app window for the Arena website. Not affiliated with or endorsed by Arena.',
          buttons: ['OK']
        })
      }
    ]
  });

  Menu.setApplicationMenu(Menu.buildFromTemplate(template));
}

installIpcHandlers();
