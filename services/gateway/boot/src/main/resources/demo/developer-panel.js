const STORAGE_KEY = 'commerce-demo-dev';
const TABS = ['log', 'stock', 'pg', 'admin', 'activity', 'seed'];
const DEFAULT_WIDTH = 360;
const MIN_WIDTH = 300;
const MAX_WIDTH = 640;
const SHOP_WIDTH = 520;
const $ = (id) => document.getElementById(id);

function clampWidth(width) {
  return Math.round(Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, width)));
}

function readPreferences() {
  try {
    return JSON.parse(localStorage.getItem(STORAGE_KEY)) ?? {};
  } catch {
    return {};
  }
}

export function createDeveloperPanel({ onStockTabVisibilityChange }) {
  const wide = matchMedia('(min-width: 900px)');
  const root = document.documentElement;
  const panel = $('dev-panel');
  const toggleButton = $('dev-toggle');
  const resizeHandle = $('dev-resize');
  let open = false;
  let desktopOpen = false;
  let tab = 'log';
  let width = DEFAULT_WIDTH;
  let stockTabVisible = false;

  function isDrawerOpen() {
    return open && !wide.matches;
  }

  function savePreferences() {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify({ open: desktopOpen, width, tab }));
    } catch {
      // 저장이 제한된 브라우저에서도 패널을 사용할 수 있다.
    }
  }

  function renderWidth() {
    root.style.setProperty('--dev-w', `max(${MIN_WIDTH}px, min(${width}px, 100vw - ${SHOP_WIDTH}px))`);
    resizeHandle.setAttribute('aria-valuenow', String(width));
  }

  function renderPanel() {
    root.classList.toggle('dev-open', open);
    const drawer = isDrawerOpen();
    document.querySelector('.site').inert = drawer;
    panel.inert = !open;
    if (drawer) {
      panel.setAttribute('role', 'dialog');
      panel.setAttribute('aria-modal', 'true');
      panel.setAttribute('aria-label', '개발 도구');
    } else {
      panel.removeAttribute('role');
      panel.removeAttribute('aria-modal');
      panel.removeAttribute('aria-label');
    }
    toggleButton.setAttribute('aria-expanded', String(open));
    for (const name of TABS) {
      const selected = name === tab;
      const tabButton = $(`tab-${name}`);
      tabButton.setAttribute('aria-selected', String(selected));
      tabButton.tabIndex = selected ? 0 : -1;
      $(`pane-${name}`).hidden = !selected;
    }
    if (open && tab === 'log') {
      const log = $('log');
      log.scrollTop = log.scrollHeight;
    }
    const stockVisible = open && tab === 'stock';
    if (stockVisible !== stockTabVisible) {
      stockTabVisible = stockVisible;
      onStockTabVisibilityChange(stockVisible);
    }
  }

  function setOpen(nextOpen) {
    const restoreFocus = !nextOpen && panel.contains(document.activeElement);
    open = nextOpen;
    if (wide.matches) desktopOpen = open;
    renderPanel();
    savePreferences();
    if (restoreFocus) toggleButton.focus({ preventScroll: true });
    if (open) requestAnimationFrame(() => {
      if (open) $(`tab-${tab}`).focus({ preventScroll: true });
    });
  }

  function closeDrawer() {
    if (isDrawerOpen()) setOpen(false);
  }

  function selectTab(name) {
    if (!TABS.includes(name)) return;
    tab = name;
    renderPanel();
    savePreferences();
  }

  function resize(nextWidth) {
    width = clampWidth(Math.min(nextWidth, innerWidth - SHOP_WIDTH));
    renderWidth();
  }

  function bindResize() {
    resizeHandle.addEventListener('pointerdown', (event) => {
      if (!event.isPrimary || event.button !== 0) return;
      resizeHandle.setPointerCapture(event.pointerId);
      root.classList.add('dev-drag');
    });
    resizeHandle.addEventListener('pointermove', (event) => {
      if (resizeHandle.hasPointerCapture(event.pointerId)) resize(innerWidth - event.clientX);
    });
    resizeHandle.addEventListener('lostpointercapture', () => {
      root.classList.remove('dev-drag');
      savePreferences();
    });
    resizeHandle.addEventListener('keydown', (event) => {
      const step = { ArrowLeft: 16, ArrowRight: -16 }[event.key];
      if (!step) return;
      event.preventDefault();
      resize(width + step);
      savePreferences();
    });
  }

  function syncViewport() {
    open = wide.matches && desktopOpen;
    renderPanel();
  }

  function init() {
    const saved = readPreferences();
    desktopOpen = saved.open === true;
    width = clampWidth(Number(saved.width) || DEFAULT_WIDTH);
    tab = TABS.includes(saved.tab) ? saved.tab : tab;
    renderWidth();
    syncViewport();
    requestAnimationFrame(() => requestAnimationFrame(() => root.classList.remove('dev-boot')));
    wide.addEventListener('change', syncViewport);
    bindResize();

    document.querySelector('.dev-tabs').addEventListener('keydown', (event) => {
      const step = { ArrowLeft: -1, ArrowRight: 1 }[event.key];
      if (!step) return;
      event.preventDefault();
      selectTab(TABS[(TABS.indexOf(tab) + step + TABS.length) % TABS.length]);
      $(`tab-${tab}`).focus();
    });
    document.addEventListener('keydown', (event) => {
      if (event.key === 'Escape' && isDrawerOpen()) {
        event.preventDefault();
        closeDrawer();
      }
    });
  }

  return {
    init,
    toggle: () => setOpen(!open),
    close: () => setOpen(false),
    closeDrawer,
    isDrawerOpen,
    selectTab,
  };
}
