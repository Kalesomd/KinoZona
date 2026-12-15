/*
 * KINO touch-gestures.js
 * Касания плеера: двойное касание у левого/правого края перематывает на 10 с,
 * если источник поддерживает перемотку. Обычные касания, свайпы каталога и
 * системная клавиатура не перехватываются.
 */
(function () {
    'use strict';
    if (window.__kinoTouchInstalled) return;
    window.__kinoTouchInstalled = true;

    var lastTapTime = 0;
    var lastTapX = 0;
    var lastTapY = 0;

    function isInteractive(target) {
        if (!target || !target.closest) return false;
        return !!target.closest('button, a, input, select, textarea, [role="button"], [data-kino-controls]');
    }

    function inPlayerSurface(target) {
        if (!target) return false;
        if (target.tagName === 'VIDEO') return true;
        if (target.closest && target.closest('[data-kino-video-surface], [data-kino-player]')) return true;
        return false;
    }

    document.addEventListener('touchend', function (ev) {
        try {
            if (!ev.changedTouches || ev.changedTouches.length !== 1) return;
            var touch = ev.changedTouches[0];
            var target = ev.target;
            if (isInteractive(target)) return;
            if (!inPlayerSurface(target)) return;
            var video = window.__kino && document.querySelector('video');
            if (!video) return;

            var now = Date.now();
            var x = touch.clientX, y = touch.clientY;
            var dt = now - lastTapTime;
            var dist = Math.sqrt((x - lastTapX) * (x - lastTapX) + (y - lastTapY) * (y - lastTapY));
            if (lastTapTime > 0 && dt <= 340 && dist <= 48) {
                lastTapTime = 0;
                var rect = target.tagName === 'VIDEO'
                    ? target.getBoundingClientRect()
                    : (target.closest('[data-kino-video-surface], [data-kino-player]') || target).getBoundingClientRect();
                if (rect.width <= 0) return;
                var rel = (x - rect.left) / rect.width;
                var delta = 0;
                if (rel <= 0.28) delta = -10;
                else if (rel >= 0.72) delta = 10;
                if (delta !== 0) {
                    var ok = false;
                    try { ok = !!(window.__kino && window.__kino.seekBy(delta)); } catch (e) { ok = false; }
                    if (ok) {
                        ev.preventDefault();
                        ev.stopPropagation();
                        if (window.KinoHost && window.KinoHost.onGesture) {
                            try { window.KinoHost.onGesture(delta < 0 ? 'seek_back' : 'seek_forward'); } catch (e2) { /* ignore */ }
                        }
                    }
                }
            } else {
                lastTapTime = now;
                lastTapX = x;
                lastTapY = y;
            }
        } catch (e3) { /* ignore */ }
    }, true);
})();
