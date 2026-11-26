/* Generado automáticamente por web/build.py desde web/src/js/ — no editar manualmente. */
(() => {
  "use strict";

  const factories = Object.create(null);
  const instances = Object.create(null);

  const Studio = {
    define(id, factory) {
      factories[id] = factory;
    },
    use(id) {
      if (!(id in instances)) {
        if (!factories[id]) {
          throw new Error("Módulo no encontrado: " + id);
        }
        instances[id] = factories[id](Studio.use);
      }
      return instances[id];
    },
  };

  /* === core/dom.js === */
Studio.define("core/dom", () => {
  const $ = (id) => document.getElementById(id);

  function fmtBytes(bytes) {
    if (!bytes) return "0 B";
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
  }

  function fmtTime(seconds) {
    const safe = Math.max(0, Number(seconds) || 0);
    if (safe < 60) return `${safe.toFixed(1)}s`;
    const mins = Math.floor(safe / 60);
    const rem = safe - mins * 60;
    return `${mins}:${rem.toFixed(1).padStart(4, "0")}`;
  }

  function escapeHtml(text) {
    return String(text ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function wireDropzone(zoneEl, inputEl, onFile) {
    if (!zoneEl || !inputEl) return;
    zoneEl.addEventListener("dragover", (e) => {
      e.preventDefault();
      zoneEl.classList.add("dragover");
    });
    zoneEl.addEventListener("dragleave", () => {
      zoneEl.classList.remove("dragover");
    });
    zoneEl.addEventListener("drop", (e) => {
      e.preventDefault();
      zoneEl.classList.remove("dragover");
      if (e.dataTransfer.files && e.dataTransfer.files[0]) {
        onFile(e.dataTransfer.files[0]);
      }
    });
    inputEl.addEventListener("change", () => {
      if (inputEl.files && inputEl.files[0]) {
        onFile(inputEl.files[0]);
        inputEl.value = "";
      }
    });
  }

  function setButtonLoading(btn, loading, loadingLabel) {
    if (!btn) return;
    if (loading) {
      if (!btn.dataset.origLabel) {
        btn.dataset.origLabel = btn.textContent;
      }
      btn.disabled = true;
      btn.classList.add("is-loading");
      if (loadingLabel) btn.textContent = loadingLabel;
    } else {
      btn.classList.remove("is-loading");
      if (btn.dataset.origLabel) {
        btn.textContent = btn.dataset.origLabel;
        delete btn.dataset.origLabel;
      }
      btn.disabled = false;
    }
  }

  return { $, fmtBytes, fmtTime, escapeHtml, wireDropzone, setButtonLoading };
});

  /* === core/toast.js === */
Studio.define("core/toast", (use) => {
  const { $ } = use("core/dom");
  let timerId = null;

  function showToast(msg, isError = false) {
    const el = $("toast");
    if (!el) return;
    el.textContent = msg;
    el.className = isError ? "toast error visible" : "toast visible";
    clearTimeout(timerId);
    timerId = setTimeout(() => {
      el.classList.remove("visible");
    }, 4500);
  }

  return { showToast };
});

  /* === core/busy.js === */
Studio.define("core/busy", (use) => {
  const { $ } = use("core/dom");
  let tickTimer = null;
  let startedAt = 0;

  function showBusy({ title = "Procesando...", steps = [], hint = "No cierres la app mientras termina." } = {}) {
    const overlay = $("busyOverlay");
    const titleEl = $("busyTitle");
    const stepEl = $("busyStep");
    const timerEl = $("busyTimer");
    const hintEl = $("busyHint");
    if (!overlay) return;

    clearInterval(tickTimer);
    startedAt = Date.now();
    const list = Array.isArray(steps) && steps.length ? steps : ["Trabajando..."];

    if (titleEl) titleEl.textContent = title;
    if (stepEl) stepEl.textContent = list[0];
    if (timerEl) timerEl.textContent = "0s";
    if (hintEl) hintEl.textContent = hint;

    overlay.classList.remove("hidden");

    tickTimer = setInterval(() => {
      const secs = Math.floor((Date.now() - startedAt) / 1000);
      if (timerEl) timerEl.textContent = `${secs}s`;
      if (stepEl && list.length > 1) {
        const idx = Math.min(list.length - 1, Math.floor(secs / 3));
        stepEl.textContent = list[idx];
      }
    }, 500);
  }

  function hideBusy() {
    clearInterval(tickTimer);
    tickTimer = null;
    $("busyOverlay")?.classList.add("hidden");
  }

  return { showBusy, hideBusy };
});

  /* === core/api.js === */
Studio.define("core/api", () => {
  async function apiJson(url, opts = {}) {
    const res = await fetch(url, opts);
    const data = await res.json();
    if (!res.ok) throw new Error(data.error || `Error ${res.status}`);
    return data;
  }

  async function uploadFile(file, kind = "") {
    const kindParam = kind ? `&kind=${encodeURIComponent(kind)}` : "";
    const url = `/api/upload?filename=${encodeURIComponent(file.name)}${kindParam}`;
    const res = await fetch(url, { method: "POST", body: file });
    const data = await res.json();
    if (!res.ok) throw new Error(data.error || "Error al subir el archivo");
    return data;
  }

  return { apiJson, uploadFile };
});

  /* === components/themeToggle.js === */
Studio.define("components/themeToggle", (use) => {
  const { $ } = use("core/dom");
  const STORAGE_KEY = "wa_studio_theme";

  const MOON_ICON = `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/></svg>`;
  const SUN_ICON = `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2"/><path d="M12 20v2"/><path d="m4.93 4.93 1.41 1.41"/><path d="m17.66 17.66 1.41 1.41"/><path d="M2 12h2"/><path d="M20 12h2"/><path d="m6.34 17.66-1.41 1.41"/><path d="m19.07 4.93-1.41 1.41"/></svg>`;

  function getCurrentTheme() {
    return document.documentElement.dataset.theme === "dark" ? "dark" : "light";
  }

  function applyTheme(theme, persist = false) {
    const next = theme === "dark" ? "dark" : "light";
    document.documentElement.dataset.theme = next;
    try {
      window.AndroidUi?.setTheme?.(next);
    } catch {
      // ignore
    }
    if (persist) {
      try {
        localStorage.setItem(STORAGE_KEY, next);
      } catch {
        // ignore
      }
    }
    const btn = $("btnThemeToggle");
    const iconEl = $("themeToggleIcon");
    const labelEl = $("themeToggleLabel");
    if (iconEl) iconEl.innerHTML = next === "dark" ? SUN_ICON : MOON_ICON;
    if (labelEl) labelEl.textContent = next === "dark" ? "Claro" : "Oscuro";
    if (btn) btn.setAttribute("aria-pressed", next === "dark" ? "true" : "false");
  }

  function initThemeToggle() {
    applyTheme(getCurrentTheme(), false);
    const btn = $("btnThemeToggle");
    if (btn) {
      btn.addEventListener("click", () => {
        const next = getCurrentTheme() === "dark" ? "light" : "dark";
        applyTheme(next, true);
      });
    }
  }

  return { initThemeToggle, applyTheme, getCurrentTheme };
});

  /* === components/tabs.js === */
Studio.define("components/tabs", (use) => {
  const { $ } = use("core/dom");

  function initTabs({ onEnter, onLeave } = {}) {
    const buttons = Array.from(document.querySelectorAll(".tab"));
    const panels = Array.from(document.querySelectorAll(".panel"));

    function activate(tabId) {
      const prevBtn = buttons.find((b) => b.classList.contains("active"));
      const prevId = prevBtn ? prevBtn.dataset.tab : null;
      if (prevId === tabId) return;

      if (prevId && typeof onLeave === "function") {
        onLeave(prevId);
      }

      buttons.forEach((b) => {
        const active = b.dataset.tab === tabId;
        b.classList.toggle("active", active);
        b.setAttribute("aria-selected", active ? "true" : "false");
      });

      panels.forEach((p) => {
        p.classList.toggle("active", p.id === tabId);
      });

      if (typeof onEnter === "function") {
        onEnter(tabId);
      }
    }

    buttons.forEach((btn) => {
      btn.addEventListener("click", () => activate(btn.dataset.tab));
    });

    return { activate };
  }

  return { initTabs };
});

  /* === components/resultCard.js === */
Studio.define("components/resultCard", (use) => {
  const { fmtBytes, escapeHtml } = use("core/dom");

  function renderResultCard(container, item, { onSendWa } = {}) {
    const bust = Date.now();
    const dims = item.webp_width && item.webp_height ? `${item.webp_width}×${item.webp_height}` : "512×512";
    const okSize = item.webp_size <= 500 * 1024;
    const okExtended = item.webp_size <= 960 * 1024;
    const statusLabel = okSize ? "Listo" : okExtended ? "Listo (extendido)" : "Archivo grande";

    container.classList.remove("hidden");
    container.innerHTML = `
      <strong>Sticker generado (${Number(item.duration).toFixed(1)}s) · ${escapeHtml(dims)} · ${fmtBytes(item.webp_size)} (${statusLabel})</strong>
      <div class="result-media">
        <div>
          <div class="muted">Sticker WebP (${fmtBytes(item.webp_size)} · ${escapeHtml(item.webp_frames || "?")} frames)</div>
          <img src="/files/salida/${encodeURIComponent(item.webp_file)}?t=${bust}" alt="Sticker WebP" />
        </div>
        <div>
          <div class="muted">Audio OGG (${fmtBytes(item.ogg_size)})</div>
          <audio src="/files/salida/${encodeURIComponent(item.ogg_file)}?t=${bust}" controls preload="auto" style="width:100%;margin-top:12px;"></audio>
        </div>
      </div>
      <div class="actions-inline">
        <button type="button" class="btn-primary btn-sm btn-send-wa">Enviar con audio</button>
        <a href="/files/salida/${encodeURIComponent(item.webp_file)}?download=1"><button type="button" class="btn-secondary btn-sm">WebP</button></a>
        <a href="/files/salida/${encodeURIComponent(item.ogg_file)}?download=1"><button type="button" class="btn-secondary btn-sm">OGG</button></a>
      </div>
    `;

    const waBtn = container.querySelector(".btn-send-wa");
    if (waBtn && typeof onSendWa === "function") {
      waBtn.addEventListener("click", (e) => onSendWa(item.id, e.currentTarget));
    }
  }

  return { renderResultCard };
});

  /* === components/videoTimeline.js === */
Studio.define("components/videoTimeline", (use) => {
  const { fmtTime } = use("core/dom");

  const MAX_STICKER_DURATION = 20.0;
  const MIN_STICKER_DURATION = 0.3;

  class VideoTimeline {
    constructor(mountEl, videoEl, { onChange = null, maxDuration = MAX_STICKER_DURATION } = {}) {
      this.mountEl = mountEl;
      this.videoEl = videoEl;
      this.onChange = onChange;
      this.maxDuration = Math.max(1.0, Number(maxDuration) || MAX_STICKER_DURATION);

      this.videoDuration = 0;
      this.start = 0;
      this.end = 0;
      this.loop = true;
      this.muted = false;
      this.isPlaying = false;

      this.dragMode = null;
      this.dragOffsetSec = 0;
      this.dragRangeLen = 0;
      this.rafId = null;
      this.filmstripGen = 0;
      this.lastSeekAt = 0;

      this._buildDom();
      this._wireEvents();
    }

    _buildDom() {
      this.mountEl.innerHTML = `
        <div class="vtimeline" data-role="root">
          <div class="vtimeline-bar">
            <div class="vtimeline-play-group">
              <button type="button" class="btn-secondary btn-sm vtimeline-btn-play" data-role="playBtn">
                Reproducir
              </button>
              <span class="vtimeline-play-clock" data-role="playClock">0.0s / 0.0s</span>
            </div>
            <div class="vtimeline-toggles">
              <button type="button" class="btn-ghost btn-sm btn-toggle is-active" data-role="loopBtn" aria-pressed="true">Bucle</button>
              <button type="button" class="btn-ghost btn-sm btn-toggle" data-role="muteBtn" aria-pressed="false">Silenciar</button>
            </div>
          </div>

          <div class="vtimeline-ruler" data-role="ruler"></div>

          <div class="vtimeline-track" data-role="track">
            <div class="vtimeline-clip">
              <canvas class="vtimeline-filmstrip" data-role="filmstrip"></canvas>
              <div class="vtimeline-mask vtimeline-mask-left" data-role="maskLeft"></div>
              <div class="vtimeline-mask vtimeline-mask-right" data-role="maskRight"></div>
            </div>

            <div class="vtimeline-selection" data-role="selection" title="Arrastra para mover el intervalo"></div>

            <div class="vtimeline-playhead" data-role="playhead"></div>

            <div class="vtimeline-handle handle-start" data-role="handleStart" tabindex="0" role="slider" aria-label="Inicio del fragmento">
              <span class="vtimeline-tooltip" data-role="tipStart">0.0s</span>
            </div>

            <div class="vtimeline-handle handle-end" data-role="handleEnd" tabindex="0" role="slider" aria-label="Final del fragmento">
              <span class="vtimeline-tooltip" data-role="tipEnd">5.0s</span>
            </div>
          </div>

          <div class="vtimeline-stats">
            <div class="vtimeline-stat">
              <span class="vtimeline-stat-label">Inicio</span>
              <span class="vtimeline-stat-value" data-role="statStart">0.00 s</span>
            </div>
            <div class="vtimeline-stat">
              <span class="vtimeline-stat-label">Final</span>
              <span class="vtimeline-stat-value" data-role="statEnd">5.00 s</span>
            </div>
            <div class="vtimeline-stat vtimeline-stat-duration">
              <span class="vtimeline-stat-label">Duración</span>
              <span class="vtimeline-stat-value" data-role="statDur">5.00 s</span>
            </div>
          </div>

          <div class="vtimeline-alert hidden" data-role="alert" role="alert"></div>
        </div>
      `;

      const q = (role) => this.mountEl.querySelector(`[data-role="${role}"]`);
      this.els = {
        root: q("root"),
        playBtn: q("playBtn"),
        playClock: q("playClock"),
        loopBtn: q("loopBtn"),
        muteBtn: q("muteBtn"),
        ruler: q("ruler"),
        track: q("track"),
        filmstrip: q("filmstrip"),
        maskLeft: q("maskLeft"),
        maskRight: q("maskRight"),
        selection: q("selection"),
        playhead: q("playhead"),
        handleStart: q("handleStart"),
        handleEnd: q("handleEnd"),
        tipStart: q("tipStart"),
        tipEnd: q("tipEnd"),
        statStart: q("statStart"),
        statEnd: q("statEnd"),
        statDur: q("statDur"),
        alert: q("alert"),
      };
    }

    _wireEvents() {
      this.els.playBtn.addEventListener("click", () => this.togglePlay());

      this.els.loopBtn.addEventListener("click", () => {
        this.loop = !this.loop;
        this.els.loopBtn.classList.toggle("is-active", this.loop);
        this.els.loopBtn.setAttribute("aria-pressed", this.loop ? "true" : "false");
      });

      this.els.muteBtn.addEventListener("click", () => {
        this.muted = !this.muted;
        this.videoEl.muted = this.muted;
        this.els.muteBtn.classList.toggle("is-active", this.muted);
        this.els.muteBtn.setAttribute("aria-pressed", this.muted ? "true" : "false");
        this.els.muteBtn.textContent = this.muted ? "Con sonido" : "Silenciar";
      });

      if (this.videoEl) {
        this.videoEl.dataset.clickable = "true";
        this.videoEl.addEventListener("click", () => {
          if (this.videoDuration > 0) this.togglePlay();
        });
        this.videoEl.addEventListener("timeupdate", () => this._enforceBounds());
        this.videoEl.addEventListener("ended", () => this._handleFragmentBoundary());
        this.videoEl.addEventListener("play", () => {
          this.isPlaying = true;
          this._syncPlayUi();
          this._startMonitor();
        });
        this.videoEl.addEventListener("pause", () => {
          this.isPlaying = false;
          this._syncPlayUi();
          this._stopMonitor();
        });
      }

      const startDrag = (mode, e) => {
        if (!this.videoDuration) return;
        e.preventDefault();
        e.stopPropagation();
        this.pause();
        this.dragMode = mode;

        const sec = this._clientXToSec(e.clientX);
        if (mode === "range") {
          this.dragOffsetSec = sec - this.start;
          this.dragRangeLen = this.end - this.start;
          this.els.selection.classList.add("is-dragging");
        } else if (mode === "start") {
          this.els.handleStart.classList.add("is-active");
        } else if (mode === "end") {
          this.els.handleEnd.classList.add("is-active");
        }

        if (this.els.track.setPointerCapture) {
          try {
            this.els.track.setPointerCapture(e.pointerId);
          } catch {
            // ignore
          }
        }
      };

      this.els.handleStart.addEventListener("pointerdown", (e) => startDrag("start", e));
      this.els.handleEnd.addEventListener("pointerdown", (e) => startDrag("end", e));
      this.els.selection.addEventListener("pointerdown", (e) => {
        this._rangeDownX = e.clientX;
        this._rangeMoved = false;
        startDrag("range", e);
      });

      this.els.track.addEventListener("pointerdown", (e) => {
        if (!this.videoDuration || this.dragMode) return;
        this.pause();
        const t = this._clientXToSec(e.clientX);
        if (t >= this.start && t <= this.end) {
          this._seekPreview(t, true);
        } else if (t < this.start) {
          const nextEnd = Math.min(this.end, t + this.maxDuration);
          this.setRange(t, nextEnd, { seekTo: "start" });
        } else {
          const nextStart = Math.max(this.start, t - this.maxDuration);
          this.setRange(nextStart, t, { seekTo: "end" });
        }
      });

      this.els.track.addEventListener("pointermove", (e) => {
        if (!this.dragMode) return;
        const sec = this._clientXToSec(e.clientX);

        if (this.dragMode === "start") {
          const minStart = Math.max(0, this.end - this.maxDuration);
          const maxStart = Math.max(minStart, this.end - MIN_STICKER_DURATION);
          const nextStart = this._clamp(sec, minStart, maxStart);
          this.setRange(nextStart, this.end, { seekTo: "start" });
        } else if (this.dragMode === "end") {
          const minEnd = Math.min(this.videoDuration, this.start + MIN_STICKER_DURATION);
          const maxEnd = Math.min(this.videoDuration, this.start + this.maxDuration);
          const nextEnd = this._clamp(sec, minEnd, maxEnd);
          this.setRange(this.start, nextEnd, { seekTo: "end" });
        } else if (this.dragMode === "range") {
          if (Math.abs(e.clientX - this._rangeDownX) > 3) {
            this._rangeMoved = true;
          }
          const len = Math.min(this.dragRangeLen, this.maxDuration);
          const maxStart = Math.max(0, this.videoDuration - len);
          const nextStart = this._clamp(sec - this.dragOffsetSec, 0, maxStart);
          this.setRange(nextStart, Math.min(this.videoDuration, nextStart + len), { seekTo: "start" });
        }
      });

      const endDrag = (e) => {
        if (!this.dragMode) return;
        const wasRangeClick = this.dragMode === "range" && !this._rangeMoved;
        const sec = this._clientXToSec(e.clientX);
        this.dragMode = null;
        this.els.selection.classList.remove("is-dragging");
        this.els.handleStart.classList.remove("is-active");
        this.els.handleEnd.classList.remove("is-active");
        if (wasRangeClick) {
          const clamped = this._clamp(sec, this.start, this.end);
          this._seekPreview(clamped, true);
        }
      };

      this.els.track.addEventListener("pointerup", endDrag);
      this.els.track.addEventListener("pointercancel", endDrag);

      const handleKey = (which, e) => {
        if (!this.videoDuration) return;
        if (e.key !== "ArrowLeft" && e.key !== "ArrowRight") return;
        e.preventDefault();
        this.pause();
        const step = e.shiftKey ? 1.0 : 0.1;
        const delta = e.key === "ArrowRight" ? step : -step;
        if (which === "start") {
          const minStart = Math.max(0, this.end - this.maxDuration);
          const maxStart = Math.max(minStart, this.end - MIN_STICKER_DURATION);
          const nextStart = this._clamp(this.start + delta, minStart, maxStart);
          this.setRange(nextStart, this.end, { seekTo: "start" });
        } else {
          const minEnd = Math.min(this.videoDuration, this.start + MIN_STICKER_DURATION);
          const maxEnd = Math.min(this.videoDuration, this.start + this.maxDuration);
          const nextEnd = this._clamp(this.end + delta, minEnd, maxEnd);
          this.setRange(this.start, nextEnd, { seekTo: "end" });
        }
      };

      this.els.handleStart.addEventListener("keydown", (e) => handleKey("start", e));
      this.els.handleEnd.addEventListener("keydown", (e) => handleKey("end", e));
    }

    _clamp(val, min, max) {
      return Math.min(max, Math.max(min, val));
    }

    _round2(val) {
      return Math.round(val * 100) / 100;
    }

    _clientXToSec(clientX) {
      const rect = this.els.track.getBoundingClientRect();
      if (!rect.width) return 0;
      const ratio = this._clamp((clientX - rect.left) / rect.width, 0, 1);
      return ratio * this.videoDuration;
    }

    _seekPreview(sec, immediate = false) {
      if (!this.videoEl || !this.videoDuration) return;
      const now = performance.now();
      const target = this._clamp(sec, 0, this.videoDuration);
      if (immediate || now - this.lastSeekAt >= 45) {
        this.lastSeekAt = now;
        try {
          this.videoEl.currentTime = target;
        } catch {
          // ignore if video metadata is still loading
        }
      }
      this._renderPlayhead(target);
    }

    setVideo(videoUrl, durationSec) {
      this.pause();
      this.videoDuration = Math.max(MIN_STICKER_DURATION, Number(durationSec) || 5.0);
      this.start = 0;
      this.end = this._round2(Math.min(5.0, this.videoDuration));
      if (this.end - this.start < MIN_STICKER_DURATION) {
        this.end = this.videoDuration;
      }

      this.mountEl.classList.remove("hidden");
      this._renderRuler();
      this._renderState();
      this._seekPreview(this.start, true);
      this._syncPlayUi();
      this._generateFilmstrip(videoUrl);
      this._emitChange();
    }

    clear() {
      this.pause();
      this.filmstripGen += 1;
      this.videoDuration = 0;
      this.start = 0;
      this.end = 0;
      this.mountEl.classList.add("hidden");
      this.els.filmstrip.classList.remove("loaded");
    }

    setMaxDuration(sec) {
      const nextMax = Math.max(1.0, Number(sec) || MAX_STICKER_DURATION);
      this.maxDuration = nextMax;
      if (this.videoDuration > 0) {
        this._renderState();
        this._emitChange();
      }
    }

    setRange(nextStart, nextEnd, { seekTo = null } = {}) {
      if (!this.videoDuration) return;
      const minGap = Math.min(MIN_STICKER_DURATION, this.videoDuration);
      let s = this._clamp(this._round2(nextStart), 0, Math.max(0, this.videoDuration - minGap));
      let e = this._clamp(this._round2(nextEnd), Math.min(this.videoDuration, s + minGap), this.videoDuration);
      if (this._round2(e - s) > this.maxDuration) {
        if (seekTo === "start") {
          s = Math.max(0, this._round2(e - this.maxDuration));
        } else {
          e = Math.min(this.videoDuration, this._round2(s + this.maxDuration));
        }
      }
      if (e - s < minGap) {
        e = Math.min(this.videoDuration, this._round2(s + minGap));
      }

      this.start = s;
      this.end = e;
      this._renderState();

      if (seekTo === "start") {
        this._seekPreview(this.start);
      } else if (seekTo === "end") {
        this._seekPreview(this.end);
      } else {
        this._renderPlayhead(this._clamp(this.videoEl.currentTime || this.start, this.start, this.end));
      }

      this._emitChange();
    }

    getSelection() {
      const duration = Math.max(0, this._round2(this.end - this.start));
      const hundredths = Math.round((this.end - this.start) * 100);
      const maxHundredths = Math.round(this.maxDuration * 100);
      const minHundredths = Math.round(Math.min(MIN_STICKER_DURATION, this.videoDuration || MIN_STICKER_DURATION) * 100);
      const isOverLimit = hundredths > maxHundredths;
      const isValid = this.videoDuration > 0 && !isOverLimit && hundredths >= minHundredths;

      return {
        start: this.start,
        end: this.end,
        duration,
        isOverLimit,
        isValid,
      };
    }

    playFragment() {
      if (!this.videoEl || !this.videoDuration) return;
      const cur = this.videoEl.currentTime;
      if (Number.isNaN(cur) || cur < this.start - 0.02 || cur >= this.end - 0.04) {
        this.videoEl.currentTime = this.start;
      }
      this.videoEl.muted = this.muted;
      this.videoEl.play().catch(() => {});
    }

    pause() {
      this._stopMonitor();
      if (this.videoEl && !this.videoEl.paused) {
        this.videoEl.pause();
      }
      this.isPlaying = false;
      this._syncPlayUi();
    }

    togglePlay() {
      if (this.isPlaying) {
        this.pause();
      } else {
        this.playFragment();
      }
    }

    _startMonitor() {
      this._stopMonitor();
      const tick = () => {
        if (!this.isPlaying) return;
        this._enforceBounds();
        this.rafId = requestAnimationFrame(tick);
      };
      this.rafId = requestAnimationFrame(tick);
    }

    _stopMonitor() {
      if (this.rafId !== null) {
        cancelAnimationFrame(this.rafId);
        this.rafId = null;
      }
    }

    _enforceBounds() {
      if (!this.videoEl || !this.videoDuration) return;
      const cur = this.videoEl.currentTime;
      if (this.isPlaying) {
        if (cur < this.start - 0.05) {
          this.videoEl.currentTime = this.start;
        } else if (cur >= this.end - 0.02 || this.videoEl.ended) {
          this._handleFragmentBoundary();
          return;
        }
      }
      this._renderPlayhead(this._clamp(cur, this.start, this.end));
    }

    _handleFragmentBoundary() {
      if (!this.videoEl) return;
      if (this.loop && this.isPlaying) {
        this.videoEl.currentTime = this.start;
        if (this.videoEl.paused) {
          this.videoEl.play().catch(() => {});
        }
        this._renderPlayhead(this.start);
      } else {
        this.pause();
        this.videoEl.currentTime = this.start;
        this._renderPlayhead(this.start);
      }
    }

    _syncPlayUi() {
      this.els.playBtn.textContent = this.isPlaying ? "Pausar" : "Reproducir";
    }

    _renderRuler() {
      const total = this.videoDuration;
      const ticks = 5;
      const labels = [];
      for (let i = 0; i <= ticks; i += 1) {
        const t = (total * i) / ticks;
        labels.push(`<span>${fmtTime(t)}</span>`);
      }
      this.els.ruler.innerHTML = labels.join("");
    }

    _renderState() {
      const total = this.videoDuration || 1;
      const leftPct = (this.start / total) * 100;
      const rightPct = (this.end / total) * 100;
      const widthPct = Math.max(0, rightPct - leftPct);

      this.els.maskLeft.style.width = `${leftPct}%`;
      this.els.maskRight.style.width = `${Math.max(0, 100 - rightPct)}%`;
      this.els.selection.style.left = `${leftPct}%`;
      this.els.selection.style.width = `${widthPct}%`;

      this.els.handleStart.style.left = `${leftPct}%`;
      this.els.handleEnd.style.left = `${rightPct}%`;

      const minStartBound = Math.max(0, this.end - this.maxDuration);
      const maxEndBound = Math.min(this.videoDuration, this.start + this.maxDuration);

      this.els.handleStart.setAttribute("aria-valuemin", String(minStartBound.toFixed(2)));
      this.els.handleStart.setAttribute("aria-valuemax", String(this.end.toFixed(2)));
      this.els.handleStart.setAttribute("aria-valuenow", String(this.start.toFixed(2)));

      this.els.handleEnd.setAttribute("aria-valuemin", String(this.start.toFixed(2)));
      this.els.handleEnd.setAttribute("aria-valuemax", String(maxEndBound.toFixed(2)));
      this.els.handleEnd.setAttribute("aria-valuenow", String(this.end.toFixed(2)));

      const sel = this.getSelection();
      this.els.tipStart.textContent = `${this.start.toFixed(1)}s`;
      this.els.tipEnd.textContent = `${this.end.toFixed(1)}s`;
      this.els.statStart.textContent = `${this.start.toFixed(2)} s`;
      this.els.statEnd.textContent = `${this.end.toFixed(2)} s`;
      this.els.statDur.textContent = `${sel.duration.toFixed(2)} s`;

      this.els.root.classList.toggle("is-over-limit", sel.isOverLimit);
      if (sel.isOverLimit) {
        this.els.alert.classList.remove("hidden");
        this.els.alert.textContent = `El fragmento dura ${sel.duration.toFixed(2)} s (máximo ${this.maxDuration.toFixed(1)} s). Ajusta la selección para exportar.`;
      } else {
        this.els.alert.classList.add("hidden");
        this.els.alert.textContent = "";
      }

      this._renderPlayhead(this._clamp(this.videoEl.currentTime || this.start, this.start, this.end));
    }

    _renderPlayhead(currentSec) {
      const total = this.videoDuration || 1;
      const pct = this._clamp((currentSec / total) * 100, 0, 100);
      this.els.playhead.style.left = `${pct}%`;

      const sel = this.getSelection();
      const rel = this._clamp(currentSec - this.start, 0, sel.duration);
      this.els.playClock.textContent = `${rel.toFixed(1)}s / ${sel.duration.toFixed(1)}s`;
    }

    _emitChange() {
      if (typeof this.onChange === "function") {
        this.onChange(this.getSelection());
      }
    }

    async _generateFilmstrip(videoUrl) {
      const gen = ++this.filmstripGen;
      const canvas = this.els.filmstrip;
      canvas.classList.remove("loaded");

      const trackWidth = Math.max(320, Math.round(this.els.track.clientWidth || 560));
      const trackHeight = 62;
      canvas.width = trackWidth;
      canvas.height = trackHeight;

      const ctx = canvas.getContext("2d");
      if (!ctx) return;

      const probeVideo = document.createElement("video");
      probeVideo.muted = true;
      probeVideo.playsInline = true;
      probeVideo.preload = "auto";
      probeVideo.src = videoUrl;

      const waitEvent = (evName, timeoutMs = 2500) =>
        new Promise((resolve) => {
          let done = false;
          const finish = (ok) => {
            if (done) return;
            done = true;
            clearTimeout(timer);
            probeVideo.removeEventListener(evName, onOk);
            probeVideo.removeEventListener("error", onErr);
            resolve(ok);
          };
          const onOk = () => finish(true);
          const onErr = () => finish(false);
          const timer = setTimeout(() => finish(false), timeoutMs);
          probeVideo.addEventListener(evName, onOk, { once: true });
          probeVideo.addEventListener("error", onErr, { once: true });
        });

      const loaded = await waitEvent("loadeddata", 3500);
      if (!loaded || gen !== this.filmstripGen) {
        probeVideo.removeAttribute("src");
        return;
      }

      const frames = 10;
      const tileW = trackWidth / frames;
      const dur = probeVideo.duration || this.videoDuration || 5;

      for (let i = 0; i < frames; i += 1) {
        if (gen !== this.filmstripGen) break;
        const target = Math.min(Math.max(0.02, (dur * (i + 0.5)) / frames), Math.max(0.02, dur - 0.05));
        try {
          probeVideo.currentTime = target;
          const ok = await waitEvent("seeked", 1200);
          if (!ok || gen !== this.filmstripGen) continue;
          ctx.drawImage(probeVideo, i * tileW, 0, Math.ceil(tileW) + 1, trackHeight);
        } catch {
          // ignore frame extraction failure
        }
      }

      if (gen === this.filmstripGen) {
        canvas.classList.add("loaded");
      }
      probeVideo.removeAttribute("src");
      probeVideo.load();
    }
  }

  return { VideoTimeline, MAX_STICKER_DURATION, MIN_STICKER_DURATION };
});

  /* === features/whatsappPanel.js === */
Studio.define("features/whatsappPanel", (use) => {
  const { $, escapeHtml, setButtonLoading } = use("core/dom");
  const { apiJson } = use("core/api");
  const { showToast } = use("core/toast");
  const { showBusy, hideBusy } = use("core/busy");

  let waPollTimer = null;
  let lastShownError = "";

  function showWaInlineLoading(msg) {
    const authBox = $("waAuthBox");
    const connInfo = $("waConnectedInfo");
    if (connInfo) connInfo.classList.add("hidden");
    if (authBox) {
      authBox.classList.remove("hidden");
      authBox.innerHTML = `<div class="inline-loader"><span class="mini-spinner" aria-hidden="true"></span><span>${escapeHtml(msg)}</span></div>`;
    }
  }

  async function copyText(text) {
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        await navigator.clipboard.writeText(text);
        return true;
      }
    } catch {
      // fallback below
    }
    try {
      const ta = document.createElement("textarea");
      ta.value = text;
      ta.style.position = "fixed";
      ta.style.opacity = "0";
      document.body.appendChild(ta);
      ta.focus();
      ta.select();
      const ok = document.execCommand("copy");
      document.body.removeChild(ta);
      return ok;
    } catch {
      return false;
    }
  }

  async function sendDirectToWhatsApp(itemId, btnEl) {
    setButtonLoading(btnEl, true, "Enviando...");
    showBusy({
      title: "Enviando a WhatsApp",
      steps: [
        "Verificando conexión con WhatsApp...",
        "Subiendo sticker WebP y audio OGG...",
        "Enviando a tu chat personal...",
      ],
      hint: "Espera un momento mientras se envía.",
    });
    try {
      await apiJson("/api/wa/send", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ id: itemId }),
      });
      showToast("Sticker enviado a tu chat personal.");
      refreshWaStatus();
    } catch (err) {
      showToast(err.message, true);
    } finally {
      hideBusy();
      setButtonLoading(btnEl, false);
    }
  }

  async function refreshWaStatus() {
    clearTimeout(waPollTimer);
    try {
      const st = await apiJson("/api/wa/status");
      const dot = $("waDot");
      const txt = $("waStatusText");
      if (st.connected) {
        dot.className = "dot ok";
        txt.textContent = `WhatsApp: ${st.me_name || st.me_jid || "Conectado"}`;
      } else if (st.connecting) {
        dot.className = "dot connecting";
        txt.textContent = "WhatsApp: Conectando...";
      } else {
        dot.className = "dot off";
        txt.textContent = "WhatsApp: Desconectado";
      }

      const reconnectBtn = $("btnWaReconnect");
      if (reconnectBtn) {
        const canReconnect = !st.connected && !st.connecting && Boolean(st.has_saved_session);
        reconnectBtn.classList.toggle("hidden", !canReconnect);
      }

      const errBox = $("waErrorBox");
      if (errBox) {
        if (st.last_error && !st.connected) {
          errBox.textContent = st.last_error;
          errBox.classList.remove("hidden");
          if (st.last_error !== lastShownError) {
            lastShownError = st.last_error;
            showToast(st.last_error, true);
          }
        } else {
          errBox.textContent = "";
          errBox.classList.add("hidden");
          lastShownError = "";
        }
      }

      const authBox = $("waAuthBox");
      const connInfo = $("waConnectedInfo");
      if (st.connected) {
        authBox.classList.add("hidden");
        connInfo.classList.remove("hidden");
        connInfo.classList.add("wa-connected-card");
        connInfo.innerHTML = `<div class="wa-connected-title"><span class="dot ok" aria-hidden="true"></span><strong>Conectado como ${escapeHtml(st.me_name || "")}</strong></div><p>${escapeHtml(st.me_jid || "")}</p>`;
      } else if (st.qr_data_url) {
        connInfo.classList.add("hidden");
        connInfo.classList.remove("wa-connected-card");
        authBox.classList.remove("hidden");
        authBox.innerHTML = `<div style="font-weight:700;margin-bottom:8px;">Escanea este código QR en WhatsApp</div><img src="${st.qr_data_url}" alt="QR WhatsApp" />`;
      } else if (st.pairing_code) {
        connInfo.classList.add("hidden");
        connInfo.classList.remove("wa-connected-card");
        authBox.classList.remove("hidden");
        const rawCode = String(st.pairing_code).replace(/-/g, "");
        authBox.innerHTML = `
          <div style="font-weight:700;">Código de vinculación</div>
          <div class="pairing-code">${escapeHtml(st.pairing_code)}</div>
          <p class="pairing-hint">Copia el código y ve a WhatsApp → Dispositivos vinculados → Vincular un dispositivo → Vincular con el número de teléfono. La conexión seguirá activa mientras cambias de app.</p>
          <button type="button" class="btn-primary btn-sm" id="btnCopyPairingCode">Copiar código</button>
        `;
        $("btnCopyPairingCode")?.addEventListener("click", async () => {
          const ok = await copyText(rawCode);
          showToast(ok ? `Código ${st.pairing_code} copiado.` : "No se pudo copiar automáticamente.", !ok);
        });
      } else if (st.connecting) {
        showWaInlineLoading("Conectando con WhatsApp...");
      } else {
        authBox.classList.add("hidden");
        connInfo.classList.add("hidden");
        connInfo.classList.remove("wa-connected-card");
      }

      if (st.connecting && !st.connected) {
        waPollTimer = setTimeout(refreshWaStatus, 1800);
      }
    } catch {
      // ignore
    }
  }

  function showWaError(msg) {
    $("waAuthBox")?.classList.add("hidden");
    const errBox = $("waErrorBox");
    if (errBox) {
      errBox.textContent = msg;
      errBox.classList.remove("hidden");
    }
    showToast(msg, true);
  }

  function buildFullPhoneNumber() {
    const ccInput = $("waCountryCode");
    const numInput = $("waPhoneNumber");
    const cc = (ccInput ? ccInput.value : "51").replace(/\D+/g, "") || "51";
    const localDigits = (numInput ? numInput.value : "").replace(/\D+/g, "");
    if (!localDigits) return { cc, localDigits: "", full: "" };
    const full = localDigits.startsWith(cc) && localDigits.length >= cc.length + 8
      ? localDigits
      : `${cc}${localDigits}`;
    return { cc, localDigits, full };
  }

  function initWhatsappPanel() {
    const ccInput = $("waCountryCode");
    const phoneInput = $("waPhoneNumber");
    try {
      const savedCc = localStorage.getItem("wa_studio_country_code");
      const savedNum = localStorage.getItem("wa_studio_phone_local");
      if (ccInput) ccInput.value = (savedCc || "51").replace(/\D+/g, "") || "51";
      if (phoneInput && savedNum) phoneInput.value = savedNum;
    } catch {
      // ignore
    }

    ccInput?.addEventListener("input", () => {
      ccInput.value = ccInput.value.replace(/\D+/g, "").slice(0, 4);
      try {
        localStorage.setItem("wa_studio_country_code", ccInput.value || "51");
      } catch {
        // ignore
      }
    });

    phoneInput?.addEventListener("input", () => {
      try {
        localStorage.setItem("wa_studio_phone_local", phoneInput.value.trim());
      } catch {
        // ignore
      }
    });

    phoneInput?.addEventListener("keydown", (e) => {
      if (e.key === "Enter") {
        e.preventDefault();
        $("btnWaConnectCode")?.click();
      }
    });

    $("btnWaReconnect")?.addEventListener("click", async (e) => {
      const btn = e.currentTarget;
      setButtonLoading(btn, true, "Conectando...");
      showWaInlineLoading("Reconectando tu sesión de WhatsApp...");
      try {
        lastShownError = "";
        $("waErrorBox")?.classList.add("hidden");
        await apiJson("/api/wa/connect", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({}),
        });
        showToast("Reconectando sesión de WhatsApp...");
        setTimeout(refreshWaStatus, 700);
      } catch (err) {
        showWaError(err.message);
      } finally {
        setButtonLoading(btn, false);
      }
    });

    $("btnWaConnectQr")?.addEventListener("click", async (e) => {
      const btn = e.currentTarget;
      setButtonLoading(btn, true, "Generando QR...");
      showWaInlineLoading("Generando código QR de WhatsApp...");
      try {
        lastShownError = "";
        $("waErrorBox")?.classList.add("hidden");
        await apiJson("/api/wa/connect", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({}),
        });
        showToast("Generando código QR...");
        setTimeout(refreshWaStatus, 800);
      } catch (err) {
        showWaError(err.message);
      } finally {
        setButtonLoading(btn, false);
      }
    });

    $("btnWaConnectCode")?.addEventListener("click", async (e) => {
      const btn = e.currentTarget;
      const { cc, localDigits, full } = buildFullPhoneNumber();
      if (!localDigits || localDigits.length < 7) {
        showToast(`Escribe tu número de celular (el +${cc} ya está puesto).`, true);
        phoneInput?.focus();
        return;
      }
      setButtonLoading(btn, true, "Solicitando...");
      showWaInlineLoading(`Solicitando código para +${cc} ${localDigits}...`);
      try {
        lastShownError = "";
        $("waErrorBox")?.classList.add("hidden");
        await apiJson("/api/wa/connect", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ phone_number: full }),
        });
        showToast("Solicitando código de vinculación...");
        setTimeout(refreshWaStatus, 900);
      } catch (err) {
        showWaError(err.message);
      } finally {
        setButtonLoading(btn, false);
      }
    });

    $("btnWaDisconnect")?.addEventListener("click", async (e) => {
      const btn = e.currentTarget;
      setButtonLoading(btn, true, "Desconectando...");
      try {
        await apiJson("/api/wa/disconnect", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ logout: false }),
        });
        showToast("WhatsApp desconectado.");
        refreshWaStatus();
      } catch (err) {
        showToast(err.message, true);
      } finally {
        setButtonLoading(btn, false);
      }
    });

    $("btnWaLogout")?.addEventListener("click", async (e) => {
      const btn = e.currentTarget;
      setButtonLoading(btn, true, "Cerrando...");
      try {
        await apiJson("/api/wa/disconnect", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ logout: true }),
        });
        showToast("Sesión cerrada.");
        refreshWaStatus();
      } catch (err) {
        showToast(err.message, true);
      } finally {
        setButtonLoading(btn, false);
      }
    });

    document.addEventListener("visibilitychange", () => {
      if (document.visibilityState === "visible") {
        refreshWaStatus();
      }
    });
    window.addEventListener("focus", () => {
      refreshWaStatus();
    });

    refreshWaStatus();
  }

  return { initWhatsappPanel, refreshWaStatus, sendDirectToWhatsApp };
});

  /* === components/statusBar.js === */
