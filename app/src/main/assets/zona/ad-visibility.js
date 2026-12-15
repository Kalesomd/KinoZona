/*
 * KINO ad-visibility.js
 * Косметические правила для подтверждённых рекламных элементов.
 *
 * Источники правил (см. specs/001-kino-android-client/research.md):
 *  - подпись/отсчёт «Реклама 1/2» на поверхности плеера Zona (живая проверка
 *    2026-12-15: скрытие подписи не прерывает рекламное видео и переход плеера);
 *  - локальная контрольная страница validation/ads.html (T021): статический
 *    баннер, рекламная подпись, динамический контейнер и оверлей преролла.
 *
 * Рекламные видеопотоки Zona (отдельный video с вращающихся хостов) намеренно
 * не скрываются и не ставятся на паузу: живая проверка показала, что это
 * останавливает переход к основному видео (SC-05 открыт, см. research.md).
 * Скрипт не трогает основное видео, дорожки, постеры, поиск и элементы плеера.
 * Повторное применение выполняется через MutationObserver без постоянного обхода.
 */
(function () {
    'use strict';
    if (window.__kinoAdsInstalled) return;
    window.__kinoAdsInstalled = true;

    // Селекторы только для подтверждённых случаев (Zona pre-roll + контрольная страница).
    var CSS_RULES = [
        '.ad-banner',
        '.ad-label',
        '.ad-slot',
        '.preroll-overlay',
        '[data-kino-ad]',
        '[data-ad]',
        'ins.adsbygoogle'
    ];

    var style = document.createElement('style');
    style.id = 'kino-ad-style';
    style.textContent =
        '.kino-ad-hidden{display:none!important;visibility:hidden!important;' +
        'pointer-events:none!important;margin:0!important;padding:0!important;' +
        'border:0!important;width:0!important;height:0!important;overflow:hidden!important;}';
    (document.head || document.documentElement).appendChild(style);

    function isElement(node) {
        return node && node.nodeType === 1;
    }

    function hide(el, reason) {
        if (!isElement(el)) return;
        if (el === document.body || el === document.documentElement) return;
        if (el.tagName === 'VIDEO') return;
        if (el.classList.contains('kino-ad-hidden')) return;
        el.classList.add('kino-ad-hidden');
        el.setAttribute('data-kino-hidden', reason || 'ad');
    }

    function hideIfMatches(el) {
        if (!isElement(el)) return;
        for (var i = 0; i < CSS_RULES.length; i++) {
            try {
                if (el.matches && el.matches(CSS_RULES[i])) {
                    hide(el, 'cosmetic:' + CSS_RULES[i]);
                    return;
                }
            } catch (e) { /* ignore invalid selector on old WebView */ }
        }
        // Точная подпись рекламного отсчёта «Реклама 1/2» / «Реклама 2/2».
        var text = (el.textContent || '').replace(/\s+/g, ' ').trim();
        if (text.length > 0 && text.length <= 40 && /^Реклама\s+\d+\s*\/\s*\d+$/.test(text)) {
            hide(el, 'label:preroll-counter');
        }
    }

    function scan(root) {
        if (!isElement(root) && root !== document) return;
        if (isElement(root)) {
            hideIfMatches(root);
            var parents = root.querySelectorAll ? root.querySelectorAll('*') : [];
            for (var i = 0; i < parents.length; i++) hideIfMatches(parents[i]);
        } else {
            var all = document.querySelectorAll('body *');
            for (var j = 0; j < all.length; j++) hideIfMatches(all[j]);
        }
    }

    // Первичный проход после появления body.
    function initialScan() {
        if (document.body) {
            scan(document);
        } else {
            document.addEventListener('DOMContentLoaded', function () { scan(document); }, { once: true });
        }
    }
    initialScan();

    var pending = new Set();
    var scheduled = false;
    function flush() {
        scheduled = false;
        if (pending.size === 0) return;
        var nodes = Array.from(pending);
        pending.clear();
        for (var i = 0; i < nodes.length; i++) {
            var n = nodes[i];
            if (isElement(n)) {
                hideIfMatches(n);
                if (n.querySelectorAll) {
                    var inner = n.querySelectorAll('*');
                    for (var k = 0; k < inner.length; k++) hideIfMatches(inner[k]);
                }
            } else if (n && n.nodeType === 3 && isElement(n.parentNode)) {
                hideIfMatches(n.parentNode);
            }
        }
    }
    function scheduleFlush() {
        if (scheduled) return;
        scheduled = true;
        if (window.requestAnimationFrame) window.requestAnimationFrame(flush);
        else setTimeout(flush, 16);
    }

    try {
        var observer = new MutationObserver(function (mutations) {
            for (var i = 0; i < mutations.length; i++) {
                var m = mutations[i];
                if (m.type === 'childList') {
                    for (var j = 0; j < m.addedNodes.length; j++) pending.add(m.addedNodes[j]);
                } else if (m.type === 'characterData') {
                    pending.add(m.target);
                } else if (m.type === 'attributes') {
                    if (m.target && m.target.nodeType === 1) pending.add(m.target);
                }
            }
            if (pending.size > 0) scheduleFlush();
        });
        observer.observe(document.documentElement, {
            childList: true,
            subtree: true,
            characterData: true
        });
    } catch (e) { /* ignore */ }

    window.__kinoAds = {
        scan: function () { scan(document); },
        rules: CSS_RULES.slice()
    };
})();
