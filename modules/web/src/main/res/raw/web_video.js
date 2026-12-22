// Keep the media element in its original document and parent, including MSE and DRM sessions.
(() => {
  if (window !== top || window.__sumicarVideo || !window.SumicarVideoEvents) return;
  const events = window.SumicarVideoEvents;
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

  function close() {
    if (!session) return;
    const {id, style, path, video} = session;
    window.visualViewport?.removeEventListener('resize', session.fit);
    window.visualViewport?.removeEventListener('scroll', session.fit);
    restoreSpeed();
    video.style.setProperty('object-fit', session.previousFit, session.fitPriority);
    session = null;
    style.remove();
    for (const node of path) node.removeAttribute('data-sumicar-path');
    video.removeAttribute('data-sumicar-video');
    events.postMessage(String(-id));
  }

  function open(root, playingOnly) {
    if (document.fullscreenElement || !document.body) return false;
    const video = root instanceof HTMLVideoElement ? root : findVideo(root, playingOnly);
    if (!video || !video.isConnected || video.getRootNode() !== document) return false;
    if (session) return session.video === video ? session.id : false;

    // Transforms and containment on player wrappers otherwise trap a fixed-position child.
    const path = [];
    for (let node = video.parentElement; node; node = node.parentElement) {
      path.push(node);
      node.setAttribute('data-sumicar-path', '');
    }
    video.setAttribute('data-sumicar-video', '');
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
    // A player ID selector with !important can beat the fullscreen stylesheet.
    const previousFit = video.style.objectFit;
    const fitPriority = video.style.getPropertyPriority('object-fit');
    video.style.setProperty('object-fit', 'var(--sumicar-fit, contain)', 'important');
    session = {id, video, path, style, fit, previousFit, fitPriority};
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

  function command(id, action, value) {
    if (!session || session.id !== id) return null;
    const v = session.video;
    if (action === 'exit' || !v.isConnected || !session.style.isConnected ||
        v.parentElement !== session.path[0]) {
      close();
      return null;
    }
    const previous = navigation(v, false);
    const next = navigation(v, true);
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
          // The sheet lives outside the video path and needs WebView touch input.
          close();
          button.click();
          return null;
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
    return [v.paused, v.currentTime, min, Number.isFinite(max) ? max : 0, v.playbackRate, !!previous, !!next];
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

  window.__sumicarVideo = {
    open: playingOnly => open(document, playingOnly), command,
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
