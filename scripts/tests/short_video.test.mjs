import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';

const script = readFileSync(new URL('../../modules/web/src/main/res/raw/short_video.js', import.meta.url), 'utf8');

function feed(hostname = 'm.youtube.com', pathname = '/shorts/1', options = {}) {
  const listeners = {}, timers = new Map(), events = [];
  let now = 0, id = 0;
  function fire(type, target = video) {
    for (const listener of listeners[type] || []) listener({type, target});
  }
  class Video {
    duration = 10;
    readyState = 4;
    currentTime = 1;
    paused = false;
    muted = true;
    top = 0;
    getBoundingClientRect() {
      return {left: 0, right: 300, top: this.top, bottom: this.top + 500, height: 500};
    }
    closest(selector) { return this.ad && selector.includes('ad-showing'); }
    pause() { this.paused = true; fire('pause', this); }
    async play() { this.paused = false; fire('playing', this); }
  }
  const video = new Video();
  const page = {
    videos: [video],
    querySelectorAll(selector) {
      if (selector === 'video') return this.videos;
      if (selector.includes('dialog')) return this.panel ? [video] : [];
      if (selector.includes('next-video') && this.next) return [this.next];
      return [];
    },
    addEventListener(type, listener) { (listeners[type] ||= []).push(listener); },
    dispatchEvent(event) { events.push(event.detail); }
  };
  const handlers = {};
  const mediaSession = {setActionHandler(action, handler) { handlers[action] = handler; }};
  const window = {addEventListener: page.addEventListener, navigator: {mediaSession}};
  const location = {hostname, pathname};
  runInNewContext(script, {
    window, top: window, location, document: page, HTMLVideoElement: Video,
    innerHeight: 500, innerWidth: 300, performance: {now: () => now},
    getComputedStyle: () => ({visibility: 'visible'}),
    CustomEvent: class { constructor(type, {detail}) { this.detail = detail; } },
    setTimeout(callback, delay) { timers.set(++id, {at: now + delay, callback}); return id; },
    clearTimeout(key) { timers.delete(key); }
  });
  function tick(ms) {
    const until = now + ms;
    while (timers.size) {
      const [key, {at, callback}] = [...timers].sort((a, b) => a[1].at - b[1].at)[0];
      if (at > until) break;
      timers.delete(key);
      now = at;
      callback();
    }
    now = until;
  }
  const api = window.SumicarShort;
  api.configure(options);
  function end() {
    video.ended = video.paused = true;
    video.currentTime = video.duration;
    fire('ended');
  }
  return {video, fire, tick, page, api, events, end, location, Video, handlers, mediaSession};
}

test('per-site recognition and manual overrides', () => {
  for (const [host, path] of [['www.tiktok.com', '/'], ['fptplay.vn', '/video-ngan/1'],
      ['www.facebook.com', '/reel/2'], ['instagram.com', '/reels/3']]) {
    assert.equal(feed(host, path).api.active, true);
  }
  for (const host of ['youtube.com', 'notyoutube.com', 'other.example']) {
    const {api} = feed(host, '/watch');
    assert.equal(api.active, false);
    api.configure({mode: 'on'});
    assert.equal(api.active, true);
    api.configure({mode: 'off'});
    assert.equal(api.active, false);
  }
});

test('advance once after 500 ms, report failure once and recover on next clip', () => {
  const {tick, events, end, location, fire} = feed();
  end();
  tick(499);
  assert.equal(events.includes('next'), false);
  tick(1);
  tick(1500);
  end();
  tick(2000);
  assert.deepEqual(events, ['on', 'playing', 'paused', 'next', 'failed']);
  location.pathname = '/shorts/2';
  fire('popstate');
  end();
  tick(500);
  assert.equal(events.at(-1), 'next');
});

test('cancel on navigation, background, gestures, panels, pause or error', () => {
  for (const interrupt of [
    f => f.location.pathname = '/shorts/2', f => f.video.currentSrc = 'new.mp4',
    f => f.api.configure({visible:false}), f => f.fire('pointerdown'),
    f => f.page.panel = true, f => { f.video.ended = false; f.video.pause(); }, f => f.fire('error'),
    f => f.api.configure({autoSwipe: false}), f => f.video.ad = true
  ]) {
    const f = feed();
    f.end();
    interrupt(f);
    f.tick(5000);
    assert.equal(f.events.includes('next'), false, String(interrupt));
  }
});

test('loop threshold and mute preservation', () => {
  const {video, fire, tick, events} = feed(undefined, undefined, {plays: 2});
  for (let loop = 1; loop <= 2; loop++) {
    video.currentTime = 9.9;
    fire('timeupdate');
    video.currentTime = 0;
    video.seeking = true;
    fire('seeking');
    fire('waiting');
    fire('timeupdate');
    video.seeking = false;
    fire('seeked');
    tick(500);
    assert.equal(events.includes('next'), loop === 2);
  }
  assert.equal(video.muted, true);
});

test('user seek and explicit pause do not advance', () => {
  const {video, fire, tick, events, api} = feed();
  video.currentTime = 9.9;
  fire('timeupdate');
  fire('pointerdown');
  video.currentTime = 0;
  fire('seeking');
  fire('seeked');
  tick(1000);
  api.command('pause');
  assert.equal(api.playing, false);
  api.command('play');
  assert.equal(api.playing, true);
  assert.equal(events.includes('next'), false);
  api.command('previous');
  assert.equal(events.at(-1), 'previous');
});

test('live skips after 5s unless user interacted', () => {
  for (const touched of [false, true]) {
    const {video, fire, tick, events} = feed();
    video.duration = Infinity;
    fire('playing');
    tick(4999);
    assert.equal(events.includes('next'), false);
    if (touched) fire('pointerdown');
    tick(1);
    assert.equal(events.includes('next'), !touched);
  }
});

