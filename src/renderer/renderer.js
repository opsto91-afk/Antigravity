'use strict';

const statusEl = document.getElementById('connection-status');
const statusLabel = document.getElementById('connection-label');
const loadingScreen = document.getElementById('loading-screen');
const errorScreen = document.getElementById('error-screen');
const errorDescription = document.getElementById('error-description');
const backButton = document.querySelector('[data-action="back"]');
const forwardButton = document.querySelector('[data-action="forward"]');
const routeButtons = [...document.querySelectorAll('[data-route]')];

function applyState(payload = {}) {
  const status = ['ready', 'loading', 'error'].includes(payload.status)
    ? payload.status
    : 'loading';

  statusEl.dataset.status = status;
  statusLabel.textContent = status === 'ready'
    ? 'Connected'
    : status === 'error'
      ? 'Offline'
      : 'Connecting';

  loadingScreen.hidden = status !== 'loading';
  errorScreen.hidden = status !== 'error';
  if (status === 'error' && payload.detail) {
    errorDescription.textContent = payload.detail;
  }
}

function applyNavigation(payload = {}) {
  backButton.disabled = !payload.canGoBack;
  forwardButton.disabled = !payload.canGoForward;

  let activeRoute = '';
  try {
    const url = new URL(payload.url);
    if (url.hostname === 'arena.ai' || url.hostname.endsWith('.arena.ai')) {
      if (url.pathname === '/' || url.pathname === '') activeRoute = 'home';
      else if (url.pathname === '/agent' || url.pathname.startsWith('/agent/')) activeRoute = 'agent';
      else if (url.pathname === '/leaderboard' || url.pathname.startsWith('/leaderboard/')) activeRoute = 'leaderboard';
    }
  } catch {
    // Keep the quick links unselected while a page is still opening.
  }

  routeButtons.forEach((button) => {
    button.setAttribute('aria-current', button.dataset.route === activeRoute ? 'page' : 'false');
  });
}

async function runAction(action) {
  switch (action) {
    case 'back': return window.arenaDesktop.goBack();
    case 'forward': return window.arenaDesktop.goForward();
    case 'reload': return window.arenaDesktop.reload(false);
    case 'open-browser': return window.arenaDesktop.openInBrowser();
    default: return undefined;
  }
}

document.querySelectorAll('[data-action]').forEach((button) => {
  button.addEventListener('click', () => {
    void runAction(button.dataset.action);
  });
});

routeButtons.forEach((button) => {
  button.addEventListener('click', () => {
    void window.arenaDesktop.navigate(button.dataset.route);
  });
});

document.getElementById('retry-button').addEventListener('click', () => {
  void window.arenaDesktop.retry();
});

document.getElementById('open-browser-button').addEventListener('click', () => {
  void window.arenaDesktop.openInBrowser();
});

window.arenaDesktop.onState(applyState);
window.arenaDesktop.onNavigation(applyNavigation);

window.arenaDesktop.getState().then((state) => {
  applyState(state);
  applyNavigation(state.navigation);
}).catch(() => applyState({ status: 'error' }));

window.arenaDesktop.ready();