Studio.define("components/statusBar", (use) => {
  const { $ } = use("core/dom");

  function initStatusBar({ onOpenWa } = {}) {
    const waBox = $("waStatusBox");
    if (waBox && typeof onOpenWa === "function") {
      waBox.addEventListener("click", onOpenWa);
    }
  }

  return { initStatusBar };
});

  /* === features/outputsGallery.js === */
Studio.define("features/outputsGallery", (use) => {
  const { $, fmtBytes, escapeHtml, setButtonLoading } = use("core/dom");
  const { apiJson } = use("core/api");
  const { showToast } = use("core/toast");
  const { sendDirectToWhatsApp } = use("features/whatsappPanel");

  const LAST_FOLDER_KEY = "wa_studio_last_folder";
  const DEFAULT_FOLDER = "Mis Stickers";
  const FOLDER_SVG = `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z"/></svg>`;

  let cachedFolders = [];
  let cachedItems = [];
  let activeFolder = "__all__";
  let onSwitchToVideoTab = null;
  let hasLoadedOnce = false;

  function setSwitchToVideoHandler(fn) {
    onSwitchToVideoTab = fn;
  }

  function getSavedTargetFolder() {
    try {
      const saved = (localStorage.getItem(LAST_FOLDER_KEY) || "").trim();
      return saved || DEFAULT_FOLDER;
    } catch {
      return DEFAULT_FOLDER;
    }
  }

  function saveTargetFolder(name) {
    const clean = (name || "").trim() || DEFAULT_FOLDER;
    try {
      localStorage.setItem(LAST_FOLDER_KEY, clean);
    } catch {
      // ignore
    }
  }

  function syncVideoFolderChips() {
    const wrap = $("vFolderChips");
    const input = $("vPackName");
    if (!wrap || !input) return;

    const curVal = (input.value || "").trim().toLowerCase();
    const names = cachedFolders.length
      ? cachedFolders.map((f) => f.name)
      : [DEFAULT_FOLDER];

    wrap.innerHTML = names.map((name) => {
      const isAct = curVal === name.toLowerCase();
      return `<button type="button" class="folder-chip${isAct ? " is-active" : ""}" data-folder="${escapeHtml(name)}">${escapeHtml(name)}</button>`;
    }).join("") + `<button type="button" class="folder-chip" data-new-folder="1">+ Nueva</button>`;

    wrap.querySelectorAll("[data-folder]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const picked = btn.dataset.folder;
        input.value = picked;
        saveTargetFolder(picked);
        syncVideoFolderChips();
      });
    });

    wrap.querySelector("[data-new-folder]")?.addEventListener("click", () => {
      openFolderModal({
        mode: "create",
        title: "Nueva carpeta",
        desc: "Crea una carpeta para separar tus stickers (ej: Gatos, Perros, Memes).",
        initialValue: "",
        onConfirm: async (newName) => {
          const res = await apiJson("/api/folders/create", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ name: newName }),
          });
          cachedFolders = res.folders || cachedFolders;
          input.value = res.name || newName;
          saveTargetFolder(input.value);
          syncVideoFolderChips();
          renderGallery();
          showToast(`Carpeta "${input.value}" lista.`);
        },
      });
    });
  }

  function openFolderModal({ mode, title, desc, initialValue = "", confirmLabel = "Guardar", onConfirm }) {
    const backdrop = $("folderModal");
    const titleEl = $("folderModalTitle");
    const descEl = $("folderModalDesc");
    const inputWrap = $("folderModalInputWrap");
    const inputEl = $("folderModalInput");
    const cancelBtn = $("folderModalCancel");
    const confirmBtn = $("folderModalConfirm");
    if (!backdrop) return;

    titleEl.textContent = title;
    descEl.textContent = desc || "";
    confirmBtn.textContent = confirmLabel;

    if (mode === "delete") {
      inputWrap.classList.add("hidden");
    } else {
      inputWrap.classList.remove("hidden");
      inputEl.value = initialValue;
    }

    backdrop.classList.remove("hidden");
    if (mode !== "delete") {
      setTimeout(() => {
        inputEl.focus();
        inputEl.select();
      }, 40);
    }

    const close = () => {
      backdrop.classList.add("hidden");
      cancelBtn.onclick = null;
      confirmBtn.onclick = null;
      backdrop.onclick = null;
      inputEl.onkeydown = null;
    };

    const submit = async () => {
      const val = mode === "delete" ? "" : inputEl.value.trim();
      if (mode !== "delete" && !val) {
        showToast("Escribe un nombre para la carpeta.", true);
        inputEl.focus();
        return;
      }
      setButtonLoading(confirmBtn, true, "Guardando...");
      try {
        await onConfirm(val);
        close();
      } catch (err) {
        showToast(err.message, true);
      } finally {
        setButtonLoading(confirmBtn, false);
      }
    };

    cancelBtn.onclick = close;
    confirmBtn.onclick = submit;
    backdrop.onclick = (e) => {
      if (e.target === backdrop) close();
    };
    inputEl.onkeydown = (e) => {
      if (e.key === "Enter") {
        e.preventDefault();
        submit();
      } else if (e.key === "Escape") {
        close();
      }
    };
  }

  function renderCardHtml(it) {
    const folderOptions = cachedFolders.length
      ? cachedFolders.map((f) => f.name)
      : [DEFAULT_FOLDER];
    const currentFolder = it.folder || it.pack_name || DEFAULT_FOLDER;
    if (!folderOptions.some((n) => n.toLowerCase() === currentFolder.toLowerCase())) {
      folderOptions.push(currentFolder);
    }

    const titleText = (it.title || "").trim() || it.id;
    const descText = (it.description || "").trim();

    const optionsHtml = folderOptions.map((fname) => {
      const sel = fname.toLowerCase() === currentFolder.toLowerCase() ? " selected" : "";
      return `<option value="${escapeHtml(fname)}"${sel}>${escapeHtml(fname)}</option>`;
    }).join("");

    return `
      <div class="item-card">
        <div class="item-thumb">
          <img src="/files/salida/${encodeURIComponent(it.webp_file)}" alt="${escapeHtml(titleText)}" />
          <span class="sound-badge">${Number(it.duration).toFixed(1)}s · ${fmtBytes(it.webp_size)}</span>
        </div>
        <strong>${escapeHtml(titleText)}</strong>
        ${descText ? `<div class="muted">${escapeHtml(descText)}</div>` : ""}
        <div class="muted">${it.webp_width || 512}×${it.webp_height || 512} · ${fmtBytes(it.webp_size)} WebP · ${fmtBytes(it.ogg_size)} OGG</div>
        ${it.ogg_file ? `<audio class="item-audio" controls preload="none" src="/files/salida/${encodeURIComponent(it.ogg_file)}"></audio>` : ""}
        <div class="item-folder-row">
          <span class="item-folder-label">Carpeta:</span>
          <select class="item-move-select" data-id="${escapeHtml(it.id)}" aria-label="Mover a carpeta">${optionsHtml}</select>
        </div>
        <div class="item-actions">
          <button type="button" class="btn-primary btn-sm btn-out-wa" data-id="${escapeHtml(it.id)}">Enviar con audio</button>
          <div class="item-actions-secondary">
            <a href="/files/salida/${encodeURIComponent(it.webp_file)}?download=1"><button type="button" class="btn-secondary btn-sm">WebP</button></a>
            <a href="/files/salida/${encodeURIComponent(it.ogg_file)}?download=1"><button type="button" class="btn-secondary btn-sm">OGG</button></a>
            <button type="button" class="btn-ghost btn-sm btn-out-del" data-id="${escapeHtml(it.id)}">Eliminar</button>
          </div>
        </div>
      </div>
    `;
  }

  function wireCardActions(rootEl) {
    const audioEls = Array.from(rootEl.querySelectorAll(".item-audio"));
    audioEls.forEach((aud) => {
      aud.addEventListener("play", () => {
        audioEls.forEach((other) => {
          if (other !== aud && !other.paused) other.pause();
        });
      });
    });

    rootEl.querySelectorAll(".btn-out-wa").forEach((b) => {
      b.addEventListener("click", (e) => sendDirectToWhatsApp(e.currentTarget.dataset.id, e.currentTarget));
    });

    rootEl.querySelectorAll(".btn-out-del").forEach((b) => {
      b.addEventListener("click", async (e) => {
        const btn = e.currentTarget;
        const id = btn.dataset.id;
        if (!id) return;
        btn.disabled = true;
        try {
          await apiJson("/api/mobile/delete-sticker", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ id }),
          });
          showToast("Sticker eliminado.");
          await loadOutputs();
        } catch (err) {
          showToast(err.message, true);
          btn.disabled = false;
        }
      });
    });

    rootEl.querySelectorAll(".item-move-select").forEach((sel) => {
      sel.addEventListener("change", async (e) => {
        const selectEl = e.currentTarget;
        const id = selectEl.dataset.id;
        const folder = selectEl.value;
        selectEl.disabled = true;
        try {
          await apiJson("/api/outputs/move", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ id, folder }),
          });
          showToast(`Movido a "${folder}".`);
          await loadOutputs();
        } catch (err) {
          showToast(err.message, true);
          selectEl.disabled = false;
        }
      });
    });
  }

  function renderGallery() {
    const foldersBar = $("foldersBar");
    const actionsBar = $("folderActionsBar");
    const grid = $("outputsGrid");
    const summaryEl = $("mPackInfo");
    const titleEl = $("activeFolderTitle");
    const subEl = $("activeFolderSub");

    if (!grid) return;

    if (activeFolder !== "__all__") {
      const stillExists = cachedFolders.some((f) => f.name.toLowerCase() === activeFolder.toLowerCase());
      if (!stillExists) activeFolder = "__all__";
    }

    const totalStickers = cachedItems.length;
    const totalFolders = cachedFolders.length;
    if (summaryEl) {
      summaryEl.textContent = `${totalStickers} ${totalStickers === 1 ? "sticker" : "stickers"} · ${totalFolders} ${totalFolders === 1 ? "carpeta" : "carpetas"}`;
    }

    if (foldersBar) {
      const allBtn = `
        <button type="button" class="folder-tab${activeFolder === "__all__" ? " is-active" : ""}" data-filter-folder="__all__">
          ${FOLDER_SVG}
          <span>Todas</span>
          <span class="folder-count">${totalStickers}</span>
        </button>
      `;
      const folderBtns = cachedFolders.map((f) => {
        const isAct = activeFolder.toLowerCase() === f.name.toLowerCase();
        return `
          <button type="button" class="folder-tab${isAct ? " is-active" : ""}" data-filter-folder="${escapeHtml(f.name)}">
            ${FOLDER_SVG}
            <span>${escapeHtml(f.name)}</span>
            <span class="folder-count">${f.count}</span>
          </button>
        `;
      }).join("");

      foldersBar.innerHTML = allBtn + folderBtns;
      foldersBar.querySelectorAll("[data-filter-folder]").forEach((btn) => {
        btn.addEventListener("click", () => {
          activeFolder = btn.dataset.filterFolder || "__all__";
          renderGallery();
        });
      });
    }

    const selectedFolderObj = activeFolder === "__all__"
      ? null
      : cachedFolders.find((f) => f.name.toLowerCase() === activeFolder.toLowerCase()) || null;

    const isDefaultSelected = !selectedFolderObj || Boolean(selectedFolderObj.is_default) ||
      selectedFolderObj.name.toLowerCase() === DEFAULT_FOLDER.toLowerCase();

    if (actionsBar) {
      if (!selectedFolderObj || isDefaultSelected) {
        actionsBar.classList.add("hidden");
      } else {
        actionsBar.classList.remove("hidden");
        if (titleEl) titleEl.textContent = selectedFolderObj.name;
        if (subEl) {
          subEl.textContent = `${selectedFolderObj.count} ${selectedFolderObj.count === 1 ? "sticker" : "stickers"} en esta carpeta`;
        }
      }
    }

    if (activeFolder === "__all__") {
      if (cachedItems.length === 0) {
        grid.innerHTML = `<div class="placeholder">Aún no has generado stickers.</div>`;
        return;
      }

      const groupsHtml = cachedFolders.map((f) => {
        const groupItems = cachedItems.filter(
          (it) => (it.folder || it.pack_name || DEFAULT_FOLDER).toLowerCase() === f.name.toLowerCase()
        );
        if (groupItems.length === 0) return "";
        return `
          <div class="folder-group">
            <div class="folder-group-header">
              <div class="folder-group-title">
                ${FOLDER_SVG}
                <span>${escapeHtml(f.name)}</span>
                <span class="pill">${groupItems.length}</span>
              </div>
              <button type="button" class="btn-ghost btn-sm btn-open-folder" data-open-folder="${escapeHtml(f.name)}">Abrir carpeta</button>
            </div>
            <div class="folder-cards-grid">
              ${groupItems.map(renderCardHtml).join("")}
            </div>
          </div>
        `;
      }).join("");

      grid.innerHTML = groupsHtml || `<div class="placeholder">Aún no has generado stickers.</div>`;
      grid.querySelectorAll(".btn-open-folder").forEach((btn) => {
        btn.addEventListener("click", () => {
          activeFolder = btn.dataset.openFolder || "__all__";
          renderGallery();
        });
      });
      wireCardActions(grid);
    } else {
      const filtered = cachedItems.filter(
        (it) => (it.folder || it.pack_name || DEFAULT_FOLDER).toLowerCase() === activeFolder.toLowerCase()
      );
      if (filtered.length === 0) {
        grid.innerHTML = `
          <div class="folder-group">
            <div class="placeholder">
              La carpeta "${escapeHtml(activeFolder)}" todavía está vacía.<br />
              <button type="button" class="btn-primary btn-sm" id="btnCreateInEmptyFolder" style="margin-top:12px;">Crear sticker en "${escapeHtml(activeFolder)}"</button>
            </div>
          </div>
        `;
        $("btnCreateInEmptyFolder")?.addEventListener("click", () => {
          const input = $("vPackName");
          if (input) {
            input.value = activeFolder;
            saveTargetFolder(activeFolder);
            syncVideoFolderChips();
          }
          if (typeof onSwitchToVideoTab === "function") onSwitchToVideoTab();
        });
        return;
      }
      grid.innerHTML = `<div class="outputs-grid">${filtered.map(renderCardHtml).join("")}</div>`;
      wireCardActions(grid);
    }
  }

  async function loadOutputs() {
    const grid = $("outputsGrid");
    if (grid && !hasLoadedOnce) {
      grid.innerHTML = `<div class="inline-loader"><span class="mini-spinner" aria-hidden="true"></span><span>Cargando tus stickers...</span></div>`;
    }
    try {
      const data = await apiJson("/api/outputs");
      hasLoadedOnce = true;
      cachedItems = data.items || [];
      cachedFolders = data.folders || [];
      syncVideoFolderChips();
      renderGallery();
    } catch (err) {
      if (grid) grid.innerHTML = `<div class="placeholder">${escapeHtml(err.message)}</div>`;
    }
  }

  function initOutputsGallery() {
    const btnRefresh = $("btnRefreshOutputs");
    if (btnRefresh) {
      btnRefresh.addEventListener("click", async () => {
        setButtonLoading(btnRefresh, true, "Actualizando...");
        try {
          await loadOutputs();
        } finally {
          setButtonLoading(btnRefresh, false);
        }
      });
    }

    $("btnNewFolder")?.addEventListener("click", () => {
      openFolderModal({
        mode: "create",
        title: "Nueva carpeta",
        desc: "Organiza tus stickers por temática (ej: Gatos, Perros, Reacciones).",
        initialValue: "",
        onConfirm: async (newName) => {
          const res = await apiJson("/api/folders/create", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ name: newName }),
          });
          activeFolder = res.name || newName;
          saveTargetFolder(activeFolder);
          const input = $("vPackName");
          if (input) input.value = activeFolder;
          await loadOutputs();
          showToast(`Carpeta "${activeFolder}" creada.`);
        },
      });
    });

    $("btnRenameFolder")?.addEventListener("click", () => {
      if (activeFolder === "__all__" || activeFolder.toLowerCase() === DEFAULT_FOLDER.toLowerCase()) return;
      const oldName = activeFolder;
      openFolderModal({
        mode: "rename",
        title: "Renombrar carpeta",
        desc: `Cambia el nombre de "${oldName}". Sus stickers se mantendrán dentro.`,
        initialValue: oldName,
        onConfirm: async (newName) => {
          const res = await apiJson("/api/folders/rename", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ old_name: oldName, new_name: newName }),
          });
          activeFolder = res.name || newName;
          saveTargetFolder(activeFolder);
          const input = $("vPackName");
          if (input && input.value.trim().toLowerCase() === oldName.toLowerCase()) {
            input.value = activeFolder;
          }
          await loadOutputs();
          showToast(`Carpeta renombrada a "${activeFolder}".`);
        },
      });
    });

    $("btnDeleteFolder")?.addEventListener("click", () => {
      if (activeFolder === "__all__" || activeFolder.toLowerCase() === DEFAULT_FOLDER.toLowerCase()) return;
      const targetName = activeFolder;
      openFolderModal({
        mode: "delete",
        title: `Eliminar "${targetName}"`,
        desc: `La carpeta "${targetName}" se eliminará y sus stickers pasarán a "${DEFAULT_FOLDER}" sin borrarse.`,
        confirmLabel: "Eliminar carpeta",
        onConfirm: async () => {
          await apiJson("/api/folders/delete", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ name: targetName }),
          });
          activeFolder = "__all__";
          await loadOutputs();
          showToast(`Carpeta "${targetName}" eliminada.`);
        },
      });
    });
  }

  function stopAllAudio() {
    document.querySelectorAll("#outputsGrid .item-audio").forEach((aud) => {
      if (!aud.paused) aud.pause();
    });
  }

  return {
    initOutputsGallery,
    loadOutputs,
    stopAllAudio,
    syncVideoFolderChips,
    getSavedTargetFolder,
    saveTargetFolder,
    setSwitchToVideoHandler,
  };
});

  /* === features/videoEditor.js === */
