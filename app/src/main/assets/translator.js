(function () {
    if (window.__rrInjected) return;
    window.__rrInjected = true;

    const CFG = {
        enabled: true,
        mode: 'all', // 'all', 'titles', 'manual'
        autoCache: true,
        skipSubreddits: true,
        skipUsernames: true,
        blockAds: true
    };

    function ensureAdBlockStyle() {
        if (!CFG.blockAds) return;
        if (document.getElementById('rr-adblock-style')) return;
        const style = document.createElement('style');
        style.id = 'rr-adblock-style';
        style.textContent = `
            shreddit-ad-post,
            shreddit-comments-page-ad,
            shreddit-async-loader[bundlename="ad_post"],
            shreddit-dynamic-ad-link,
            [data-testid="ad-post"],
            [data-promoted="true"],
            shreddit-post[promoted],
            .promotedlink,
            .promoted,
            aside[aria-label*="Promoted"],
            [slot="ad"] {
                display: none !important;
                height: 0 !important;
                overflow: hidden !important;
            }
        `;
        (document.head || document.documentElement).appendChild(style);
    }

    function removePromotedNodes() {
        if (!CFG.blockAds) return;
        ensureAdBlockStyle();
        const adSelectors = [
            'shreddit-ad-post',
            'shreddit-comments-page-ad',
            'shreddit-async-loader[bundlename="ad_post"]',
            '[data-testid="ad-post"]',
            '[data-promoted="true"]',
            'shreddit-post[promoted]',
            '.promotedlink'
        ];
        const nodes = document.querySelectorAll(adSelectors.join(','));
        for (let i = 0; i < nodes.length; i++) {
            nodes[i].remove();
        }
    }

    let reqCounter = 0;
    const pendingCallbacks = {};
    const queuedNodes = new Set();
    let flushTimer = null;
    let cacheTimer = null;

    window.__rrUpdateConfig = function (jsonStr) {
        try {
            const c = JSON.parse(jsonStr);
            Object.assign(CFG, c);
            removePromotedNodes();
            applyToggleState();
            if (CFG.enabled && CFG.mode !== 'manual') {
                scanAndQueue();
            }
        } catch (e) {}
    };

    window.__rrSetTranslated = function (showTranslated) {
        CFG.enabled = !!showTranslated;
        applyToggleState();
        if (CFG.enabled) {
            scanAndQueue();
        }
    };

    window.__rrTranslateNow = function () {
        CFG.enabled = true;
        scanAndQueue(true);
    };

    window.__rrOnTranslated = function (reqId, jsonStr) {
        const cb = pendingCallbacks[reqId];
        if (!cb) return;
        delete pendingCallbacks[reqId];
        try {
            const arr = JSON.parse(jsonStr);
            cb(arr);
        } catch (e) {}
    };

    function applyToggleState() {
        const nodes = document.querySelectorAll('[data-rr-orig]');
        for (let i = 0; i < nodes.length; i++) {
            const el = nodes[i];
            if (CFG.enabled && el.dataset.rrTrans) {
                setElementText(el, el.dataset.rrTrans);
            } else if (!CFG.enabled && el.dataset.rrOrig) {
                setElementText(el, el.dataset.rrOrig);
            }
        }
    }

    function setElementText(el, txt) {
        if (el.nodeType === 3) {
            el.nodeValue = txt;
            return;
        }
        // If element has only a single text node child, update it cleanly
        if (el.childNodes.length === 1 && el.firstChild.nodeType === 3) {
            el.firstChild.nodeValue = txt;
        } else {
            el.textContent = txt;
        }
    }

    function isSkippableElement(el) {
        if (!el || !el.tagName) return true;
        const tag = el.tagName.toUpperCase();
        if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'CODE' || tag === 'PRE' ||
            tag === 'KBD' || tag === 'SVG' || tag === 'NOSCRIPT' || tag === 'TEXTAREA' || tag === 'INPUT') {
            return true;
        }
        if (el.closest && el.closest('code, pre, kbd, svg, [data-rr-skip="1"]')) return true;
        if (CFG.skipSubreddits && el.matches && el.matches('a[href*="/r/"]')) {
            const t = (el.textContent || '').trim();
            if (/^\/?r\/[A-Za-z0-9_]+$/i.test(t)) return true;
        }
        if (CFG.skipUsernames && el.matches && (el.matches('a[href*="/u/"]') || el.matches('a[href*="/user/"]'))) {
            const t = (el.textContent || '').trim();
            if (/^\/?u\/[A-Za-z0-9_-]+$/i.test(t)) return true;
        }
        return false;
    }

    function isTitleElement(el) {
        if (!el || !el.matches) return false;
        return el.matches('h1, h2, h3, [slot="title"], a.title, [data-testid="post-title"], .title a');
    }

    function collectTargetElements(forceManual) {
        const selectors = (CFG.mode === 'titles' && !forceManual)
            ? 'h1, h2, h3, [slot="title"], a.title, [data-testid="post-title"]'
            : 'h1, h2, h3, [slot="title"], a.title, [data-testid="post-title"], [slot="text-body"] p, [slot="comment"] p, .md p, .md li, .usertext-body p';

        const list = document.querySelectorAll(selectors);
        const targets = [];
        for (let i = 0; i < list.length; i++) {
            const el = list[i];
            if (isSkippableElement(el)) continue;
            if (el.dataset.rrDone === '1') continue;
            if (el.children.length > 0) {
                // Only translate leaf-like elements or elements with minimal inline formatting
                // Walk direct text nodes if it has nested links/tags
                const hasBlockChild = el.querySelector('p, div, ul, ol, blockquote, pre');
                if (hasBlockChild) continue;
            }
            const text = (el.textContent || '').trim();
            if (text.length < 3) continue;
            // Skip pure numbers/punctuation
            if (!/[A-Za-z]{2,}/.test(text)) continue;
            targets.push(el);
        }
        return targets;
    }

    function scanAndQueue(forceManual) {
        if (!CFG.enabled) return;
        if (CFG.mode === 'manual' && !forceManual) return;

        const targets = collectTargetElements(forceManual);
        for (let i = 0; i < targets.length; i++) {
            const el = targets[i];
            el.dataset.rrDone = '1';
            queuedNodes.add(el);
        }

        if (queuedNodes.size > 0 && !flushTimer) {
            flushTimer = setTimeout(flushQueue, 120);
        }
        scheduleCache();
    }

    function flushQueue() {
        flushTimer = null;
        if (queuedNodes.size === 0) return;

        const batch = Array.from(queuedNodes).slice(0, 25);
        batch.forEach(n => queuedNodes.delete(n));

        const texts = batch.map(el => {
            const orig = (el.textContent || '').trim();
            el.dataset.rrOrig = orig;
            return orig;
        });

        const reqId = 'r' + (++reqCounter);
        pendingCallbacks[reqId] = function (translatedArr) {
            for (let i = 0; i < batch.length; i++) {
                const el = batch[i];
                const tr = translatedArr[i];
                if (tr && tr !== el.dataset.rrOrig) {
                    el.dataset.rrTrans = tr;
                    if (CFG.enabled) {
                        setElementText(el, tr);
                    }
                }
            }
        };

        if (window.RedditBridge && window.RedditBridge.translateBatch) {
            window.RedditBridge.translateBatch(reqId, JSON.stringify(texts));
        }

        if (queuedNodes.size > 0) {
            flushTimer = setTimeout(flushQueue, 150);
        }
    }

    function scheduleCache() {
        if (!CFG.autoCache) return;
        if (cacheTimer) clearTimeout(cacheTimer);
        cacheTimer = setTimeout(extractAndCachePosts, 1500);
    }

    function extractAndCachePosts() {
        if (!CFG.autoCache || !window.RedditBridge || !window.RedditBridge.cachePosts) return;
        try {
            const posts = [];

            // Modern Reddit (shreddit-post)
            const shPosts = document.querySelectorAll('shreddit-post');
            for (let i = 0; i < shPosts.length; i++) {
                const p = shPosts[i];
                const id = p.getAttribute('id') || p.getAttribute('permalink') || '';
                const titleEl = p.querySelector('[slot="title"]');
                const bodyEl = p.querySelector('[slot="text-body"]');
                const titleOrig = (titleEl && titleEl.dataset.rrOrig) || p.getAttribute('post-title') || (titleEl ? titleEl.textContent.trim() : '');
                const titleRu = (titleEl && titleEl.dataset.rrTrans) || '';
                const bodyOrig = (bodyEl && bodyEl.dataset.rrOrig) || (bodyEl ? bodyEl.innerText.trim() : '');
                const bodyRu = (bodyEl && bodyEl.dataset.rrTrans) || '';

                if (!id || !titleOrig) continue;
                posts.push({
                    id: id,
                    subreddit: p.getAttribute('subreddit-prefixed-name') || ('r/' + (p.getAttribute('subreddit-name') || 'reddit')),
                    author: p.getAttribute('author') || '',
                    title: titleOrig,
                    titleRu: titleRu,
                    body: bodyOrig.slice(0, 8000),
                    bodyRu: bodyRu.slice(0, 8000),
                    score: p.getAttribute('score') || '0',
                    numComments: p.getAttribute('comment-count') || '0',
                    url: p.getAttribute('content-href') || location.href,
                    permalink: p.getAttribute('permalink') || location.pathname,
                    comments: extractCommentsForDetailPage()
                });
            }

            // Old Reddit (.thing.link)
            if (posts.length === 0) {
                const oldPosts = document.querySelectorAll('.thing.link');
                for (let i = 0; i < oldPosts.length; i++) {
                    const p = oldPosts[i];
                    const id = p.getAttribute('data-fullname') || p.getAttribute('data-permalink') || '';
                    const titleEl = p.querySelector('a.title');
                    if (!id || !titleEl) continue;
                    const bodyEl = p.querySelector('.expando .md');
                    posts.push({
                        id: id,
                        subreddit: p.getAttribute('data-subreddit-prefixed') || 'r/reddit',
                        author: p.getAttribute('data-author') || '',
                        title: titleEl.dataset.rrOrig || titleEl.textContent.trim(),
                        titleRu: titleEl.dataset.rrTrans || '',
                        body: bodyEl ? (bodyEl.dataset.rrOrig || bodyEl.innerText.trim()).slice(0, 8000) : '',
                        bodyRu: bodyEl ? (bodyEl.dataset.rrTrans || '').slice(0, 8000) : '',
                        score: p.getAttribute('data-score') || '0',
                        numComments: p.getAttribute('data-comments-count') || '0',
                        url: titleEl.href || location.href,
                        permalink: p.getAttribute('data-permalink') || location.pathname,
                        comments: extractCommentsForDetailPage()
                    });
                }
            }

            if (posts.length > 0) {
                window.RedditBridge.cachePosts(JSON.stringify(posts));
            }
        } catch (e) {}
    }

    function extractCommentsForDetailPage() {
        if (!location.pathname.includes('/comments/')) return [];
        const out = [];
        const shComments = document.querySelectorAll('shreddit-comment');
        for (let i = 0; i < Math.min(shComments.length, 30); i++) {
            const c = shComments[i];
            const author = c.getAttribute('author') || 'user';
            const pEls = c.querySelectorAll('[slot="comment"] p');
            const origParts = [];
            const ruParts = [];
            for (let j = 0; j < pEls.length; j++) {
                origParts.push(pEls[j].dataset.rrOrig || pEls[j].textContent.trim());
                if (pEls[j].dataset.rrTrans) ruParts.push(pEls[j].dataset.rrTrans);
            }
            const orig = origParts.join('\n').trim();
            if (orig) {
                out.push({
                    author: author,
                    text: orig.slice(0, 1500),
                    textRu: ruParts.join('\n').trim().slice(0, 1500)
                });
            }
        }
        if (out.length === 0) {
            const oldComments = document.querySelectorAll('.commentarea .comment');
            for (let i = 0; i < Math.min(oldComments.length, 30); i++) {
                const c = oldComments[i];
                const author = c.getAttribute('data-author') || 'user';
                const md = c.querySelector('.usertext-body .md');
                if (!md) continue;
                const orig = (md.dataset.rrOrig || md.innerText || '').trim();
                if (orig) {
                    out.push({
                        author: author,
                        text: orig.slice(0, 1500),
                        textRu: ''
                    });
                }
            }
        }
        return out;
    }

    // Observe dynamic content (infinite scroll, expanded comments)
    let mutTimer = null;
    const observer = new MutationObserver(function () {
        removePromotedNodes();
        if (mutTimer) clearTimeout(mutTimer);
        mutTimer = setTimeout(function () {
            if (CFG.enabled && CFG.mode !== 'manual') {
                scanAndQueue();
            } else if (CFG.autoCache) {
                scheduleCache();
            }
        }, 350);
    });

    if (document.body) {
        observer.observe(document.body, { childList: true, subtree: true });
    }

    // Initial pass
    removePromotedNodes();
    scanAndQueue();
})();
