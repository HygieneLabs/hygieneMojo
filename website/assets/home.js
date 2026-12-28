import { createFlight, COUNT, NAMES, mix, smooth } from './flight.js';

const $ = query => document.querySelector(query);
const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
const flight = $('.flight'), stage = $('.flight__stage'), worlds = [...document.querySelectorAll('.world')], stops = [...document.querySelectorAll('.flight__stops a')];
const label = $('.flight__label'), words = $('.flight__label span'), cue = $('.flight__cue'), menu = $('.md-header');

// how much scrolling each world gets, in screens, and the place in it where its picture is complete
const LONG = [1.9, 2.3, 2.3, 2.3, 2.3, 2.3, 1.7], REST = 0.64;
const starts = LONG.map((_, i) => LONG.slice(0, i).reduce((a, b) => a + b, 0)), whole = starts.at(-1) + LONG.at(-1);
flight.style.setProperty('--long', `${whole * 100}vh`);

// 2.5 is half way through the third world
function at() {
  const gone = Math.min(Math.max(-flight.getBoundingClientRect().top / Math.max(flight.offsetHeight - stage.offsetHeight, 1), 0), 1) * whole;
  const k = starts.findLastIndex(start => gone >= start);
  return still ? k + (k ? REST : 0) : Math.min(k + Math.min((gone - starts[k]) / LONG[k], 1), COUNT - 0.0001);
}

let shown = -1;
function follow(info, { k, p }) {
  // the words are only there while the picture leaves them a side of their own
  const come = smooth(0.16, 0.25, p), go = k === COUNT - 1 ? 0 : k ? smooth(0.66, 0.73, p) : smooth(0.05, 0.14, p);
  worlds.forEach((world, i) => {
    const show = i !== k ? 0 : (k ? come : 1) * (1 - go);
    world.style.opacity = show;
    world.style.visibility = show < 0.02 ? 'hidden' : 'visible';
    world.style.translate = `0 ${(k ? 1 - come : 0) * 40 - go * 40}px`;
  });
  cue.style.opacity = k ? 0 : 1 - smooth(0.02, 0.08, p);
  if (shown !== k) {
    shown = k;
    stops.forEach((stop, i) => i === k ? stop.setAttribute('aria-current', 'true') : stop.removeAttribute('aria-current'));
  }
  if (!info) { label.style.opacity = 0; return; }
  words.textContent = info.fixed ? info.good : info.text;
  label.classList.toggle('fixed', !!info.fixed);
  // it stays on the side of the picture and below the menu
  const w = stage.clientWidth, h = stage.clientHeight, tall = w / h < 0.85, half = words.offsetWidth / 2 + 14, high = words.offsetHeight;
  const x = Math.min(Math.max(info.x * w, (tall ? 0 : w * 0.47) + half), w - half);
  const wish = info.y * h + (info.above ? -high - 14 : 14), least = menu.offsetHeight + 12, y = Math.min(Math.max(wish, least), (tall ? h * 0.52 : h) - high - 12);
  // without room above, it would cover what it is about
  label.style.opacity = wish < least - 16 ? 0 : info.show;
  label.style.transform = `translate(${x}px, ${y}px)`;
}

// the names come from the contributors page, which is new after each merge. with too many, everybody has the same chance
async function names() {
  const answer = await fetch(new URL('../contributors/', import.meta.url));
  const page = new DOMParser().parseFromString(await answer.text(), 'text/html');
  const all = [...page.querySelectorAll('.people li > a:first-child')].map(a => new URL(a.href).pathname.slice(1));
  while (all.length > NAMES) all.splice(Math.floor(Math.random() * all.length), 1);
  return all;
}

// without the flight, the words stand below each other
const land = () => document.documentElement.classList.remove('flies');

function start(canvas, options) {
  try {
    return createFlight(canvas, { still, ...options });
  } catch (error) {
    console.warn('The gate can not be drawn here.', error);
    return null;
  }
}

