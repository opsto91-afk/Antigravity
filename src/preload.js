'use strict';

const { contextBridge, ipcRenderer } = require('electron');

const subscribe = (channel, callback) => {
  if (typeof callback !== 'function') return () => {};

  const listener = (_event, payload) => callback(payload);
  ipcRenderer.on(channel, listener);
  return () => ipcRenderer.removeListener(channel, listener);
};

contextBridge.exposeInMainWorld('arenaDesktop', Object.freeze({
  navigate: (route) => ipcRenderer.invoke('arena:navigate', route),
  goBack: () => ipcRenderer.invoke('arena:back'),
  goForward: () => ipcRenderer.invoke('arena:forward'),
  reload: (hard = false) => ipcRenderer.invoke('arena:reload', Boolean(hard)),
  retry: () => ipcRenderer.invoke('arena:retry'),
  openInBrowser: () => ipcRenderer.invoke('arena:open-in-browser'),
  getState: () => ipcRenderer.invoke('arena:get-state'),
  onState: (callback) => subscribe('arena:state', callback),
  onNavigation: (callback) => subscribe('arena:navigation', callback),
  ready: () => ipcRenderer.send('shell:ready')
}));