Studio.define("features/videoEditor", (use) => {
  const { $, wireDropzone, setButtonLoading } = use("core/dom");
  const { apiJson, uploadFile } = use("core/api");
  const { showToast } = use("core/toast");
  const { showBusy, hideBusy } = use("core/busy");
  const { renderResultCard } = use("components/resultCard");
  const { VideoTimeline, MAX_STICKER_DURATION } = use("components/videoTimeline");
  const { sendDirectToWhatsApp } = use("features/whatsappPanel");
  const { loadOutputs, syncVideoFolderChips, getSavedTargetFolder, saveTargetFolder } = use("features/outputsGallery");

  let maxDuration = MAX_STICKER_DURATION;
  let enableCustomAudio = true;
  let voiceRecordUnlocked = false;
  let uploadAudioUnlocked = false;
  let fixedDescription = "";
  let audioMode = "original"; // "original" | "record" | "upload"

  let currentVideo = null;
  let voiceAudio = null;
  let uploadedAudio = null;

  let timeline = null;
  let isGenerating = false;
  let isRecording = false;
  let isStoppingRecord = false;
  let recordPollTimer = null;
  let customPreviewTimer = null;

  function isModeUnlocked(mode) {
    if (mode === "record") return enableCustomAudio && voiceRecordUnlocked;
    if (mode === "upload") return enableCustomAudio && uploadAudioUnlocked;
    return true;
  }

  function syncLockIcons() {
    $("lockIconRecord")?.classList.toggle("hidden", !enableCustomAudio || voiceRecordUnlocked);
    $("lockIconUpload")?.classList.toggle("hidden", !enableCustomAudio || uploadAudioUnlocked);
  }

  function syncGenerateAvailability() {
    const btn = $("btnGenerateVideo");
    if (!btn || isGenerating) return;
    if (!currentVideo || !timeline) {
      btn.disabled = true;
      return;
    }
    const sel = timeline.getSelection();
    if (!sel.isValid) {
      btn.disabled = true;
      return;
    }
    if (!isModeUnlocked(audioMode)) {
      btn.disabled = true;
      return;
    }
    if (audioMode === "original") {
      btn.disabled = !currentVideo.has_audio;
    } else if (audioMode === "record") {
      btn.disabled = isRecording || !voiceAudio;
    } else {
      btn.disabled = !uploadedAudio;
    }
  }

  function stopCustomPreview() {
    if (customPreviewTimer) {
      clearInterval(customPreviewTimer);
      customPreviewTimer = null;
    }
    const vp = $("vPlayer");
    if (vp) {
      if (!vp.paused) vp.pause();
      vp.muted = timeline ? timeline.muted : false;
    }
    const vvp = $("vVoicePlayer");
    if (vvp && !vvp.paused) vvp.pause();
    const vap = $("vAudPlayer");
    if (vap && !vap.paused) vap.pause();
  }

  function stopPreview() {
    stopCustomPreview();
    if (timeline) timeline.pause();
  }

  function previewCustomAudio(audioEl, audioStart, dur) {
    if (!currentVideo || !timeline || !audioEl) {
      showToast("Primero selecciona un video.", true);
      return;
    }
    stopPreview();
    const sel = timeline.getSelection();
    const vp = $("vPlayer");
    const loopVis = $("vLoopVisual")?.checked !== false;

    vp.muted = true;
    vp.currentTime = sel.start;
    vp.play().catch(() => {});

    audioEl.currentTime = audioStart;
    audioEl.play().catch(() => {});

    customPreviewTimer = setInterval(() => {
      if (vp && !vp.paused) {
        if (vp.currentTime >= sel.end - 0.03 || vp.ended) {
          if (loopVis) {
            vp.currentTime = sel.start;
            vp.play().catch(() => {});
          } else {
            vp.pause();
          }
        }
      }
      if (audioEl.currentTime >= audioStart + dur || audioEl.ended) {
        stopCustomPreview();
      }
    }, 60);
  }

  function setVoiceUiRecording(active) {
    const btn = $("btnVoiceRecord");
    const lbl = $("vVoiceRecordLabel");
    const dot = $("vVoiceDot");
    if (!btn) return;
    btn.classList.toggle("btn-danger", active);
    btn.classList.toggle("btn-secondary", !active);
    if (lbl) lbl.textContent = active ? "Detener" : "Grabar mi voz";
    if (dot) dot.classList.toggle("recording", active);
  }

  async function cancelActiveRecording() {
    if (recordPollTimer) {
      clearInterval(recordPollTimer);
      recordPollTimer = null;
    }
    if (isRecording) {
      isRecording = false;
      isStoppingRecord = false;
      setVoiceUiRecording(false);
      stopCustomPreview();
      try {
        await apiJson("/api/audio/record/cancel", { method: "POST" });
      } catch {
        // ignore
      }
    }
  }

  async function finishRecordingAndLoad() {
    if (isStoppingRecord) return;
    isStoppingRecord = true;
    if (recordPollTimer) {
      clearInterval(recordPollTimer);
      recordPollTimer = null;
    }

    const btn = $("btnVoiceRecord");
    if (btn) btn.disabled = true;
    if ($("vVoiceStatus")) $("vVoiceStatus").textContent = "Procesando...";

    try {
      const info = await apiJson("/api/audio/record/stop", { method: "POST" });
      voiceAudio = info;
      const vp = $("vVoicePlayer");
      if (vp) {
        vp.src = info.url;
        vp.classList.remove("hidden");
      }
      $("vVoiceActions")?.classList.remove("hidden");
      const dur = Number(info.duration) || 0;
      if ($("vVoiceTimer")) {
        $("vVoiceTimer").textContent = `${dur.toFixed(1)}s / ${maxDuration.toFixed(1)}s`;
      }
      if ($("vVoiceStatus")) {
        $("vVoiceStatus").textContent = `Grabado (${dur.toFixed(1)}s)`;
      }
    } catch (err) {
      voiceAudio = null;
      if ($("vVoiceStatus")) $("vVoiceStatus").textContent = err.message;
      showToast(err.message, true);
    } finally {
      isRecording = false;
      isStoppingRecord = false;
      setVoiceUiRecording(false);
      if (btn) btn.disabled = false;
      stopCustomPreview();
      syncGenerateAvailability();
    }
  }

  function clearVoiceRecording() {
    stopCustomPreview();
    voiceAudio = null;
    const vp = $("vVoicePlayer");
    if (vp) {
      vp.removeAttribute("src");
      vp.classList.add("hidden");
    }
    $("vVoiceActions")?.classList.add("hidden");
    if ($("vVoiceTimer")) $("vVoiceTimer").textContent = `0.0s / ${maxDuration.toFixed(1)}s`;
    if ($("vVoiceStatus")) $("vVoiceStatus").textContent = "";
    syncGenerateAvailability();
  }

  function updateUploadAudioTrim() {
    if (!uploadedAudio) return;
    const maxLabel = $("vAudMaxDurLabel");
    if (maxLabel) maxLabel.textContent = maxDuration.toFixed(1);

    const audDur = Math.max(0.3, Number(uploadedAudio.duration) || maxDuration);
    const startRange = $("vAudStartRange");
    const durRange = $("vAudDurRange");
    if (!startRange || !durRange) return;

    startRange.max = Math.max(0, +(audDur - 0.3).toFixed(1));
    const aStart = parseFloat(startRange.value) || 0;
    const maxD = Math.max(0.3, Math.min(maxDuration, +(audDur - aStart).toFixed(1)));
    durRange.max = maxD;
    if (parseFloat(durRange.value) > maxD) {
      durRange.value = maxD;
    }

    const d = parseFloat(durRange.value) || 0.3;
    if ($("vAudStartVal")) $("vAudStartVal").textContent = aStart.toFixed(1);
    if ($("vAudDurVal")) $("vAudDurVal").textContent = d.toFixed(1);
    if ($("vAudWindowLabel")) $("vAudWindowLabel").textContent = `${aStart.toFixed(1)}s → ${(aStart + d).toFixed(1)}s`;

    document.querySelectorAll(".btn-preset-vaud").forEach((b) => {
      const target = parseFloat(b.dataset.dur);
      b.classList.toggle("hidden", target > maxDuration + 0.05);
    });
  }

  function clearUploadedAudio() {
    stopCustomPreview();
    uploadedAudio = null;
    const ap = $("vAudPlayer");
    if (ap) {
      ap.removeAttribute("src");
      ap.classList.add("hidden");
    }
    $("vAudFileMeta")?.classList.add("hidden");
    $("vAudTrimBox")?.classList.add("hidden");
    syncGenerateAvailability();
  }

  async function handleUploadAudio(file) {
    if (!uploadAudioUnlocked) {
      showToast("Ingresa el código para desbloquear «Subir audio».", true);
      return;
    }
    stopPreview();
    const metaEl = $("vAudFileMeta");
    if (metaEl) {
      metaEl.classList.remove("hidden");
      metaEl.textContent = `Subiendo ${file.name}...`;
    }
    showBusy({
      title: "Cargando audio",
      steps: [
        "Copiando archivo de audio...",
        "Analizando duración y formato...",
      ],
      hint: "Espera un momento...",
    });
    try {
      const info = await uploadFile(file, "audio");
      if (!info.has_audio) {
        throw new Error("El archivo seleccionado no contiene pista de audio.");
      }
      uploadedAudio = info;
      if (metaEl) {
        metaEl.textContent = `${info.filename} · ${(Number(info.duration) || 0).toFixed(1)}s (${info.codec_audio || "audio"})`;
      }
      const ap = $("vAudPlayer");
      if (ap) {
        ap.src = info.url;
        ap.classList.remove("hidden");
      }
      if ($("vAudStartRange")) $("vAudStartRange").value = 0;
      if ($("vAudDurRange")) $("vAudDurRange").value = Math.min(maxDuration, Number(info.duration) || 5.0).toFixed(1);
      $("vAudTrimBox")?.classList.remove("hidden");
      updateUploadAudioTrim();
      syncGenerateAvailability();
    } catch (err) {
      uploadedAudio = null;
      if (metaEl) metaEl.textContent = err.message;
      showToast(err.message, true);
      syncGenerateAvailability();
    } finally {
      hideBusy();
    }
  }

  function renderFeatureLockPanel(mode) {
    const panel = $("vFeatureLockPanel");
    const titleEl = $("vFeatureLockTitle");
    const descEl = $("vFeatureLockDesc");
    const inputEl = $("vFeatureLockInput");
    const errEl = $("vFeatureLockErr");
    if (!panel) return;

    const isRecord = mode === "record";
    if (titleEl) {
      titleEl.textContent = isRecord ? "Grabar mi voz" : "Subir tu propio audio";
    }
    if (descEl) {
      descEl.textContent = isRecord
        ? "Esta función está cerrada. Ingresa el código de grabación de voz para desbloquearla permanentemente."
        : "Esta función está cerrada. Ingresa el código de audio propio para desbloquearla permanentemente.";
    }
    if (inputEl) {
      inputEl.value = "";
      inputEl.placeholder = isRecord ? "Código para grabar voz" : "Código para subir audio";
    }
    if (errEl) {
      errEl.textContent = "";
      errEl.classList.add("hidden");
    }
    panel.classList.remove("hidden");
  }

  function setAudioMode(mode) {
    const next = (enableCustomAudio && (mode === "record" || mode === "upload")) ? mode : "original";
    if (isRecording && next !== "record") {
      cancelActiveRecording();
    }
    stopPreview();
    audioMode = next;

    document.querySelectorAll(".seg-btn[data-audio-mode]").forEach((btn) => {
      const act = btn.dataset.audioMode === next;
      btn.classList.toggle("is-active", act);
      btn.setAttribute("aria-pressed", act ? "true" : "false");
    });

    const locked = !isModeUnlocked(next);
    if (locked) {
      $("vVoicePanel")?.classList.add("hidden");
      $("vUploadAudioPanel")?.classList.add("hidden");
      $("vCustomLoopRow")?.classList.add("hidden");
      renderFeatureLockPanel(next);
    } else {
      $("vFeatureLockPanel")?.classList.add("hidden");
      $("vVoicePanel")?.classList.toggle("hidden", next !== "record");
      $("vUploadAudioPanel")?.classList.toggle("hidden", next !== "upload");
      $("vCustomLoopRow")?.classList.toggle("hidden", next === "original");
    }
    syncGenerateAvailability();
  }

  function configure({
    maxDuration: nextMax,
    enableCustomAudio: nextCustom,
    voiceRecordUnlocked: nextVoiceUnlocked,
    uploadAudioUnlocked: nextUploadUnlocked,
    fixedDescription: nextFixedDesc,
  } = {}) {
    maxDuration = Math.max(1.0, Number(nextMax) || MAX_STICKER_DURATION);
    enableCustomAudio = Boolean(nextCustom);
    voiceRecordUnlocked = Boolean(nextVoiceUnlocked);
    uploadAudioUnlocked = Boolean(nextUploadUnlocked);
    fixedDescription = String(nextFixedDesc || "").trim();

    const descInput = $("vDescription");
    if (descInput) {
      if (fixedDescription) {
        descInput.value = fixedDescription;
        descInput.readOnly = true;
        descInput.classList.add("is-locked-field");
      } else {
        descInput.readOnly = false;
        descInput.classList.remove("is-locked-field");
      }
    }

    if (timeline) {
      timeline.setMaxDuration(maxDuration);
    }
    const pill = $("vMaxDurPill");
    if (pill) pill.textContent = `Máx. ${maxDuration.toFixed(1)} s`;

    const timerEl = $("vVoiceTimer");
    if (timerEl && !isRecording && !voiceAudio) {
      timerEl.textContent = `0.0s / ${maxDuration.toFixed(1)}s`;
    }

    syncLockIcons();
    $("vAudioSourceWrap")?.classList.toggle("hidden", !enableCustomAudio);
    if (!enableCustomAudio) {
      setAudioMode("original");
    } else {
      setAudioMode(audioMode);
      updateUploadAudioTrim();
    }
    syncGenerateAvailability();
  }

  async function handleVideoUpload(file) {
    stopPreview();
    const metaEl = $("vFileMeta");
    metaEl.classList.remove("hidden");
    metaEl.textContent = `Subiendo ${file.name}...`;
    showBusy({
      title: "Cargando video",
      steps: [
        "Copiando video al estudio...",
        "Analizando resolución, duración y audio...",
      ],
      hint: "En videos pesados esto puede tardar unos segundos.",
    });

    try {
      const info = await uploadFile(file);
      currentVideo = info;
      const dur = Math.max(0.3, Number(info.duration) || 5);
      metaEl.textContent = `${info.filename} · ${info.width}×${info.height} · ${dur.toFixed(1)}s · Audio: ${info.has_audio ? info.codec_audio : "No"}`;

      const player = $("vPlayer");
      player.src = info.url;
      player.classList.remove("hidden");
      $("vPlaceholder").classList.add("hidden");

      timeline.setVideo(info.url, dur);

      $("vName").value = file.name.replace(/\.[^.]+$/, "");
      $("vResultBox").classList.add("hidden");
      syncGenerateAvailability();

      if (!info.has_audio) {
        if (enableCustomAudio) {
          if (voiceRecordUnlocked || uploadAudioUnlocked) {
            showToast("Este video no tiene audio: usa «Grabar mi voz» o «Subir audio».");
          } else {
            showToast("Este video no tiene audio. Desbloquea «Grabar mi voz» o «Subir audio» con su código.");
          }
        } else {
          showToast("Este video no tiene audio. Elige un video con sonido.", true);
        }
      }
    } catch (err) {
      currentVideo = null;
      if (timeline) timeline.clear();
      syncGenerateAvailability();
      metaEl.textContent = err.message;
      showToast(err.message, true);
    } finally {
      hideBusy();
    }
  }

  function initVideoEditor() {
    const player = $("vPlayer");
    const mount = $("vTimelineMount");

    timeline = new VideoTimeline(mount, player, {
      maxDuration,
      onChange: () => syncGenerateAvailability(),
    });

    wireDropzone($("vDropzone"), $("vFileInput"), handleVideoUpload);
    wireDropzone($("vAudDropzone"), $("vAudFileInput"), handleUploadAudio);

    document.querySelectorAll(".seg-btn[data-audio-mode]").forEach((btn) => {
      btn.addEventListener("click", () => setAudioMode(btn.dataset.audioMode));
    });

    async function handleUnlockFeatureSubmit() {
      const inputEl = $("vFeatureLockInput");
      const errEl = $("vFeatureLockErr");
      const btn = $("btnUnlockFeature");
      if (!inputEl || (audioMode !== "record" && audioMode !== "upload")) return;

      const code = (inputEl.value || "").trim();
      if (!code) {
        if (errEl) {
          errEl.textContent = "Escribe el código de desbloqueo.";
          errEl.classList.remove("hidden");
        }
        inputEl.focus();
        return;
      }

      const feature = audioMode === "record" ? "voice_record" : "upload_audio";
      setButtonLoading(btn, true, "Verificando...");
      try {
        const res = await apiJson("/api/unlock-feature", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ feature, code }),
        });
        voiceRecordUnlocked = Boolean(res.voice_record_unlocked);
        uploadAudioUnlocked = Boolean(res.upload_audio_unlocked);
        syncLockIcons();
        setAudioMode(audioMode);
        showToast(
          feature === "voice_record"
            ? "«Grabar mi voz» desbloqueado permanentemente."
            : "«Subir audio» desbloqueado permanentemente."
        );
      } catch (err) {
        if (errEl) {
          errEl.textContent = err.message;
          errEl.classList.remove("hidden");
        }
        inputEl.classList.remove("feature-lock-shake");
        void inputEl.offsetWidth;
        inputEl.classList.add("feature-lock-shake");
        showToast(err.message, true);
      } finally {
        setButtonLoading(btn, false);
      }
    }

    $("btnUnlockFeature")?.addEventListener("click", handleUnlockFeatureSubmit);
    $("vFeatureLockInput")?.addEventListener("keydown", (e) => {
      if (e.key === "Enter") {
        e.preventDefault();
        handleUnlockFeatureSubmit();
      }
    });

    $("btnVoiceRecord")?.addEventListener("click", async () => {
      if (!enableCustomAudio || !voiceRecordUnlocked) return;
      if (isRecording) {
        await finishRecordingAndLoad();
        return;
      }

      stopPreview();
      try {
        const res = await apiJson("/api/audio/record/start", { method: "POST" });
        const limitSec = Number(res.max_sec) || maxDuration;
        isRecording = true;
        isStoppingRecord = false;
        setVoiceUiRecording(true);
        $("vVoicePlayer")?.classList.add("hidden");
        $("vVoiceActions")?.classList.add("hidden");
        if ($("vVoiceTimer")) $("vVoiceTimer").textContent = `0.0s / ${limitSec.toFixed(1)}s`;
        if ($("vVoiceStatus")) $("vVoiceStatus").textContent = "Grabando...";

        if ($("vVoiceSyncVideo")?.checked && currentVideo && timeline) {
          const sel = timeline.getSelection();
          const vp = $("vPlayer");
          if (vp) {
            vp.muted = true;
            vp.currentTime = sel.start;
            vp.play().catch(() => {});
          }
        }

        syncGenerateAvailability();

        recordPollTimer = setInterval(async () => {
          if (!isRecording || isStoppingRecord) return;
          try {
            const st = await apiJson("/api/audio/record/status");
            const elapsed = Number(st.elapsed_sec) || 0;
            const mSec = Number(st.max_sec) || limitSec;
            if ($("vVoiceTimer")) {
              $("vVoiceTimer").textContent = `${elapsed.toFixed(1)}s / ${mSec.toFixed(1)}s`;
            }
            if (st.completed && !st.recording) {
              await finishRecordingAndLoad();
            }
          } catch {
            // ignore transient polling error
          }
        }, 200);
      } catch (err) {
        isRecording = false;
        setVoiceUiRecording(false);
        showToast(err.message, true);
        syncGenerateAvailability();
      }
    });

    $("btnVoicePreviewWithVideo")?.addEventListener("click", () => {
      if (!voiceAudio) return;
      const dur = Math.min(maxDuration, Math.max(0.3, Number(voiceAudio.duration) || maxDuration));
      previewCustomAudio($("vVoicePlayer"), 0, dur);
    });

    $("btnVoiceClear")?.addEventListener("click", clearVoiceRecording);

    $("vAudStartRange")?.addEventListener("input", () => {
      updateUploadAudioTrim();
      const ap = $("vAudPlayer");
      if (ap) ap.currentTime = parseFloat($("vAudStartRange").value) || 0;
    });
    $("vAudDurRange")?.addEventListener("input", updateUploadAudioTrim);

    document.querySelectorAll(".btn-preset-vaud").forEach((b) => {
      b.addEventListener("click", () => {
        const durRange = $("vAudDurRange");
        if (!durRange) return;
        const maxD = parseFloat(durRange.max) || maxDuration;
        const target = Math.min(maxD, maxDuration, parseFloat(b.dataset.dur));
        durRange.value = target.toFixed(1);
        updateUploadAudioTrim();
      });
    });

    $("btnUploadPreviewWithVideo")?.addEventListener("click", () => {
      if (!uploadedAudio) return;
      const aStart = parseFloat($("vAudStartRange")?.value || "0") || 0;
      const dur = parseFloat($("vAudDurRange")?.value || "5") || 5;
      previewCustomAudio($("vAudPlayer"), aStart, dur);
    });

    $("btnUploadClear")?.addEventListener("click", clearUploadedAudio);

    const packInput = $("vPackName");
    if (packInput) {
      packInput.value = getSavedTargetFolder();
      packInput.addEventListener("input", () => {
        saveTargetFolder(packInput.value);
        syncVideoFolderChips();
      });
    }
    syncVideoFolderChips();

    $("vVolDb")?.addEventListener("input", () => {
      $("vVolDbVal").textContent = $("vVolDb").value;
    });

    $("btnGenerateVideo")?.addEventListener("click", async () => {
      if (!currentVideo || !timeline) return;
      const sel = timeline.getSelection();
      if (sel.isOverLimit || sel.duration > maxDuration) {
        showToast(
          `El fragmento dura ${sel.duration.toFixed(2)} s (máximo ${maxDuration.toFixed(1)} s).`,
          true
        );
        syncGenerateAvailability();
        return;
      }
      if (!sel.isValid) {
        showToast("Selecciona un fragmento válido.", true);
        return;
      }

      if (!isModeUnlocked(audioMode)) {
        showToast("Esta función está cerrada. Ingresa su código para desbloquearla.", true);
        return;
      }
      if (audioMode === "record" && !voiceAudio) {
        showToast("Primero graba tu voz.", true);
        return;
      }
      if (audioMode === "upload" && !uploadedAudio) {
        showToast("Primero selecciona un archivo de audio.", true);
        return;
      }

      stopPreview();
      const btn = $("btnGenerateVideo");
      const resultBox = $("vResultBox");
      isGenerating = true;
      setButtonLoading(btn, true, "Generando...");
      if (resultBox) {
        resultBox.classList.remove("hidden");
        resultBox.innerHTML = `<div class="inline-loader"><span class="mini-spinner" aria-hidden="true"></span><span>Generando sticker con audio...</span></div>`;
      }
      showBusy({
        title: "Generando sticker con audio",
        steps: [
          "Extrayendo y procesando audio OGG...",
          "Codificando animación WebP 512×512...",
          "Optimizando tamaño para WhatsApp...",
          "Inyectando metadatos del sticker...",
        ],
        hint: "No cierres la app mientras termina el proceso.",
      });

      try {
        let res;
        if (audioMode === "original") {
          res = await apiJson("/api/generate/video", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
              video_file: currentVideo.stored_name,
              start: sel.start,
              duration: sel.duration,
              fit_mode: $("vFitMode").value,
              normalize_audio: $("vNormalize").checked,
              volume_db: parseFloat($("vVolDb").value),
              name: $("vName").value,
              description: fixedDescription || $("vDescription")?.value || "",
              folder: $("vPackName").value,
            }),
          });
        } else {
          const targetAudio = audioMode === "record" ? voiceAudio : uploadedAudio;
          const aStart = audioMode === "upload" ? (parseFloat($("vAudStartRange")?.value || "0") || 0) : 0;
          const dur = audioMode === "upload"
            ? (parseFloat($("vAudDurRange")?.value || "5") || 5)
            : Math.min(maxDuration, Math.max(0.3, Number(voiceAudio.duration) || sel.duration));

          res = await apiJson("/api/generate/combo", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
              visual_file: currentVideo.stored_name,
              audio_file: targetAudio.stored_name,
              audio_source: audioMode,
              visual_start: sel.start,
              visual_end: sel.end,
              audio_start: aStart,
              duration: dur,
              loop_visual: $("vLoopVisual")?.checked !== false,
              fit_mode: $("vFitMode").value,
              normalize_audio: $("vNormalize").checked,
              volume_db: parseFloat($("vVolDb").value),
              name: $("vName").value,
              description: fixedDescription || $("vDescription")?.value || "",
              folder: $("vPackName").value,
            }),
          });
        }

        saveTargetFolder($("vPackName").value);
        renderResultCard(resultBox, res, {
          onSendWa: sendDirectToWhatsApp,
        });
        await loadOutputs();
        showToast("Sticker generado.");
        resultBox?.scrollIntoView({ behavior: "smooth", block: "nearest" });
      } catch (err) {
        if (resultBox) {
          resultBox.classList.add("hidden");
          resultBox.innerHTML = "";
        }
        showToast(err.message, true);
      } finally {
        hideBusy();
        isGenerating = false;
        setButtonLoading(btn, false);
        syncGenerateAvailability();
      }
    });
  }

  return { initVideoEditor, stopPreview, cancelActiveRecording, configure };
});

  /* === main.js === */
