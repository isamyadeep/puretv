// PureTV site: footer year, scroll reveals, hero screen switcher, Live TV slider.

const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

const yearEl = document.getElementById('year');
if (yearEl) {
  yearEl.textContent = new Date().getFullYear();
}

const previewImg = document.getElementById('hero-preview-img');
const previewCaption = document.getElementById('hero-preview-caption');
const previewTabs = [...document.querySelectorAll('.seg-btn')];
const previewFigure = document.querySelector('.hero-shot');
const seg = document.querySelector('.seg');
const segThumb = document.querySelector('.seg-thumb');

// The thumb sits under the active tab and slides when the selection moves.
const placeThumb = () => {
  if (!seg || !segThumb) return;
  const active = previewTabs.find((t) => t.classList.contains('is-active'));
  if (!active) return;
  const border = parseFloat(getComputedStyle(seg).borderLeftWidth) || 0;
  const from = seg.getBoundingClientRect().left;
  const to = active.getBoundingClientRect().left;
  // The pill keeps a fixed width and is scaled, so only transform animates.
  const base = 100;
  segThumb.style.transform = 'translate3d(' + (to - from - border) + 'px, 0, 0)'
    + ' scaleX(' + (active.offsetWidth / base) + ')';
};

if (segThumb) {
  segThumb.style.transition = 'none';
  placeThumb();
  requestAnimationFrame(() => { segThumb.style.transition = ''; });
  window.addEventListener('resize', () => {
    segThumb.style.transition = 'none';
    placeThumb();
    requestAnimationFrame(() => { segThumb.style.transition = ''; });
  });
}

if (previewImg && previewCaption && previewTabs.length) {
  // Crossfade the mockup: the next still fades in on a layer above the
  // current one, and the plate underneath only swaps once that layer is up.
  // Nothing renders an empty frame mid-change, and the plate never blanks.
  const ghost = document.getElementById('hero-preview-ghost');
  let previewGen = 0;

  const showPreview = (tab) => {
    const gen = ++previewGen;
    const label = () => {
      previewImg.alt = tab.dataset.alt;
      previewCaption.textContent = tab.dataset.caption;
    };

    if (reducedMotion || !ghost) {
      previewImg.src = tab.dataset.src;
      label();
      return;
    }

    const swapPlate = () => {
      if (gen !== previewGen) return;
      previewImg.src = tab.dataset.src;
      label();
      // Fading the ghost out over the identical still below it is invisible,
      // so it needs no frame juggling.
      const hide = () => {
        if (gen === previewGen) ghost.style.opacity = '0';
      };
      if (previewImg.complete && previewImg.naturalWidth) hide();
      else previewImg.addEventListener('load', hide, { once: true });
    };

    const fadeIn = () => {
      if (gen !== previewGen) return;
      ghost.style.opacity = '1';
      setTimeout(swapPlate, 320);
    };

    ghost.src = tab.dataset.src;
    if (ghost.complete && ghost.naturalWidth) fadeIn();
    else ghost.addEventListener('load', fadeIn, { once: true });
  };

  previewTabs.forEach((tab) => {
    tab.addEventListener('click', () => {
      if (tab.classList.contains('is-active')) return;

      previewTabs.forEach((t) => {
        t.classList.remove('is-active');
        t.setAttribute('aria-selected', 'false');
      });

      tab.classList.add('is-active');
      tab.setAttribute('aria-selected', 'true');

      placeThumb();
      showPreview(tab);
    });
  });

  // Arrow keys move the selection, like the TV remote the page is about.
  const group = seg || tabGroupFallback(previewTabs);
  if (group) {
    group.addEventListener('keydown', (e) => {
      if (e.key !== 'ArrowRight' && e.key !== 'ArrowLeft') return;
      const at = previewTabs.findIndex((t) => t.classList.contains('is-active'));
      const next = (at + (e.key === 'ArrowRight' ? 1 : -1) + previewTabs.length)
        % previewTabs.length;
      if (next === at) return;
      e.preventDefault();
      previewTabs[next].focus();
      previewTabs[next].click();
    });
  }
}

function tabGroupFallback(tabs) {
  return tabs.length ? tabs[0].parentElement : null;
}

// The Live TV strip: no arrows, it is dragged or swiped. A mouse press takes
// the strip by the hand and the snap takes it back when released.
const carousel = document.getElementById('live-carousel');

