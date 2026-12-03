import { $, actions, closeMenu, esc, login, state, view } from './demo.js';

const tourRoute = (hash) => location.hash === hash || (hash.endsWith('/') && location.hash.startsWith(hash));
const tourHome = () => ['', '#', '#/'].includes(location.hash);
const tourProduct = () => document.querySelector('#view a.card:not(.sold)');
const tourCart = () => document.querySelector('.actions a[href="#/cart"]');
const tourOrder = () => document.querySelector('.result a[href^="#/orders/"]');
const tourControl = (action) => document.querySelector(`#view [data-do="${action}"]`);

const TOUR_STEPS = [
  {
    title: '둘러보기',
    body: '밝게 표시된 곳을 직접 눌러 보세요. 안내 카드의 버튼으로 같은 동작을 할 수도 있습니다. 결제는 테스트 카드로 진행합니다.',
    next: '시작하기',
  },
  {
    title: '쇼핑 계정으로 로그인하세요',
    body: '계정 메뉴에서 <b>쇼핑 계정으로 로그인</b>을 누르세요.',
    route: () => !tourRoute('#/admin') && !tourRoute('#/admin/'),
    goto: '#/',
    gotoLabel: '쇼핑몰로',
    target: () => [$('user-btn'), $('user-menu').hidden ? null : $('user-menu')],
    done: () => state.token != null,
    skipIfDone: true,
    act: () => login('A'),
    actLabel: '로그인',
  },
  {
    title: '상품을 골라 보세요',
    body: '상품을 누르면 옵션과 가격을 볼 수 있습니다.',
    route: () => tourHome() || tourRoute('#/products') || tourRoute('#/products/') || tourRoute('#/search/') || tourRoute('#/exhibitions/'),
    goto: '#/products',
    gotoLabel: '상품 목록으로',
    target: () => [tourProduct()],
    missing: '고를 수 있는 상품을 찾지 못했습니다.',
    done: () => tourRoute('#/product/'),
    act: () => tourProduct()?.click(),
    actLabel: '상품 열기',
  },
  {
    title: '장바구니에 담아 보세요',
    body: '원하는 옵션과 수량을 정하고 <b>장바구니 담기</b>를 누르세요. 이때 재고는 그대로입니다.',
    route: () => tourRoute('#/product/'),
    goto: '#/products',
    gotoLabel: '상품 다시 고르기',
    target: () => [tourControl('cartAdd')],
    done: () => tour.cartAdded || tourRoute('#/cart'),
    act: () => actions.cartAdd(tourControl('cartAdd')),
    actLabel: '담기',
  },
  {
    title: '장바구니를 여세요',
    body: '상단의 장바구니 아이콘을 누르세요.',
    target: () => [tourCart()],
    done: () => tourRoute('#/cart'),
    act: () => tourCart()?.click(),
    actLabel: '장바구니 열기',
  },
  {
    title: '주문서를 확인하세요',
    body: '장바구니에서 살 상품을 고르고 <b>구매하기</b>를 누르세요.',
    route: () => tourRoute('#/cart'),
    goto: '#/cart',
    gotoLabel: '장바구니로',
    target: () => [$('cart-buy')],
    done: () => tourRoute('#/checkout/'),
    act: () => $('cart-buy')?.click(),
    actLabel: '주문서 열기',
  },
  {
    title: '결제창을 여세요',
    body: '금액과 쿠폰을 확인한 뒤 <b>결제하기</b>를 누르세요. 이때 고른 옵션의 판매 가능 수량이 줄어듭니다.',
    route: () => tourRoute('#/checkout/'),
    goto: '#/cart',
    gotoLabel: '장바구니로',
    target: () => [tourControl('checkoutPay')],
    done: () => tourRoute('#/pay'),
    act: () => tourControl('checkoutPay')?.click(),
    actLabel: '결제창 열기',
  },
  {
    title: '테스트 카드로 결제하세요',
    body: '테스트 카드와 할부를 고른 뒤 결제 버튼을 누르세요. 카드사 인증과 쇼핑몰 승인 요청이 이어집니다.',
    route: () => tourRoute('#/pay'),
    goto: '#/orders',
    gotoLabel: '주문 내역으로',
    target: () => [tourControl('pgPay')],
    done: () => tourRoute('#/result'),
    act: () => tourControl('pgPay')?.click(),
    actLabel: '테스트 결제',
  },
  {
    title: '주문 결과를 확인하세요',
    body: '주문 상세에서 결제 상태를 볼 수 있습니다.',
    route: () => tourRoute('#/result'),
    goto: '#/orders',
    gotoLabel: '주문 내역으로',
    target: () => [tourOrder()],
    done: () => tourRoute('#/orders/'),
    act: () => tourOrder()?.click(),
    actLabel: '주문 상세 보기',
    next: '끝내기',
  },
  {
    title: '주문 상세를 열었습니다',
    body: '결제 상태와 주문 상품을 확인하거나 주문을 취소할 수 있습니다.',
    target: () => [document.querySelector('#view .page-title')],
    next: '끝내기',
  },
];

