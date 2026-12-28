// Short feeds stay in the page. Never replace the player, its source, or its audio settings.
(() => {
  if (window !== top || window.SumicarShort) return;

  const host = location.hostname;
  const youtube = /(^|\.)youtube\.com$/.test(host);
  const tiktok = /(^|\.)tiktok\.com$/.test(host);
  const fpt = /(^|\.)fptplay\.vn$/.test(host);
  const reels = /(^|\.)(facebook|instagram)\.com$/.test(host);
  const panels = [
    'dialog[open]', '[role="dialog"][aria-modal="true"]', 'ytm-bottom-sheet-renderer',
    'ytd-engagement-panel-section-list-renderer[visibility="ENGAGEMENT_PANEL_VISIBILITY_EXPANDED"]',
    '[data-e2e="comment-list"]', '[data-e2e="share-panel"]', '[data-e2e="comment-panel"]',
    '.comments-panel', '.share-panel', '.description-panel', '[data-short-panel]'
  ].join(',');
  const defaults = {mode: 'auto', visible: true, autoSwipe: true, plays: 1, delayMs: 500,
    skipLive: true, liveMs: 5000, media: true};
  // Wait for the host to confirm foreground visibility and site preferences.
  let config = {...defaults, visible: false};
  let active = false, playing = false, current, scrollTimer, pendingSwipe, nativeUntil = 0;
  const emit = detail => document.dispatchEvent(new CustomEvent('sumicar-short', {detail}));
  const visible = () => config.visible && !document.hidden;

  // Chromium can receive Bluetooth actions directly when the web player owns
  // the Android media session. Preserve the site's handlers for ordinary pages.
  const mediaSession = window.navigator?.mediaSession;
  const handlers = new Map();
  const actions = {nexttrack: 'next', previoustrack: 'previous', play: 'play', pause: 'pause'};
  const install = mediaSession?.setActionHandler?.bind(mediaSession);
  let routed = false;
  if (install) {
    mediaSession.setActionHandler = (name, handler) => {
      if (!Object.prototype.hasOwnProperty.call(actions, name)) return install(name, handler);
      handlers.set(name, handler);
      if (!routed) install(name, handler);
    };
  }

  function routeMedia(enabled) {
    if (!install || routed === enabled) return;
    routed = enabled;
    for (const [name, action] of Object.entries(actions)) {
      try {
        install(name, enabled ? () => command(action) : handlers.get(name) || null);
      } catch (_) { /* Older WebViews may support only a subset of actions. */ }
    }
  }

  function area(element) {
    const r = element.getBoundingClientRect();
    const width = Math.min(innerWidth, r.right) - Math.max(0, r.left);
    const height = Math.min(innerHeight, r.bottom) - Math.max(0, r.top);
    if (width <= 0 || height <= 0) return 0;
    const style = getComputedStyle(element);
    return style.visibility === 'visible' && style.opacity !== '0' ? width * height : 0;
  }

  function selected() {
    let best, size = 0;
    for (const video of document.querySelectorAll('video')) {
      const score = area(video);
      if (score > size || (score && score === size && !video.paused)) {
        best = video;
        size = score;
      }
    }
    return best;
  }

  function isFeed(video) {
    const path = location.pathname;
    if (youtube) return /^\/shorts(?:\/|$)/.test(path);
    if (reels) return /^\/reels?(?:\/|$)/.test(path);
    if (tiktok) return /^\/(?:[a-z]{2}(?:-[A-Z]{2})?\/)?(?:foryou|following|friends|explore)?\/?$/.test(path)
      || /^\/@[^/]+\/video\//.test(path) || !!video?.closest('[data-e2e="recommend-list-item-container"]');
    if (fpt && /\/(shorts?|video-ngan|short-videos?|reels?)(\/|$)/i.test(path)) return true;
    // Require a vertically snapping list, not just a portrait player or a short duration.
    for (let node = video?.parentElement; node; node = node.parentElement) {
      if (/^(y|block) /.test(getComputedStyle(node).scrollSnapType) &&
          node.scrollHeight > node.clientHeight && node.querySelectorAll('video').length > 1) return true;
    }
    return false;
  }

  function blocked() {
    return document.activeElement?.matches('input,textarea,[contenteditable="true"]') ||
      Array.from(document.querySelectorAll(panels)).some(area);
  }

  function ad(v) {
    return !!v.closest('.ad-showing,.ad-interrupting,.vjs-ad-playing,[data-ad="true"],[data-e2e="ad-container"]');
  }

  function live(v) {
    return v.duration === Infinity || !!v.closest('.ytp-live,.vjs-live,[data-live="true"],[data-e2e="live-player"]');
  }

  function cancel() {
    pendingSwipe = null;
    if (!current) return;
    clearTimeout(current.timer);
    current.timer = null;
    current.completedShort = false;
  }

  function clipId(video) {
    const src = video?.currentSrc || video?.src || '';
    // A replay may get a fresh MediaSource URL for the same YouTube Short.
    if (youtube && /^\/shorts\/[^/]+/.test(location.pathname) && src.startsWith('blob:')) {
      return location.pathname;
    }
    return location.pathname + '\n' + src;
  }

  // A single video element can be reused for a different clip by a SPA.
  function refresh() {
    const video = config.mode === 'off' ? null : selected();
    const enabled = config.mode === 'on' || (config.mode === 'auto' && isFeed(video));
    if (enabled !== active) {
      active = enabled;
      emit(active ? 'on' : 'off');
    }
    const id = clipId(video);
    if (!active || !video || current?.video !== video || current.id !== id) {
      cancel();
      current = active && video ? {video, id, count: 0, manualUntil: 0, last: video.currentTime, ad: ad(video)} : null;
    }
    const started = !!current && visible() && !video.paused && !video.ended && !video.error;
    if (started !== playing) {
      playing = started;
      emit(playing ? 'playing' : 'paused');
    }
    if (started) current.hasPlayed = true;
    routeMedia(!!current?.hasPlayed && visible() && config.media);
    if (!visible()) cancel();
    const clip = current;
    if (clip && visible() && config.autoSwipe && config.skipLive && !clip.timer && !clip.failed &&
        !clip.touched && !video.paused && !video.error && live(video) && !ad(video)) {
      schedule(clip, config.liveMs);
    }
    return clip;
  }

  function button(direction) {
    const next = direction > 0;
    let selector = next ? '[data-action="next-video"]' : '[data-action="previous-video"]';
    if (youtube) selector += next ? ',#navigation-button-down button' : ',#navigation-button-up button';
    if (tiktok) selector += next ? ',[data-e2e="arrow-right"],[data-e2e="arrow-down"]'
      : ',[data-e2e="arrow-left"],[data-e2e="arrow-up"]';
    if (fpt) selector += next ? ',.swiper-button-next' : ',.swiper-button-prev';
    const labels = next ? ['Next video', 'Video tiếp theo', 'Next reel', 'Video kế tiếp']
      : ['Previous video', 'Video trước', 'Previous reel'];
    if (reels) labels.push(...(next ? ['Next', 'Tiếp'] : ['Previous', 'Trước']));
    for (const label of labels) selector += ',[aria-label="' + label + '"]';
    for (const el of document.querySelectorAll(selector)) {
      if (!el.disabled && el.getAttribute('aria-disabled') !== 'true' && area(el)) return el;
    }
  }

  function adjacent(video, direction) {
    const list = Array.from(document.querySelectorAll('video'));
    const other = list[list.indexOf(video) + direction];
    if (!other) return;
    const rect = other.getBoundingClientRect();
    if (rect.height && (rect.top - video.getBoundingClientRect().top) * direction > 0) return other;
  }

  // Recheck the clip before each fallback. A page that already advanced owns the transition.
  function advance(clip, direction, stage = 0) {
    if (clip !== refresh()) return;
    cancel();
    if (!visible() || blocked() || (stage && (clip.video.error || ad(clip.video)))) return;
    const control = stage === 0 && button(direction);
    const target = !control && stage <= 1 && adjacent(clip.video, direction);
    if (control) control.click();
    else if (target) target.scrollIntoView({block: 'center', behavior: 'smooth'});
    else if (stage <= 2) {
      pendingSwipe = {clip, direction};
      emit(direction > 0 ? 'next' : 'previous');
    } else {
      if (!clip.failed) emit('failed');
      clip.failed = true;
      return;
    }
    const nextStage = control ? 1 : target ? 2 : 3;
    clip.timer = setTimeout(() => advance(clip, direction, nextStage), 1400);
  }

  function schedule(clip, delay) {
    clip.timer = setTimeout(() => {
      const v = clip.video;
      if (clip === refresh() && visible() && !clip.failed && !blocked() && !ad(v) &&
          !v.error && (v.ended || (!v.paused && (clip.completedShort || (!v.seeking && v.readyState >= 2))))) {
        advance(clip, 1);
      } else {
        if (clip === current) cancel();
      }
    }, delay);
  }

  function media(event) {
    const v = event.target;
    if (!(v instanceof HTMLVideoElement) || !visible() || config.mode === 'off') return;
    const type = event.type;
    // YouTube can start playback offscreen and finish updating the URL later.
    // Bind the new clip before its first rewind, while the end position is still available.
    if (type !== 'timeupdate' || (youtube && isFeed(v) && !v.paused &&
        (current?.video !== v || current.id !== clipId(v)))) refresh();
    const clip = current;
    if (!clip || clip.video !== v || !config.autoSwipe) return;
    // YouTube can start buffering a replay before the configured swipe delay expires.
    if (type === 'waiting' && clip.completedShort) return;
    if (type === 'error' || type === 'waiting' || (type === 'pause' && !v.ended)) {
      cancel();
      return;
    }
    // Chromium emits seeking → waiting → timeupdate → seeked on a normal loop.
    // Keep the pre-seek position until playback is ready to resume.
    if (type === 'seeking' || v.seeking) return;
    const now = v.currentTime, last = clip.last;
    const time = performance.now();
    const elapsed = (time - (clip.sampleTime ?? time)) / 1000;
    clip.sampleTime = time;
    clip.last = now;
    const wasAd = clip.ad;
    clip.ad = ad(v);
    if (clip.ad || wasAd || live(v) || clip.failed || clip.timer || v.error) return;
    // Looping HTML media seeks to zero without dispatching "ended".
    const margin = Math.min(0.75, v.duration / 3);
    // WebView may skip the final timeupdate, especially at higher playback speeds.
    const short = youtube && isFeed(v);
    const tolerance = short ? Math.min(v.duration / 3, 2, Math.max(margin, elapsed * (v.playbackRate || 1))) : margin;
    const wrapped = last >= v.duration - tolerance && now < margin && time >= clip.manualUntil;
    if (type === 'seeked' || type === 'playing') clip.manualUntil = 0;
    if (type !== 'ended' && !wrapped) return;
    if (!blocked() && ++clip.count >= config.plays) {
      clip.count = 0;
      clip.completedShort = short;
      schedule(clip, config.delayMs);
    } else if (v.ended) {
      // Non-looping feeds need a replay for subsequent passes. Give the player
      // a chance to switch clips on its own before touching the old element.
      clip.timer = setTimeout(() => {
        clip.timer = null;
        if (clip !== refresh() || !visible() || !v.ended || v.error || ad(v)) return;
        clip.last = 0;
        v.play().catch(() => {});
      }, 100);
    }
  }

  function interaction(event) {
    if (!current) return;
    if (event.type.startsWith('pointer') && performance.now() < nativeUntil) {
      if (event.type === 'pointerup') nativeUntil = 0;
      return;
    }
    current.touched = true;
    current.manualUntil = performance.now() + 600;
    cancel();
  }

  function move(direction) {
    const clip = refresh();
    if (clip && visible()) advance(clip, direction < 0 ? -1 : 1);
  }

  function command(action) {
    if (action === 'next' || action === 'previous') return move(action === 'next' ? 1 : -1);
    const video = refresh()?.video;
    if (!video || !visible()) return;
    interaction({type: 'media'});
    if (action === 'play' || (action === 'toggle' && video.paused)) video.play().catch(() => {});
    else if (action === 'pause' || action === 'toggle') video.pause();
  }

  window.SumicarShort = {
    get active() { return active; },
    get playing() { return playing; },
    configure(options) {
      const next = {...defaults, ...options};
      if (Object.keys(defaults).some(key => config[key] !== next[key])) cancel();
      config = next;
      refresh();
    },
    suspend() {
      config.visible = false;
      cancel();
      routeMedia(false);
      playing = false;
    },
    move, command,
    togglePlay: () => command('toggle'),
    nativeSwipe(direction) {
      const pending = pendingSwipe;
      pendingSwipe = null;
      if (!pending || pending.direction !== direction || pending.clip !== refresh() ||
          !visible() || blocked()) return false;
      nativeUntil = performance.now() + 500;
      return true;
    }
  };
  for (const event of ['playing', 'loadedmetadata', 'ended', 'pause', 'error', 'waiting',
      'timeupdate', 'seeking', 'seeked']) document.addEventListener(event, media, true);
  for (const event of ['pointerdown', 'pointerup', 'wheel', 'keydown']) {
    document.addEventListener(event, interaction, {capture: true, passive: true});
  }
  document.addEventListener('scroll', () => {
    if (!visible() || config.mode === 'off' || (!active && (youtube || reels))) return;
    clearTimeout(scrollTimer);
    scrollTimer = setTimeout(refresh, 150);
  }, {capture: true, passive: true});
  document.addEventListener('visibilitychange', refresh);
  document.addEventListener('yt-navigate-finish', refresh);
  document.addEventListener('DOMContentLoaded', refresh);
  window.addEventListener('popstate', refresh);
  window.addEventListener('pageshow', refresh);
  window.addEventListener('pagehide', () => {
    cancel();
    routeMedia(false);
  });
  window.navigation?.addEventListener('currententrychange', refresh);
  if (window.SumicarVideoEvents) emit('ready');
})();