test('try native website control, then adjacent video without advancing twice', () => {
  const {video, page, Video, end, tick, events} = feed();
  const next = new Video();
  next.top = 500;
  page.videos.push(next);
  let clicks = 0;
  page.next = {getBoundingClientRect: () => video.getBoundingClientRect(),
    getAttribute: () => null, click: () => clicks++};
  next.scrollIntoView = () => { next.top = 0; video.top = -500; };
  end();
  tick(5000);
  assert.equal(clicks, 1);
  assert.equal(next.top, 0);
  assert.equal(events.includes('next'), false);
  assert.equal(events.includes('failed'), false);
});

test('replay non-looping video for configured passes and hold while reading comments', () => {
  const {video, end, page, tick, events} = feed(undefined, undefined, {plays: 2});
  page.panel = true;
  end();
  tick(500);
  assert.equal(video.paused, false);
  page.panel = false;
  end();
  tick(500);
  assert.equal(events.includes('next'), false);
  end();
  tick(500);
  assert.equal(events.at(-1), 'next');
});

test('skip ad completion and detect exit from Shorts', () => {
  const {video, fire, end, tick, events, api, location} = feed();
  video.ad = true;
  fire('timeupdate');
  video.ad = false;
  end();
  tick(500);
  assert.equal(events.includes('next'), false);
  location.pathname = '/watch';
  fire('yt-navigate-finish');
  assert.equal(api.active, false);
});

test('restore site media handlers after hiding or disabling the feed', () => {
  const {handlers, api, mediaSession, events} = feed();
  const original = () => {};
  mediaSession.setActionHandler('nexttrack', original);
  handlers.nexttrack();
  assert.equal(events.at(-1), 'next');
  api.configure({visible: false});
  assert.equal(handlers.nexttrack, original);
  api.configure({visible: true});
  handlers.pause();
  assert.equal(api.playing, false);
  handlers.play();
  assert.equal(api.playing, true);
  api.configure({media: false});
  assert.equal(handlers.nexttrack, original);
});

test('native swipe requires a pending transition on the same clip and runs once', () => {
  const {api, end, tick, location} = feed();
  assert.equal(api.nativeSwipe(1), false);
  end();
  tick(500);
  assert.equal(api.nativeSwipe(1), true);
  assert.equal(api.nativeSwipe(1), false);
  api.move(1);
  location.pathname = '/shorts/2';
  assert.equal(api.nativeSwipe(1), false);
});

test('YouTube replay buffering cannot cancel a completed Short', () => {
  for (const ended of [true, false]) {
    const {video, fire, end, tick, events} = feed();
    video.currentTime = 9.9;
    fire('timeupdate');
    if (ended) end();
    video.ended = video.paused = false;
    video.currentTime = 0;
    video.seeking = true;
    fire('seeking');
    fire('waiting');
    if (!ended) {
      video.seeking = false;
      fire('seeked');
      fire('waiting');
    }
    video.readyState = 1;
    tick(499);
    assert.equal(events.includes('next'), false);
    tick(1);
    assert.equal(events.at(-1), 'next');
    video.readyState = 4;
    video.seeking = false;
    fire('seeked');
    fire('playing');
    tick(600);
    assert.equal(events.filter(e => e === 'next').length, 1);
  }
});

test('YouTube ended and the subsequent rewind count as a single play', () => {
  const {video, fire, end, tick, events} = feed(undefined, undefined, {plays: 2});
  end();
  video.ended = video.paused = false;
  video.currentTime = 0;
  fire('seeked');
  tick(200);
  fire('playing');
  tick(500);
  assert.equal(events.includes('next'), false);
  end();
  tick(500);
  assert.equal(events.at(-1), 'next');
});

test('YouTube loop with sparse time updates advances after the first replay', () => {
  const {video, fire, tick, events} = feed();
  video.currentTime = 8.9;
  fire('timeupdate');
  tick(1150);
  video.currentTime = 0.05;
  fire('seeked');
  tick(500);
  assert.equal(events.at(-1), 'next');
});

test('waiting still cancels a pending TikTok transition', () => {
  const {end, fire, tick, events} = feed('www.tiktok.com', '/');
  end();
  fire('waiting');
  tick(500);
  assert.equal(events.includes('next'), false);
});

test('YouTube updates the Shorts URL after playback begins without a navigation event', () => {
  const {video, location, fire, tick, events} = feed();
  location.pathname = '/shorts/2';
  video.currentTime = 9.9;
  fire('timeupdate');
  video.currentTime = 0;
  video.seeking = true;
  fire('seeking');
  fire('waiting');
  video.seeking = false;
  fire('seeked');
  tick(500);
  assert.equal(events.at(-1), 'next');
});

test('YouTube player becomes visible after playing without a scroll event', () => {
  const {video, fire, tick, events} = feed();
  video.top = 500;
  fire('playing');
  video.top = 0;
  video.currentTime = 9.9;
  fire('timeupdate');
  video.currentTime = 0;
  fire('seeked');
  tick(500);
  assert.equal(events.at(-1), 'next');
});

test('YouTube replaces its media blob on replay of the same Short', () => {
  const {video, fire, tick, events} = feed();
  video.currentSrc = 'blob:https://m.youtube.com/first';
  fire('playing');
  video.currentTime = 9.95;
  fire('timeupdate');
  video.currentSrc = 'blob:https://m.youtube.com/replay';
  video.currentTime = 0;
  fire('waiting');
  fire('loadedmetadata');
  fire('playing');
  tick(500);
  assert.equal(events.at(-1), 'next');
});
