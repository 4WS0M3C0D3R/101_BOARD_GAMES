(() => {
  const STORAGE_PREFIX = 'games101_runtime_v1_';
  const SPEED_MAP = {
    instant: { label: 'Instant', delayMs: 0, animMs: 0 },
    fast:    { label: 'Fast',    delayMs: 120, animMs: 120 },
    normal:  { label: 'Normal',  delayMs: 320, animMs: 260 },
    slow:    { label: 'Slow',    delayMs: 750, animMs: 520 }
  };

  function defaultConfig(gameId) {
    return {
      gameId,
      players: 2,
      seats: ['manual', 'auto', 'auto', 'auto'],
      speed: 'normal',
      animations: true,
      autoRoll: false,
      hints: true,
      theme: 'slate'
    };
  }

  function loadConfig(gameId) {
    const base = defaultConfig(gameId);
    try {
      const raw = localStorage.getItem(STORAGE_PREFIX + gameId);
      if (!raw) return base;
      const parsed = JSON.parse(raw);
      return {
        ...base,
        ...parsed,
        players: Math.min(4, Math.max(1, Number(parsed.players) || base.players)),
        seats: Array.isArray(parsed.seats)
          ? [0, 1, 2, 3].map(i => (parsed.seats[i] === 'auto' ? 'auto' : 'manual'))
          : base.seats,
        speed: SPEED_MAP[parsed.speed] ? parsed.speed : base.speed
      };
    } catch (_) {
      return base;
    }
  }

  function saveConfig(cfg) {
    try {
      localStorage.setItem(STORAGE_PREFIX + cfg.gameId, JSON.stringify(cfg));
    } catch (_) {}
  }

  function applyVisuals(cfg) {
    const sp = SPEED_MAP[cfg.speed] || SPEED_MAP.normal;
    const animDuration = cfg.animations ? sp.animMs : 0;
    document.documentElement.style.setProperty('--anim-ms', animDuration + 'ms');
    document.documentElement.dataset.anim = cfg.animations ? 'on' : 'off';
    document.documentElement.dataset.speed = cfg.speed;
    document.documentElement.dataset.theme = cfg.theme;

    const themes = {
      slate:    { bg: '#0f172a', panel: '#1e293b', border: '#334155', accent: '#38bdf8' },
      contrast: { bg: '#000000', panel: '#141414', border: '#525252', accent: '#facc15' },
      felt:     { bg: '#07261c', panel: '#0f3d2e', border: '#1f6f54', accent: '#34d399' }
    };
    const t = themes[cfg.theme] || themes.slate;
    const root = document.documentElement.style;
    root.setProperty('--bg', t.bg);
    root.setProperty('--panel', t.panel);
    root.setProperty('--border', t.border);
    root.setProperty('--accent', t.accent);
  }

  function dispatchConfig(cfg) {
    const sp = SPEED_MAP[cfg.speed] || SPEED_MAP.normal;
    const detail = {
      ...cfg,
      activeSeats: cfg.seats.slice(0, cfg.players),
      aiDelayMs: sp.delayMs,
      animMs: cfg.animations ? sp.animMs : 0
    };
    window.__GAME_RUNTIME_CONFIG__ = detail;
    window.dispatchEvent(new CustomEvent('game:config', { detail }));
  }

  function mountBar(gameId) {
    let cfg = loadConfig(gameId);
    applyVisuals(cfg);

    const style = document.createElement('style');
    style.textContent = `
      .rt-bar{width:100%;max-width:540px;background:var(--panel,#1e293b);border:1px solid var(--border,#334155);border-radius:12px;padding:10px;display:flex;flex-direction:column;gap:8px;font-size:0.8rem}
      .rt-row{display:flex;flex-wrap:wrap;gap:6px;align-items:center;justify-content:space-between}
      .rt-group{display:flex;flex-wrap:wrap;gap:6px;align-items:center}
      .rt-bar label{display:inline-flex;align-items:center;gap:4px;color:var(--muted,#94a3b8);font-weight:600}
      .rt-bar select,.rt-bar button{background:var(--bg,#0f172a);color:var(--text,#f1f5f9);border:1px solid var(--border,#334155);border-radius:7px;padding:5px 8px;font-size:0.78rem;font-weight:600;cursor:pointer}
      .rt-bar button.active{background:var(--accent,#38bdf8);color:#0f172a;border-color:var(--accent,#38bdf8)}
      html[data-anim="on"] .board * ,html[data-anim="on"] .card *{transition:transform var(--anim-ms,260ms) ease,background-color var(--anim-ms,260ms) ease,opacity var(--anim-ms,260ms) ease}
      html[data-anim="off"] *,html[data-anim="off"] *::before,html[data-anim="off"] *::after{transition:none !important;animation:none !important}
    `;
    document.head.appendChild(style);

    const bar = document.createElement('section');
    bar.className = 'rt-bar';
    bar.setAttribute('aria-label', 'Runtime Controls');
    bar.innerHTML = `
      <div class="rt-row">
        <div class="rt-group">
          <label>Players
            <select data-rt="players">
              <option value="1">1P</option>
              <option value="2">2P</option>
              <option value="3">3P</option>
              <option value="4">4P</option>
            </select>
          </label>
          <label>Speed
            <select data-rt="speed">
              <option value="instant">Instant</option>
              <option value="fast">Fast</option>
              <option value="normal">Normal</option>
              <option value="slow">Slow</option>
            </select>
          </label>
          <label>Theme
            <select data-rt="theme">
              <option value="slate">Slate</option>
              <option value="contrast">High Contrast</option>
              <option value="felt">Felt</option>
            </select>
          </label>
        </div>
        <div class="rt-group">
          <button type="button" data-rt="animToggle">Anim: ON</button>
          <button type="button" data-rt="hintsToggle">Hints: ON</button>
          <button type="button" data-rt="applyReset">Apply & Reset</button>
        </div>
      </div>
      <div class="rt-row" data-rt="seatsRow"></div>
    `;

    const anchor = document.querySelector('.hud') || document.querySelector('.card') || document.body.firstChild;
    if (anchor && anchor.parentNode) {
      anchor.parentNode.insertBefore(bar, anchor.nextSibling);
    } else {
      document.body.appendChild(bar);
    }

    const playersSel = bar.querySelector('[data-rt="players"]');
    const speedSel = bar.querySelector('[data-rt="speed"]');
    const themeSel = bar.querySelector('[data-rt="theme"]');
    const animBtn = bar.querySelector('[data-rt="animToggle"]');
    const hintsBtn = bar.querySelector('[data-rt="hintsToggle"]');
    const seatsRow = bar.querySelector('[data-rt="seatsRow"]');
    const applyResetBtn = bar.querySelector('[data-rt="applyReset"]');

    function renderSeats() {
      seatsRow.innerHTML = '';
      for (let i = 0; i < cfg.players; i++) {
        const lbl = document.createElement('label');
        lbl.textContent = `P${i + 1} `;
        const sel = document.createElement('select');
        sel.innerHTML = '<option value="manual">Manual</option><option value="auto">Auto (AI)</option>';
        sel.value = cfg.seats[i] || 'manual';
        sel.onchange = () => {
          cfg.seats[i] = sel.value;
          saveConfig(cfg);
          applyVisuals(cfg);
          dispatchConfig(cfg);
        };
        lbl.appendChild(sel);
        seatsRow.appendChild(lbl);
      }
    }

    function syncUI() {
      playersSel.value = String(cfg.players);
      speedSel.value = cfg.speed;
      themeSel.value = cfg.theme;
      animBtn.textContent = `Anim: ${cfg.animations ? 'ON' : 'OFF'}`;
      animBtn.classList.toggle('active', cfg.animations);
      hintsBtn.textContent = `Hints: ${cfg.hints ? 'ON' : 'OFF'}`;
      hintsBtn.classList.toggle('active', cfg.hints);
      renderSeats();
    }

    playersSel.onchange = () => {
      cfg.players = Number(playersSel.value);
      saveConfig(cfg);
      syncUI();
      dispatchConfig(cfg);
    };
    speedSel.onchange = () => {
      cfg.speed = speedSel.value;
      saveConfig(cfg);
      applyVisuals(cfg);
      dispatchConfig(cfg);
    };
    themeSel.onchange = () => {
      cfg.theme = themeSel.value;
      saveConfig(cfg);
      applyVisuals(cfg);
      dispatchConfig(cfg);
    };
    animBtn.onclick = () => {
      cfg.animations = !cfg.animations;
      saveConfig(cfg);
      applyVisuals(cfg);
      syncUI();
      dispatchConfig(cfg);
    };
    hintsBtn.onclick = () => {
      cfg.hints = !cfg.hints;
      saveConfig(cfg);
      syncUI();
      dispatchConfig(cfg);
    };
    applyResetBtn.onclick = () => {
      saveConfig(cfg);
      applyVisuals(cfg);
      dispatchConfig(cfg);
      window.dispatchEvent(new CustomEvent('game:reset', { detail: window.__GAME_RUNTIME_CONFIG__ }));
    };

    syncUI();
    dispatchConfig(cfg);
  }

  window.GameRuntime = { mountBar, loadConfig, saveConfig, SPEED_MAP };

  document.addEventListener('DOMContentLoaded', () => {
    const gid = document.body.dataset.gameId || (location.pathname.split('/').filter(Boolean).slice(-2, -1)[0]) || 'default';
    mountBar(gid);
  });
})();