Studio.define("main", (use) => {
  const { $ } = use("core/dom");
  const { apiJson } = use("core/api");
  const { initThemeToggle } = use("components/themeToggle");
  const { initTabs } = use("components/tabs");
  const { initStatusBar } = use("components/statusBar");
  const { initWhatsappPanel, refreshWaStatus } = use("features/whatsappPanel");
  const { initOutputsGallery, loadOutputs, stopAllAudio, setSwitchToVideoHandler } = use("features/outputsGallery");
  const {
    initVideoEditor,
    stopPreview: stopVideoPreview,
    cancelActiveRecording,
    configure: configureVideoEditor,
  } = use("features/videoEditor");

  initThemeToggle();
  initWhatsappPanel();
  initOutputsGallery();
  initVideoEditor();

  function applyMobileInfo(info) {
    const badge = $("editionBadge");
    if (badge) {
      badge.textContent = "V2";
      badge.classList.remove("hidden");
    }
    configureVideoEditor({
      maxDuration: Number(info.max_duration_sec) || 20,
      enableCustomAudio: Boolean(info.enable_custom_audio),
      voiceRecordUnlocked: Boolean(info.voice_record_unlocked),
      uploadAudioUnlocked: Boolean(info.upload_audio_unlocked),
      fixedDescription: info.fixed_description || "",
    });
  }

  apiJson("/api/mobile/info")
    .then(applyMobileInfo)
    .catch(() => {
      setTimeout(() => {
        apiJson("/api/mobile/info").then(applyMobileInfo).catch(() => {});
      }, 800);
    });

  window.__onAppResume = () => {
    refreshWaStatus();
  };

  const tabs = initTabs({
    onLeave(tabId) {
      if (tabId === "tab-video") {
        cancelActiveRecording();
        stopVideoPreview();
      }
      if (tabId === "tab-outputs") {
        stopAllAudio();
      }
    },
    onEnter(tabId) {
      if (tabId === "tab-outputs") loadOutputs();
      if (tabId === "tab-wa") refreshWaStatus();
    },
  });

  setSwitchToVideoHandler(() => tabs.activate("tab-video"));
  loadOutputs();

  initStatusBar({
    onOpenWa: () => tabs.activate("tab-wa"),
  });
});

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", () => Studio.use("main"));
  } else {
    Studio.use("main");
  }
})();
