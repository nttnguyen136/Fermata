// Keep the media element in its original document and parent, including MSE and DRM sessions.
(() => {
  if (window !== top || window.__sumicarVideo || !window.SumicarVideoEvents) return;
  const events = window.SumicarVideoEvents;
  document.addEventListener('sumicar-short', e => {
    if (typeof e.detail === 'string') events.postMessage('short:' + e.detail);
  });
  let session;
  let serial = Date.now();

  function findVideo(root, playingOnly) {
    const videos = Array.from(root.querySelectorAll('video')).filter(video => {
      const rect = video.getBoundingClientRect();
      if (playingOnly && (video.paused || video.ended || video.muted || video.volume === 0 ||
          rect.bottom <= 0 || rect.right <= 0 || rect.top >= innerHeight || rect.left >= innerWidth)) return false;
      return rect.width && rect.height && getComputedStyle(video).visibility === 'visible' &&
        (video.currentSrc || video.srcObject || video.src || Number.isFinite(video.duration));
    });
    return videos.find(v => !v.paused && !v.ended && !v.muted) ||
      videos.find(v => !v.paused && !v.ended) ||
      videos.find(v => v.closest('#player-container-id')) || videos[0];
  }

  function restoreSpeed() {
    if (session.savedRate != null) {
      session.video.playbackRate = session.savedRate;
      session.savedRate = null;
    }
  }

  function selectVideo(video) {
    session.video = video;
    video.setAttribute('data-sumicar-video', '');
    // A player ID selector with !important can beat the fullscreen stylesheet.
    session.previousFit = video.style.objectFit;
    session.fitPriority = video.style.getPropertyPriority('object-fit');
    video.style.setProperty('object-fit', 'var(--sumicar-fit, contain)', 'important');
  }

  function releaseVideo() {
    const {video, previousFit, fitPriority} = session;
    releaseSheet();
    restoreSpeed();
    video.style.setProperty('object-fit', previousFit, fitPriority);
    video.removeAttribute('data-sumicar-video');
  }

  function close() {
    if (!session) return;
    const {id, style, path} = session;
    window.visualViewport?.removeEventListener('resize', session.fit);
    window.visualViewport?.removeEventListener('scroll', session.fit);
    session.sheet?.querySelector('ytw-scrim button')?.click();
    releaseVideo();
    session = null;
    style.remove();
    for (const node of path) node.removeAttribute('data-sumicar-path');
    events.postMessage(String(-id));
  }

  function open(root, playingOnly) {
    if (window.SumicarShort?.active || document.fullscreenElement || !document.body) return false;
    const video = root instanceof HTMLVideoElement ? root : findVideo(root, playingOnly);
    if (!video || !video.isConnected || video.getRootNode() !== document) return false;
    if (session) return session.video === video ? session.id : false;

    // Transforms and containment on player wrappers otherwise trap a fixed-position child.
    const path = [];
    for (let node = video.parentElement; node; node = node.parentElement) {
      path.push(node);
      node.setAttribute('data-sumicar-path', '');
    }
    const style = document.createElement('style');
    style.textContent = `
      [data-sumicar-path] {
        /* An active scale transition on YouTube otherwise traps the fixed video. */
        transition: none !important;
        transform: none !important; filter: none !important; perspective: none !important;
        contain: none !important; will-change: auto !important; clip-path: none !important;
        container-type: normal !important; content-visibility: visible !important;
        opacity: 1 !important; isolation: auto !important; z-index: auto !important;
      }
      [data-sumicar-path] > :not([data-sumicar-path], [data-sumicar-video]) {
        visibility: hidden !important;
      }
      html[data-sumicar-path] { overflow: hidden !important; background: black !important; }
      video[data-sumicar-video] {
        display: block !important; position: fixed !important; inset: 0 !important;
        margin: 0 !important; padding: 0 !important; border: none !important;
        transform: none !important; transition: none !important; visibility: visible !important;
        object-position: center !important;
        width: 100vw !important; height: 100vh !important; background: black !important;
        max-width: none !important; max-height: none !important; z-index: 2147483647 !important;
      }
      video[data-sumicar-video]::-webkit-media-controls { display: none !important; }
      [data-sumicar-sheet] {
        position: fixed !important; inset: 0 !important; width: 100% !important; height: 100% !important;
        padding: 0 !important; border: none !important; margin: 0 !important;
        background: transparent !important; z-index: 2147483647 !important;
      }
      [data-sumicar-sheet], [data-sumicar-sheet] > ytw-scrim, [data-sumicar-sheet] > bottom-sheet-layout {
        visibility: visible !important;
      }
      [data-sumicar-sheet] > ytw-scrim {
        position: fixed !important; inset: 0 !important; background: #0004 !important;
      }
      [data-sumicar-sheet] > bottom-sheet-layout { position: relative; z-index: 1; }
      [data-sumicar-sheet] .ytSpecBottomSheetLayoutHost {
        position: fixed !important; left: auto !important; right: 8px !important; bottom: 12px !important;
        transform: none !important; margin: 0 !important; width: calc(100vw - 16px) !important;
        max-height: 48vh !important;
      }
      [data-sumicar-sheet] .ytSpecBottomSheetLayoutContentWrapper {
        max-height: none !important; overflow: auto !important; flex: 1;
      }
      @media (orientation: portrait) {
        video[data-sumicar-video][data-sumicar-raised] { object-position: center 27% !important; }
      }
      @media (orientation: landscape) {
        [data-sumicar-sheet] .ytSpecBottomSheetLayoutHost {
          right: min(66px, 8vw) !important; width: min(376px, 52vw) !important;
          max-height: calc(100vh - 24px) !important;
        }
      }
    `;
    document.head.appendChild(style);
    const id = ++serial;
    // Pin to the visible portion of the layout viewport after pinch zoom.
    const viewport = window.visualViewport;
    const bounds = style.sheet && Array.from(style.sheet.cssRules)
        .find(rule => rule.selectorText === 'video[data-sumicar-video]')?.style;
    const fit = () => {
      if (!viewport || !bounds) return;
      bounds.setProperty('left', viewport.offsetLeft + 'px', 'important');
      bounds.setProperty('top', viewport.offsetTop + 'px', 'important');
      bounds.setProperty('width', viewport.width + 'px', 'important');
      bounds.setProperty('height', viewport.height + 'px', 'important');
    };
    fit();
    viewport?.addEventListener('resize', fit);
    viewport?.addEventListener('scroll', fit);
    session = {id, path, style, fit};
    selectVideo(video);
    const box = video.getBoundingClientRect();
    if (!style.sheet || Math.abs(box.left - (viewport?.offsetLeft || 0)) > 2 ||
        Math.abs(box.top - (viewport?.offsetTop || 0)) > 2 ||
        Math.abs(box.width - (viewport?.width || innerWidth)) > 2 ||
        Math.abs(box.height - (viewport?.height || innerHeight)) > 2) {
      close();
      return false;
    }
    return id;
  }

  // Resolve against this video's player only. Clicking a page control does not require
  // leaving CSS fullscreen, even when the player has no JavaScript navigation API.
  function navigation(video, next) {
    const player = video.closest('#movie_player, .html5-video-player');
    const container = video.closest('#player-container-id') || player;
    if (!container) return null;
    const button = container.querySelector(next ? '.ytp-next-button' : '.ytp-prev-button') ||
        container.querySelectorAll('button.player-middle-controls-prev-next-button')[next ? 1 : 0];
    if (button?.disabled || button?.getAttribute('aria-disabled') === 'true') return null;
    const method = next ? 'nextVideo' : 'previousVideo';
    if (typeof player?.[method] === 'function') return () => player[method]();
    return button ? () => button.click() : null;
  }

  // YouTube mounts its sheet outside the player. Promote it without moving
  // the DOM nodes, so its own menu, submenus and dismissal handlers stay intact.
  function releaseSheet() {
    const sheet = session.sheet;
    if (!sheet) return;
    if (session.promoted) {
      if (sheet.matches(':popover-open')) sheet.hidePopover();
      sheet.removeAttribute('popover');
    }
    sheet.removeAttribute('data-sumicar-sheet');
    session.video.removeAttribute('data-sumicar-raised');
    session.sheet = null;
  }

  function settingsVisible() {
    if (!session.settingsUntil) return false;
    const sheet = document.querySelector('bottom-sheet-container:not([hidden])');
    if (sheet !== session.sheet) {
      releaseSheet();
      if (sheet) {
        session.sheet = sheet;
        sheet.setAttribute('data-sumicar-sheet', '');
        session.video.setAttribute('data-sumicar-raised', '');
        session.promoted = !!sheet.showPopover && !sheet.hasAttribute('popover');
        if (session.promoted) {
          sheet.popover = 'manual';
          sheet.showPopover();
        }
      }
    }
    // Allow time for the initial render and replacements between submenus.
    if (sheet) session.settingsUntil = performance.now() + 300;
    if (performance.now() < session.settingsUntil) return true;
    session.settingsUntil = 0;
    return false;
  }

  function command(id, action, value) {
    if (!session || session.id !== id) return null;
    // YouTube may retain the paused element alongside its replacement after Next.
    const active = window.__fermataActiveVideo;
    if (action !== 'exit' && active !== session.video && active instanceof HTMLVideoElement &&
        active.isConnected && active.parentElement === session.path[0] && !active.paused && !active.ended &&
        (session.video.paused || session.video.ended || !session.video.isConnected)) {
      releaseVideo();
      session.seekAt = undefined;
      selectVideo(active);
    }
    const v = session.video;
    if (action === 'exit' || !v.isConnected || !session.style.isConnected ||
        v.parentElement !== session.path[0]) {
      close();
      return null;
    }
    // While the site's settings cover the controls, skip both navigation button lookups.
    const inSettings = action === 'state' && settingsVisible();
    const previous = !inSettings && navigation(v, false);
    const next = !inSettings && navigation(v, true);
    const ranges = v.seekable;
    const min = ranges.length ? ranges.start(0) : 0;
    const max = ranges.length ? ranges.end(ranges.length - 1) : v.duration;
    try {
      switch (action) {
        case 'settings': {
          const player = v.closest('#player-container-id') || v.closest('#movie_player, .html5-video-player');
          const icon = player?.querySelector('.player-settings-icon, .ytp-settings-button, ' +
              'button[aria-label="Settings"], button[aria-label="Cài đặt"]');
          const button = icon?.closest('button, [role="button"]') || icon;
          if (!button || button.disabled || button.getAttribute('aria-disabled') === 'true') break;
          button.click();
          session.settingsUntil = performance.now() + 1000;
          break;
        }
        case 'previous':
        case 'next':
          session.seekAt = undefined;
          (action === 'next' ? next : previous)?.();
          break;
        case 'toggle':
          if (v.paused) v.play().catch(() => {});
          else v.pause();
          break;
        case 'seek':
        case 'skip':
          if (Number.isFinite(max) && max > min) {
            // A site player may take several taps to report its first seek.
            const now = performance.now();
            const from = now - session.seekAt < 500 ? session.target : v.currentTime;
            const target = action === 'skip' ? from + value : value;
            const time = Math.max(min, Math.min(max, target));
            const player = v.closest('#movie_player, .html5-video-player');
            if (typeof player?.seekTo === 'function') player.seekTo(time, true);
            else v.currentTime = time;
            session.seekAt = now;
            session.target = time;
          }
          break;
        case 'rate':
          v.playbackRate = Math.max(0.25, Math.min(2, v.playbackRate + value));
          break;
        case 'hold':
          session.savedRate = v.playbackRate;
          v.playbackRate = 2;
          break;
        case 'release':
          restoreSpeed();
          break;
      }
    } catch (_) { /* Live streams may reject seeking or speed changes. */ }
    return [v.paused, v.currentTime, min, Number.isFinite(max) ? max : 0, v.playbackRate,
      !!previous, !!next, action === 'state' ? inSettings : settingsVisible()];
  }

  function playingSound() {
    const video = findVideo(document, true);
    if (!video) return null;
    const videos = Array.from(document.querySelectorAll('video'));
    // YouTube reorders anonymous videos as feed previews appear and disappear.
    const playerId = video.closest('#movie_player, #player-container-id')?.id || '';
    return [video.volume, video.id, videos.indexOf(video), videos.length, playerId];
  }

  // A menu refresh can also trigger the page reload hook. Restore only once
  // so a late Android callback cannot override a new mute by the user.
  let restoringSound = false;
  function restoreSound(volume, id, index, count, playerId) {
    if (restoringSound) return;
    restoringSound = true;
    const url = location.href;
    function restore() {
      if (location.href !== url) return cancel();
      let video;
      if (id) video = document.getElementById(id);
      else if (playerId) {
        const player = document.getElementById(playerId);
        if (player) video = findVideo(player, false);
      } else {
        const videos = document.querySelectorAll('video');
        if (videos.length === count) video = videos[index];
      }
      if (!(video instanceof HTMLVideoElement) || video.paused || video.ended ||
          !video.getBoundingClientRect().width) return;
      cancel();
      const player = video.closest('#movie_player, .html5-video-player');
      try { player?.unMute?.(); } catch (_) {}
      video.volume = volume;
      video.muted = false;
    }
    function cancel() {
      document.removeEventListener('playing', restore, true);
      clearTimeout(timer);
    }
    const timer = setTimeout(cancel, 15000);
    document.addEventListener('playing', restore, true);
    restore();
  }

  let voicePaused;
  window.__sumicarVideo = {
    open: playingOnly => open(document, playingOnly), command,
    voicePlayback(play) {
      const previous = play && voicePaused?.isConnected && voicePaused.paused && voicePaused;
      const video = session?.video || findVideo(document, true) || previous || findVideo(document, false);
      if (!video) return false;
      voicePaused = play ? null : video;
      if (play) video.play().catch(() => {});
      else video.pause();
      return true;
    },
    playingSound, restoreSound
  };
  if (location.hostname === 'youtube.com' || location.hostname.endsWith('.youtube.com')) {
    // A page-initiated reload bypasses WebView.reload(). Consume the snapshot
    // once, only for a reload of the same video in this tab.
    const soundKey = 'sumicar.reloadSound';
    window.addEventListener('pagehide', () => {
      try {
        sessionStorage.removeItem(soundKey);
        const sound = playingSound();
        if (sound?.[4]) sessionStorage.setItem(soundKey, JSON.stringify([location.href, sound]));
      } catch (_) { /* Storage may be disabled. */ }
    });
    try {
      const saved = sessionStorage.getItem(soundKey);
      sessionStorage.removeItem(soundKey);
      if (saved && performance.getEntriesByType('navigation')[0]?.type === 'reload') {
        const [url, sound] = JSON.parse(saved);
        if (url === location.href && Array.isArray(sound) && sound.length === 5 &&
            sound[0] > 0 && sound[0] <= 1) restoreSound(...sound);
      }
    } catch (_) { /* Storage unavailable or invalid. */ }

    // YouTube rebuilds its controls and can change layouts without the Fullscreen API.
    window.addEventListener('click', event => {
      if (!event.isTrusted || session || document.fullscreenElement) return;
      const button = event.target.closest?.('button.fullscreen-icon, button.ytp-fullscreen-button');
      const player = button?.closest('#player-container-id, #movie_player');
      if (!player) return;
      if (window.SumicarShort?.active) {
        event.preventDefault();
        event.stopImmediatePropagation();
        return;
      }
      const id = open(player);
      if (!id) return;
      event.preventDefault();
      event.stopImmediatePropagation();
      events.postMessage(String(id));
    }, true);
  }

  for (const key of ['requestFullscreen', 'webkitRequestFullscreen', 'webkitRequestFullScreen']) {
    const original = Element.prototype[key];
    if (!original) continue;
    Element.prototype[key] = function (...args) {
      if (window.SumicarShort?.active) return key === 'requestFullscreen' ? Promise.resolve() : undefined;
      const id = (!navigator.userActivation || navigator.userActivation.isActive) && open(this);
      if (id) {
        events.postMessage(String(id));
        if (key === 'requestFullscreen') return Promise.resolve();
        return;
      }
      return original.apply(this, args);
    };
  }
  for (const key of ['exitFullscreen', 'webkitExitFullscreen', 'webkitCancelFullScreen']) {
    const original = Document.prototype[key];
    if (!original) continue;
    Document.prototype[key] = function (...args) {
      if (!session) return original.apply(this, args);
      close();
      if (key === 'exitFullscreen') return Promise.resolve();
    };
  }
  window.addEventListener('pagehide', close);
})();