async function takeOff() {
  // the plates are painted with the fonts of the page
  const fonts = Promise.all(['700 40px Archivo', '600 40px "Instrument Sans"'].map(font => document.fonts.load(font)));
  await Promise.race([fonts, new Promise(done => setTimeout(done, 1500))]).catch(() => {});
  const made = start($('.flight__canvas'), { at, label: follow, top: () => menu.offsetHeight / stage.offsetHeight });
  if (!made) return land();
  if (still) {
    let last = at();
    addEventListener('scroll', () => { if (at() !== last) { last = at(); made.draw(); } }, { passive: true });
  }
  names().then(made.people).catch(() => {});
}
$('.flight__canvas').addEventListener('gate-lost', land);
takeOff();

// a link to a world flies there
function fly(hash, behavior) {
  const k = worlds.findIndex(world => '#' + world.id === hash);
  if (k < 0 || !document.documentElement.classList.contains('flies')) return false;
  const way = flight.offsetHeight - stage.offsetHeight;
  scrollTo({ top: flight.getBoundingClientRect().top + scrollY + (starts[k] + (k ? LONG[k] * 0.45 : 0)) / whole * way, behavior });
  return true;
}
document.addEventListener('click', event => {
  const link = event.target.closest('a[href^="#"]');
  if (!link || event.ctrlKey || event.metaKey || event.shiftKey || !fly(link.hash, still ? 'instant' : 'smooth')) return;
  event.preventDefault();
  history.replaceState(null, '', link.hash);
});
fly(location.hash, 'instant');

// the second gate, at the end of the page, is only made when somebody gets there
new IntersectionObserver(([entry], watch) => {
  if (!entry.isIntersecting) return;
  watch.disconnect();
  start(entry.target, {
    view: (time, aspect, mouse) => ({
      eye: [-Math.max(5.4, 4.3 / Math.min(aspect, 1)), Math.sin(time * 0.35) * 0.3, Math.cos(time * 0.27) * 0.5 + mouse.sx * 0.4],
      target: [0, 0, 0], fov: 0.74,
    }),
  });
}, { rootMargin: '700px' }).observe($('.last__gate'));

addEventListener('pointermove', event => {
  const group = event.target.closest?.('.group');
  if (!group) return;
  const box = group.getBoundingClientRect();
  group.style.setProperty('--mx', `${event.clientX - box.left}px`);
  group.style.setProperty('--my', `${event.clientY - box.top}px`);
}, { passive: true });

const steps = $('.way ol'), points = [...steps.children];
function scrolled() {
  const box = steps.getBoundingClientRect();
  const done = still ? 1 : Math.min(Math.max((innerHeight * 0.82 - box.top) / (innerHeight * 0.45), 0), 1);
  steps.style.setProperty('--done', done);
  points.forEach((point, i) => point.classList.toggle('on', done >= (i + 0.12) / points.length));
}
addEventListener('scroll', scrolled, { passive: true });
addEventListener('resize', scrolled);
scrolled();

// the gate over the three files moves once by itself, and then belongs to the visitor
const scan = $('.scan'), slider = $('.scan input');
let touched = false;
const set = value => { slider.value = value; scan.style.setProperty('--x', `${value}%`); };
const rest = innerWidth > 860 ? 50 : 96;
slider.addEventListener('input', () => { touched = true; set(slider.value); });
let held = false;
const drag = event => {
  const box = scan.getBoundingClientRect();
  touched = true;
  set(Math.min(Math.max((event.clientX - box.left) / box.width * 100, 0), 100));
};
scan.addEventListener('pointerdown', event => { if (!event.target.closest('a')) { held = true; drag(event); } });
addEventListener('pointermove', event => { if (held) drag(event); }, { passive: true });
for (const end of ['pointerup', 'pointercancel']) addEventListener(end, () => { held = false; });
function show() {
  if (still) return set(rest);
  const begin = performance.now();
  requestAnimationFrame(function step(now) {
    if (touched) return;
    const t = Math.min((now - begin) / 3600, 1);
    set(t < 0.62 ? mix(4, 97, smooth(0, 0.62, t)) : mix(97, rest, smooth(0.62, 1, t)));
    if (t < 1) requestAnimationFrame(step);
  });
}

if (!still) document.documentElement.classList.add('moves');
const watch = new IntersectionObserver(entries => {
  for (const { isIntersecting, target } of entries) {
    if (!isIntersecting) continue;
    target.classList.add('on');
    if (target === scan) setTimeout(show, 500);
    watch.unobserve(target);
  }
}, { threshold: 0.18 });
document.querySelectorAll('.rise').forEach(element => watch.observe(element));
