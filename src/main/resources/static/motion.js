/* Krikbuzz Live — motion layer (GSAP).
   Everything is gated behind prefers-reduced-motion: no-preference.
   Deliberately separate from app.js so functional logic never depends on motion. */
"use strict";

(function () {
  // Chart hook is always present (no-op by default); the reduced-motion-aware
  // implementation below replaces it only when motion is allowed.
  const KrikMotion = window.KrikMotion = window.KrikMotion || {};
  KrikMotion.charts = function () {};

  if (typeof gsap === "undefined") return; // graceful when CDN offline

  const mm = gsap.matchMedia();

  mm.add("(prefers-reduced-motion: no-preference)", () => {
    /* 1. Entrance: sections rise in softly on load. */
    gsap.from(".section", {
      y: 14,
      opacity: 0,
      duration: 0.55,
      ease: "power2.out",
      stagger: 0.08,
      clearProps: "transform,opacity",
    });

    /* 1b. Replay the entrance when the app view is revealed (login/signup). */
    const appView = document.getElementById("appView");
    if (appView) {
      const revealObserver = new MutationObserver(() => {
        if (!appView.hidden) {
          gsap.fromTo("#appView .section",
            { y: 14, opacity: 0 },
            { y: 0, opacity: 1, duration: 0.5, ease: "power2.out", stagger: 0.06, clearProps: "transform,opacity" });
        }
      });
      revealObserver.observe(appView, { attributes: true, attributeFilter: ["hidden"] });
    }

    /* 2. Live dot: calm pulse. */
    gsap.to(".live-dot", { opacity: 0.35, duration: 1.4, ease: "sine.inOut", yoyo: true, repeat: -1 });

    /* 3. Feed / chat: new items slide in. */
    const animateIn = (li) => {
      gsap.fromTo(li, { opacity: 0, y: 10 }, { opacity: 1, y: 0, duration: 0.4, ease: "power2.out", clearProps: "transform" });
    };
    const observeList = (listId) => {
      const list = document.getElementById(listId);
      if (!list) return;
      const observer = new MutationObserver((mutations) => {
        for (const mutation of mutations) {
          for (const node of mutation.addedNodes) {
            if (node.nodeType === Node.ELEMENT_NODE && !node.classList.contains("empty")) {
              animateIn(node);
            }
          }
        }
      });
      observer.observe(list, { childList: true });
    };
    observeList("feed");
    observeList("chat");

    /* 4. Score: count-up when the total changes. */
    const scoreEl = document.getElementById("scoreRuns");
    if (scoreEl) {
      let from = parseInt(scoreEl.textContent, 10) || 0;
      let lastWrittenByUs = scoreEl.textContent;
      const counter = { v: from };
      const observer = new MutationObserver(() => {
        const text = scoreEl.textContent;
        if (text === lastWrittenByUs) return; // our own tween frame
        const to = parseInt(text, 10);
        if (!Number.isFinite(to) || to === from) return;
        gsap.killTweensOf(counter);
        counter.v = from;
        gsap.to(counter, {
          v: to,
          duration: 0.6,
          ease: "power1.out",
          onUpdate: () => {
            const v = Math.round(counter.v);
            scoreEl.textContent = v;
            lastWrittenByUs = String(v);
          },
          onComplete: () => {
            from = to;
            scoreEl.textContent = to;
            lastWrittenByUs = String(to);
          },
        });
      });
      observer.observe(scoreEl, { childList: true, characterData: true, subtree: true });
    }

    /* 5. Charts: bars grow from the baseline; worm line draws in.
       mode "all" = first render / innings change, "new" = a new over just began,
       "none" = same over updated (bars are already at their final SVG geometry). */
    KrikMotion.charts = function (root, mode) {
      if (!root || !mode || mode === "none") return;
      const bars = root.querySelectorAll(mode === "new" ? ".m-bar-new" : ".m-bar");
      if (bars.length) {
        gsap.fromTo(bars, { scaleY: 0 }, {
          scaleY: 1,
          transformOrigin: "50% 100%",
          duration: 0.45,
          stagger: mode === "all" ? 0.018 : 0,
          ease: "power2.out",
          clearProps: "transform",
        });
      }
      if (mode === "all") {
        const line = root.querySelector(".c-worm-line");
        if (line && typeof line.getTotalLength === "function") {
          const len = line.getTotalLength();
          gsap.fromTo(line,
            { strokeDasharray: len, strokeDashoffset: len },
            { strokeDashoffset: 0, duration: 0.9, ease: "power2.out", clearProps: "strokeDasharray,strokeDashoffset" });
        }
        const area = root.querySelector(".c-worm-area");
        if (area) {
          gsap.fromTo(area, { opacity: 0 }, { opacity: 1, duration: 0.9, ease: "power1.out", clearProps: "opacity" });
        }
      } else {
        const lastDot = root.querySelector(".c-worm-dot-last");
        if (lastDot) {
          gsap.fromTo(lastDot,
            { scale: 0, transformOrigin: "50% 50%" },
            { scale: 1, duration: 0.4, ease: "back.out(2)", clearProps: "transform" });
        }
      }
      if (mode === "all") {
        // New charts: reveal on first draw / innings change.
        gsap.fromTo(root.querySelectorAll("#rrChart .c-rr-line"),
          { opacity: 0 }, { opacity: 1, duration: 0.7, ease: "power1.out", clearProps: "opacity" });
        const segs = root.querySelectorAll("#battersChart .b-seg-dot, #battersChart .b-seg-one, #battersChart .b-seg-two, #battersChart .b-seg-four, #battersChart .b-seg-six");
        gsap.fromTo(segs,
          { scaleY: 0, transformOrigin: "50% 50%" },
          { scaleY: 1, duration: 0.4, stagger: 0.02, ease: "power2.out", clearProps: "transform" });
        gsap.fromTo(root.querySelectorAll("#bowlersChart .bo-bar-runs"),
          { scaleY: 0, transformOrigin: "50% 50%" },
          { scaleY: 1, duration: 0.4, stagger: 0.02, ease: "power2.out", clearProps: "transform" });
      }
    };
    return () => { KrikMotion.charts = function () {}; };
  });
})();