if (carousel) {
  const slides = [...carousel.querySelectorAll('.slide')];

  const limit = () => Math.max(0, carousel.scrollWidth - carousel.clientWidth);

  // Offset of each screen from the scroller's own edge. Scroll snapping aligns
  // a screen to that edge, so targets taken from the same offset land exactly
  // on a snap point instead of a few pixels beside it.
  const offsets = () => {
    const box = carousel.getBoundingClientRect();
    const last = slides.length - 1;
    return slides.map((s, i) => {
      const r = s.getBoundingClientRect();
      return i === last ? r.right - box.right : r.left - box.left;
    });
  };

  const nearest = () => {
    const points = offsets();
    let best = 0;
    points.forEach((p, i) => {
      if (Math.abs(p) < Math.abs(points[best])) best = i;
    });
    return best;
  };

  const go = (index) => {
    const points = offsets();
    const at = Math.max(0, Math.min(index, points.length - 1));
    carousel.scrollTo({
      left: Math.min(carousel.scrollLeft + points[at], limit()),
      behavior: 'smooth',
    });
  };

  // The remote still works: arrows step one screen at a time.
  carousel.addEventListener('keydown', (e) => {
    if (e.key !== 'ArrowRight' && e.key !== 'ArrowLeft') return;
    e.preventDefault();
    go(nearest() + (e.key === 'ArrowRight' ? 1 : -1));
  });

  let dragging = false;
  let startX = 0;
  let startLeft = 0;
  let startIndex = 0;
  let dragX = 0;

  carousel.addEventListener('pointerdown', (e) => {
    if (e.pointerType !== 'mouse' || e.button !== 0) return;
    // On a phone the screens are stacked, so there is nothing to drag.
    if (carousel.scrollWidth <= carousel.clientWidth + 4) return;
    dragging = true;
    startX = e.clientX;
    startLeft = carousel.scrollLeft;
    startIndex = nearest();
    dragX = 0;
    carousel.classList.add('is-dragging');
    carousel.setPointerCapture(e.pointerId);
  });

  carousel.addEventListener('pointermove', (e) => {
    if (!dragging) return;
    dragX = e.clientX - startX;
    carousel.scrollLeft = startLeft - dragX;
  });

  // A small pull is enough: past a few pixels the strip commits to the next
  // screen in that direction rather than falling back where it started.
  const commit = 28;

  const release = (e) => {
    if (!dragging) return;
    dragging = false;
    carousel.classList.remove('is-dragging');
    if (carousel.hasPointerCapture(e.pointerId)) carousel.releasePointerCapture(e.pointerId);
    if (Math.abs(dragX) > commit) go(startIndex + (dragX < 0 ? 1 : -1));
    else go(startIndex);
  };

  carousel.addEventListener('pointerup', release);
  carousel.addEventListener('pointercancel', release);
}

// The three-step home screen: the screens stack down the page, and whichever
// one holds the middle of the viewport lights its step in the rail beside it.
// On a phone the screens sit inside their own step, so the steps are measured.
const steps = [...document.querySelectorAll('.steps-list .step')];
const stepFrames = [...document.querySelectorAll('.steps-stage .steps-frame')];

if (steps.length) {
  const rail = document.querySelector('.steps-rail');
  let current = steps.findIndex((step) => step.classList.contains('is-active'));

  // The accent rule is one element that slides to whichever step is open,
  // so the move reads as a single gesture rather than a border blinking.
  const placeRail = () => {
    if (!rail) return;
    const inner = steps[current] && steps[current].querySelector('.step-inner');
    if (!inner) return;
    const list = rail.parentElement.getBoundingClientRect();
    const r = inner.getBoundingClientRect();
    rail.style.height = r.height + 'px';
    rail.style.transform = 'translate3d(0, ' + (r.top - list.top) + 'px, 0)';
  };

  const setStep = (index) => {
    if (index === current || index < 0) return;
    current = index;
    steps.forEach((step, i) => step.classList.toggle('is-active', i === index));
    placeRail();
  };

  let queued = false;

  const measure = () => {
    queued = false;
    const tracked = window.innerWidth > 900 && stepFrames.length === steps.length
      ? stepFrames
      : steps;
    const center = window.innerHeight / 2;
    let best = 0;
    let bestGap = Infinity;
    tracked.forEach((el, i) => {
      const r = el.getBoundingClientRect();
      const gap = Math.abs(r.top + r.height / 2 - center);
      if (gap < bestGap) { bestGap = gap; best = i; }
    });
    setStep(best);
  };

  const onScroll = () => {
    if (queued) return;
    queued = true;
    requestAnimationFrame(measure);
  };

  window.addEventListener('scroll', onScroll, { passive: true });
  window.addEventListener('resize', placeRail);
  window.addEventListener('load', placeRail);
  measure();
  placeRail();
}

// The download pill waits until the hero has scrolled away, then steps aside
// once the download panel brings its own button into view.
const hero = document.querySelector('.hero');
const dock = document.getElementById('cta-dock');
const download = document.getElementById('download');

if (hero && dock) {
  let queued = false;

  const syncDock = () => {
    queued = false;
    const heroOut = window.scrollY > hero.offsetTop + hero.offsetHeight - 80;
    const downloadIn = download
      ? download.getBoundingClientRect().top < window.innerHeight - 40
      : false;
    dock.classList.toggle('is-on', heroOut && !downloadIn);
  };

  const onScroll = () => {
    if (queued) return;
    queued = true;
    requestAnimationFrame(syncDock);
  };

  window.addEventListener('scroll', onScroll, { passive: true });
  window.addEventListener('resize', onScroll);
  window.addEventListener('load', syncDock);
  syncDock();
}

const targets = [...document.querySelectorAll('.reveal')];

if (!reducedMotion && 'IntersectionObserver' in window) {
  targets.forEach((el, i) => el.style.setProperty('--d', (i % 3) * 80 + 'ms'));

  const io = new IntersectionObserver((entries) => {
    entries.forEach((entry) => {
      if (entry.isIntersecting) {
        entry.target.classList.add('is-in');
        io.unobserve(entry.target);
      }
    });
  }, { rootMargin: '0px 0px -8% 0px', threshold: 0.06 });

  targets.forEach((el) => io.observe(el));
}