const tour = { on: false, at: 0, cartAdded: false, frame: 0, waitTimer: 0, scrolled: false, waitElapsed: false, rect: '', goBack: false, busy: null };

const tourLayout = new ResizeObserver(scheduleTourTick);
const tourChanges = new MutationObserver(scheduleTourTick);

function tourEls() {
  document.body.insertAdjacentHTML('beforeend', `<div id="tour-spot" class="tour-spot" hidden></div><div id="tour-dim" class="tour-dim" hidden></div>
  <section id="tour-card" class="tour-card" role="dialog" aria-modal="false" aria-labelledby="tour-title" hidden>
    <div class="tour-top"><span id="tour-pos" class="tour-pos"></span><button type="button" class="icon-btn" data-do="tourClose" aria-label="둘러보기 닫기"><svg class="i"><use href="#i-x"/></svg></button></div>
    <div class="tour-bar" aria-hidden="true"><i id="tour-fill"></i></div>
    <h2 id="tour-title" tabindex="-1"></h2>
    <div id="tour-body" class="tour-body"></div>
    <p id="tour-note" class="tour-note" hidden></p>
    <div class="tour-btns"><button type="button" class="btn sm ghost" data-do="tourPrev" id="tour-prev">이전</button><span></span><button type="button" class="btn sm" data-do="tourAct" id="tour-act" hidden></button><button type="button" class="btn sm primary" data-do="tourNext" id="tour-next"></button></div>
  </section>`);
}

function tourGo(index, back = false) {
  tour.at = Math.max(0, Math.min(TOUR_STEPS.length - 1, index));
  tour.cartAdded = false;
  tour.goBack = back;
  tour.scrolled = false;
  tour.rect = '';
  const step = TOUR_STEPS[tour.at];
  if (step.skipIfDone && !back && step.done?.()) { tourGo(tour.at + 1); return; }
  clearTimeout(tour.waitTimer);
  tour.waitElapsed = false;
  tour.waitTimer = setTimeout(() => {
    tour.waitElapsed = true;
    scheduleTourTick();
  }, 1500);
  $('tour-pos').textContent = tour.at === 0 ? '둘러보기' : `${tour.at} / ${TOUR_STEPS.length - 1}`;
  $('tour-fill').style.width = `${(tour.at / (TOUR_STEPS.length - 1)) * 100}%`;
  $('tour-title').textContent = step.title;
  $('tour-body').innerHTML = step.body;
  $('tour-prev').hidden = tour.at === 0;
  $('tour-act').hidden = !step.act;
  $('tour-act').disabled = false;
  $('tour-act').textContent = step.actLabel ?? '대신 하기';
  $('tour-next').textContent = step.next ?? '건너뛰기';
  $('tour-next').classList.toggle('primary', Boolean(step.next));
  $('tour-next').classList.toggle('ghost', !step.next);
  $('tour-card').hidden = false;
  $('tour-title').focus({ preventScroll: true });
  scheduleTourTick();
}

function tourStart() {
  closeMenu();
  tour.on = true;
  const header = document.querySelector('.top');
  const site = document.querySelector('.site');
  [header, view, $('tour-card')].forEach((element) => tourLayout.observe(element));
  const options = { childList: true, subtree: true, attributeFilter: ['hidden', 'disabled', 'inert', 'aria-disabled', 'aria-busy'] };
  [header, view].forEach((element) => tourChanges.observe(element, options));
  tourChanges.observe(site, { attributeFilter: ['inert'] });
  tourGo(0);
}

function tourStop() {
  tour.on = false;
  cancelAnimationFrame(tour.frame);
  tour.frame = 0;
  clearTimeout(tour.waitTimer);
  tourLayout.disconnect();
  tourChanges.disconnect();
  ['tour-card', 'tour-spot', 'tour-dim'].forEach((id) => { $(id).hidden = true; });
  $('tour-launch').focus();
}

function scheduleTourTick() {
  if (tour.on && !tour.frame) tour.frame = requestAnimationFrame(tourTick);
}

function tourTargets(step) {
  return step.target?.().filter((element) => element?.isConnected && !element.closest('[inert], [aria-busy="true"]') && element.getClientRects().length) ?? [];
}

function tourActionDisabled(target) {
  return !target || target.disabled || target.getAttribute('aria-disabled') === 'true';
}

