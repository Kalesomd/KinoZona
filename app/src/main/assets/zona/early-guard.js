/*
 * KINO early-guard.js
 * Ранний (до готовности страницы) и идемпотентный слой для Zona:
 *  - не позволяет сайту автоматически фокусировать поля ввода и открывать
 *    экранную клавиатуру при открытии/переходе на страницу;
 *  - сбрасывает сохранённое состояние поискового модального окна Zona, чтобы
 *    оно не открывалось само на каждой странице;
 *  - скрывает и отключает комментарии (CSS + inert/aria-hidden);
 *  - предоставляет адаптеру API allowTextFocus()/isTextAllowed().
 */
(function () {
    'use strict';
    if (window.__kinoEarly) return;

    var guard = {
        lastPointerAt: 0,
        allowUntil: 0,
        isAllowed: function () {
            var now = Date.now();
            if (this.allowUntil > now) return true;
            if (this.lastPointerAt > 0 && now - this.lastPointerAt < 1500) return true;
            return false;
        },
        allowTextFocus: function (ms) {
            this.allowUntil = Date.now() + (ms || 1500);
            return true;
        },
        markGesture: function (ev) {
            if (ev && ev.isTrusted === false) return;
            this.lastPointerAt = Date.now();
        }
    };
    window.__kinoEarly = guard;

    function isElement(n) { return !!n && n.nodeType === 1; }

    function isTextEntry(el) {
        if (!isElement(el)) return false;
        if (el.isContentEditable) return true;
        if (el.tagName === 'TEXTAREA') return true;
        if (el.tagName === 'INPUT') {
            var t = (el.getAttribute('type') || 'text').toLowerCase();
            return ['text', 'search', 'email', 'url', 'tel', 'password', 'number'].indexOf(t) !== -1;
        }
        return false;
    }

    function stripAutofocus(root) {
        if (!root) return;
        try {
            if (isElement(root) && root.hasAttribute && root.hasAttribute('autofocus')) {
                root.removeAttribute('autofocus');
            }
            var scope = isElement(root) ? root : document;
            if (scope && scope.querySelectorAll) {
                var nodes = scope.querySelectorAll('[autofocus]');
                for (var i = 0; i < nodes.length; i++) nodes[i].removeAttribute('autofocus');
            }
        } catch (e) { /* ignore */ }
    }

    function blurIfUnexpected(el) {
        if (!isTextEntry(el)) return;
        if (guard.isAllowed()) return;
        try { el.blur(); } catch (e) { /* ignore */ }
        try {
            if (document.activeElement === el && el.readOnly === false) el.blur();
        } catch (e2) { /* ignore */ }
    }

    function resetSearchModalState() {
        try {
            if (window.localStorage && localStorage.getItem('mary-spotlight-modal') === 'true') {
                localStorage.setItem('mary-spotlight-modal', 'false');
            }
        } catch (e) { /* ignore */ }
        var dlg = null;
        try { dlg = document.getElementById('marySpotlight'); } catch (e2) { dlg = null; }
        if (dlg && dlg.open && !guard.isAllowed()) {
            try {
                var ev = new KeyboardEvent('keydown', {
                    key: 'Escape', code: 'Escape', keyCode: 27, which: 27, bubbles: true
                });
                dlg.dispatchEvent(ev);
                document.dispatchEvent(new KeyboardEvent('keydown', {
                    key: 'Escape', code: 'Escape', keyCode: 27, which: 27, bubbles: true
                }));
            } catch (e3) { /* ignore */ }
            if (dlg.open) {
                try { dlg.close(); } catch (e4) { /* ignore */ }
            }
            try { localStorage.setItem('mary-spotlight-modal', 'false'); } catch (e5) { /* ignore */ }
        }
        var active = document.activeElement;
        if (isTextEntry(active) && !guard.isAllowed()) {
            try { active.blur(); } catch (e6) { /* ignore */ }
        }
    }

    function injectCommentStyle() {
        if (document.getElementById('kino-comment-style')) return true;
        var parent = document.head || document.documentElement;
        if (!parent) return false;
        try {
            var style = document.createElement('style');
            style.id = 'kino-comment-style';
            style.textContent =
                '[wire\\:name^="cinema.movie-comment"],#form-comment{' +
                'display:none!important;visibility:hidden!important;' +
                'height:0!important;max-height:0!important;overflow:hidden!important;' +
                'margin:0!important;padding:0!important;border:0!important;' +
                'opacity:0!important;pointer-events:none!important;}';
            parent.appendChild(style);
            return true;
        } catch (e) { return false; }
    }

    function markComments(root) {
        try {
            var scope = isElement(root) ? root : document;
            if (!scope || !scope.querySelectorAll) return;
            var nodes = scope.querySelectorAll('[wire\\:name^="cinema.movie-comment"],#form-comment');
            for (var i = 0; i < nodes.length; i++) {
                var n = nodes[i];
                try {
                    n.setAttribute('inert', '');
                    n.setAttribute('aria-hidden', 'true');
                    n.classList.add('kino-comment-hidden');
                } catch (e) { /* ignore */ }
            }
        } catch (e2) { /* ignore */ }
    }

    ['pointerdown', 'touchstart', 'mousedown', 'click'].forEach(function (name) {
        window.addEventListener(name, function (ev) { guard.markGesture(ev); }, true);
    });

    document.addEventListener('focusin', function (ev) { blurIfUnexpected(ev.target); }, true);

    window.addEventListener('pageshow', function () {
        guard.lastPointerAt = 0;
        guard.allowUntil = 0;
        stripAutofocus(document);
        resetSearchModalState();
        injectCommentStyle();
        markComments(document);
    }, true);

    function persistClosed() {
        try {
            if (window.localStorage) localStorage.setItem('mary-spotlight-modal', 'false');
        } catch (e) { /* ignore */ }
    }
    window.addEventListener('pagehide', persistClosed, true);
    window.addEventListener('beforeunload', persistClosed, true);
    document.addEventListener('livewire:navigating', function () {
        persistClosed();
        resetSearchModalState();
    }, true);

    if (!injectCommentStyle()) {
        document.addEventListener('DOMContentLoaded', injectCommentStyle);
    }
    stripAutofocus(document);
    resetSearchModalState();
    markComments(document);

    function scheduleReset() {
        resetSearchModalState();
        stripAutofocus(document);
        injectCommentStyle();
        markComments(document);
    }
    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', scheduleReset);
    }
    try {
        setTimeout(scheduleReset, 60);
        setTimeout(scheduleReset, 360);
    } catch (e7) { /* ignore */ }

    try {
        var observer = new MutationObserver(function (mutations) {
            for (var i = 0; i < mutations.length; i++) {
                var m = mutations[i];
                if (m.type === 'childList') {
                    for (var j = 0; j < m.addedNodes.length; j++) {
                        var n = m.addedNodes[j];
                        if (!isElement(n)) continue;
                        stripAutofocus(n);
                        if (n.matches && n.matches('[wire\\:name^="cinema.movie-comment"],#form-comment')) {
                            try {
                                n.setAttribute('inert', '');
                                n.setAttribute('aria-hidden', 'true');
                                n.classList.add('kino-comment-hidden');
                            } catch (e3) { /* ignore */ }
                        } else {
                            markComments(n);
                        }
                    }
                }
            }
        });
        var observeTarget = document.documentElement;
        if (observeTarget) {
            observer.observe(observeTarget, { childList: true, subtree: true });
        } else {
            document.addEventListener('DOMContentLoaded', function () {
                try { observer.observe(document.documentElement, { childList: true, subtree: true }); } catch (e) { /* ignore */ }
            });
        }
    } catch (eObs) { /* ignore */ }
})();