function tourTick() {
  tour.frame = 0;
  if (!tour.on) return;
  const step = TOUR_STEPS[tour.at];
  const completed = step.done?.();
  if (!completed) tour.goBack = false;
  const routeOk = !step.route || step.route();
  if (!tour.goBack && completed) { tourGo(tour.at + 1); return; }
  const els = routeOk ? tourTargets(step) : [];
  let note = '';
  if (!routeOk && step.goto) note = '이 단계로 이동해 주세요.';
  else if (step.target && !els.length && tour.waitElapsed) {
    const loading = view.getAttribute('aria-busy') === 'true' || view.querySelector('[aria-busy="true"]');
    note = loading ? '화면을 불러오는 중입니다…' : step.missing ?? '화면을 준비하고 있습니다…';
  }
  $('tour-act').disabled = Boolean(tour.busy || (step.act && routeOk && tourActionDisabled(els[0])));
  tourNote(note, !routeOk && step.goto);
  tourPlace(els);
}

function tourNote(text, goto) {
  const box = $('tour-note');
  const html = text ? `${esc(text)}${goto ? ` <a href="${goto}">${esc(TOUR_STEPS[tour.at].gotoLabel ?? '이동')}</a>` : ''}` : '';
  if (box.dataset.html === html) return;
  box.dataset.html = html;
  box.innerHTML = html;
  box.hidden = !text;
}

function tourPlace(els) {
  const spot = $('tour-spot');
  const card = $('tour-card');
  const gap = 12;
  if (!els.length) {
    tour.rect = '';
    spot.hidden = true;
    $('tour-dim').hidden = false;
    card.style.left = `${Math.max(16, (innerWidth - card.offsetWidth) / 2)}px`;
    card.style.top = `${Math.max(16, (innerHeight - card.offsetHeight) / 2)}px`;
    return;
  }
  if (!tour.scrolled) {
    tour.scrolled = true;
    const box = els[0].getBoundingClientRect();
    const headerBottom = document.querySelector('.top').getBoundingClientRect().bottom;
    if (els[0].closest('#view') && (box.top < headerBottom || box.bottom > innerHeight - 130)) els[0].scrollIntoView({ block: 'center' });
  }
  const rects = els.map((el) => el.getBoundingClientRect());
  const pad = 6;
  const top = Math.max(0, Math.min(...rects.map((r) => r.top)) - pad);
  const left = Math.min(...rects.map((r) => r.left)) - pad;
  const right = Math.max(...rects.map((r) => r.right)) + pad;
  const bottom = Math.min(innerHeight, Math.max(...rects.map((r) => r.bottom)) + pad);
  const key = [top, left, right, bottom, card.offsetHeight, innerWidth, innerHeight].map(Math.round).join();
  if (key === tour.rect) return;
  tour.rect = key;
  $('tour-dim').hidden = true;
  spot.hidden = false;
  Object.assign(spot.style, { top: `${top}px`, left: `${left}px`, width: `${right - left}px`, height: `${Math.max(0, bottom - top)}px` });
  // 설명 카드는 강조한 버튼을 가리지 않는 자리에 둡니다.
  const w = card.offsetWidth;
  const h = card.offsetHeight;
  const clampX = (x) => Math.max(16, Math.min(innerWidth - w - 16, x));
  const clampY = (y) => Math.max(16, Math.min(innerHeight - h - 16, y));
  let x;
  let y;
  if (innerHeight - bottom >= h + gap + 16) { x = clampX(right - w); y = bottom + gap; }
  else if (top >= h + gap + 16) { x = clampX(right - w); y = top - gap - h; }
  else if (left >= w + gap + 16) { x = left - gap - w; y = clampY(top); }
  else { x = clampX(right + gap); y = clampY(top); }
  card.style.left = `${Math.round(x)}px`;
  card.style.top = `${Math.round(y)}px`;
}

Object.assign(actions, {
  tourStart,
  tourClose: tourStop,
  tourPrev: () => tourGo(tour.at - 1, true),
  tourNext: () => (TOUR_STEPS[tour.at].next === '끝내기' ? tourStop() : tourGo(tour.at + 1)),
  async tourAct(button) {
    if (tour.busy) return;
    const step = TOUR_STEPS[tour.at];
    if (!step.route || step.route()) {
      if (!step.act || tourActionDisabled(tourTargets(step)[0])) return;
      tour.busy = step;
      button.disabled = true;
      try {
        await step.act();
      } finally {
        tour.busy = null;
        scheduleTourTick();
      }
    } else if (step.goto) {
      location.hash = step.goto;
    }
  },
});

tourEls();
view.addEventListener('cart:item-added', () => {
  tour.cartAdded = true;
  scheduleTourTick();
});
window.addEventListener('hashchange', scheduleTourTick);
window.addEventListener('resize', scheduleTourTick);
window.addEventListener('scroll', scheduleTourTick, { capture: true, passive: true });
document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape' && tour.on && !event.defaultPrevented) tourStop();
});
