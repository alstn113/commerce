'use strict';
// 처음 둘러보기: 로그인 → 상품 → 장바구니 → 주문서 → 주문(재고) → 결제 → 결과를 실제 API로 한 번 따라간다.
// 화면의 한 곳만 밝히고(나머지는 어둡게) 옆에 설명 카드를 띄운다. 어둡게 덮은 막은 클릭을 막지 않아 사용자가 직접 눌러 진행한다.
// demo.js의 전역(state, actions, api, login, devSet, dev, devApply, $)을 쓰므로 demo.js 다음에 읽는다.

const TOUR_KEY = 'commerce-demo-tour';
const hashIs = (prefix) => location.hash === prefix || (prefix.endsWith('/') && location.hash.startsWith(prefix));
const onRoute = (...prefixes) => () => prefixes.some((prefix) => hashIs(prefix));
const atHome = () => ['', '#', '#/'].includes(location.hash);
const moved = () => location.hash !== tour.enterHash; // 진입한 뒤 다른 화면으로 넘어갔는지
const firstCard = () => [...document.querySelectorAll('#view .card:not(.sold)')].find((card) => card.offsetParent);

// 단계: target(밝힐 곳), route(이 화면에서 하는 단계), done(진입 뒤 새로 일어나면 다음으로), act(「대신 하기」)
const TOUR_STEPS = [
  {
    title: 'commerce 데모 둘러보기',
    body: '상품 조회부터 장바구니 → 주문서 → 주문 → 결제까지 <b>실제 API</b>로 한 번 따라갑니다. 2분쯤 걸립니다. 단계마다 직접 눌러도 되고 「대신 하기」를 눌러도 됩니다.',
    next: '시작하기',
  },
  {
    title: '먼저 로그인합니다',
    body: '오른쪽 위 사용자 메뉴를 열고 <b>A</b>를 고르세요. 데모 계정은 시드로 미리 만들어 둡니다.',
    target: () => [$('user-btn'), $('user-menu').hidden ? null : $('user-menu')],
    done: () => state.token != null,
    skipIfDone: true,
    act: () => login('A'),
    actLabel: 'A로 로그인',
  },
  {
    title: '요청은 모두 개발 도구에 쌓입니다',
    body: '오른쪽 가장자리 「개발 도구」의 요청 로그에 화면이 부른 API가 메서드·경로·상태 코드·본문까지 보입니다. 둘러보는 동안 열어 두면 단계마다 무엇이 오가는지 같이 볼 수 있습니다.',
    target: () => [$('dev-toggle')],
    act: () => { dev.tab = 'log'; devSet(true); },
    actLabel: '열어 보기',
    next: '다음',
  },
  {
    title: '① 상품을 고릅니다',
    body: '상품 하나를 누르세요. 목록은 catalog·display가 고르지만 가격과 판매 상태의 원본은 order가 쥐고 있어, 상세 화면은 order에서 읽습니다.',
    route: atHome,
    goto: '#/',
    gotoLabel: '홈으로',
    target: () => [firstCard()],
    missing: '살 수 있는 상품이 없습니다. 개발 도구 「활동」에서 다른 사람들 활동을 켜면 운영자 봇이 예시 상품을 만듭니다.',
    done: () => moved() && hashIs('#/product/'),
    act: () => firstCard()?.click(),
  },
  {
    title: '② 장바구니에 담습니다',
    body: '옵션과 수량을 고르고 담으세요. 담기만 해서는 <b>재고가 줄지 않습니다</b>. 담아 둔 상품도 다른 사람이 먼저 사면 품절될 수 있습니다.',
    route: onRoute('#/product/'),
    target: () => [document.querySelector('[data-do=cartAdd]')],
    done: (seen) => seen('POST', '/api/v1/cart/items/', 200),
    act: () => document.querySelector('[data-do=cartAdd]')?.click(),
  },
  {
    title: '장바구니로 갑니다',
    body: '머리줄의 장바구니 아이콘을 누르세요. 숫자는 담긴 상품 종류 수입니다.',
    target: () => [document.querySelector('.actions a[href="#/cart"]')],
    done: () => moved() && hashIs('#/cart'),
    act: () => { location.hash = '#/cart'; },
  },
  {
    title: '③ 주문서를 만듭니다',
    body: '고른 상품으로 주문서를 만듭니다. 주문서는 <b>30분</b> 동안 유효하고, 지금 단가를 복사해 둡니다(다음 단계에서 가격이 바뀌었는지 이 값과 비교). 재고는 아직 그대로입니다.',
    route: onRoute('#/cart'),
    goto: '#/cart',
    gotoLabel: '장바구니로',
    target: () => [$('cart-buy')],
    done: () => moved() && hashIs('#/checkout/'),
    act: () => $('cart-buy')?.click(),
  },
  {
    title: '④ 결제하기 = 주문 + 재고 차감',
    body: '이 버튼이 핵심입니다. 누르면 한 트랜잭션 안에서 SKU 행을 잠그고 재고를 다시 확인한 뒤 <b>재고를 줄이고</b> 주문을 만듭니다. 결제 시한은 <b>15분</b>이고, 넘기면 만료 배치가 재고를 돌려줍니다.',
    route: onRoute('#/checkout/'),
    target: () => [document.querySelector('[data-do=checkoutPay]')],
    done: () => moved() && hashIs('#/pay'),
    act: () => document.querySelector('[data-do=checkoutPay]')?.click(),
  },
  {
    title: '가짜 PG의 다음 결과',
    body: '여기는 테스트 결제창입니다. 다음 승인 결과(성공·카드 거절·결과 불명)는 개발 도구 「결제 결과」 탭에서 고릅니다. 처음에는 성공으로 두고 진행하세요.',
    route: onRoute('#/pay'),
    target: () => [document.querySelector('.pg-note')],
    act: () => { dev.tab = 'pg'; devSet(true); },
    actLabel: '결제 결과 탭 열기',
    next: '다음',
  },
  {
    title: '⑤ 결제합니다',
    body: '카드 인증 → 승인 요청 순서로 진행합니다. 승인되면 주문이 PAID가 되고, 응답이 없으면 실패로 보지 않고 대조 배치가 PG에 다시 물어 확정합니다.',
    route: onRoute('#/pay'),
    target: () => [document.querySelector('[data-do=pgPay]')],
    done: () => moved() && hashIs('#/result'),
    act: () => document.querySelector('[data-do=pgPay]')?.click(),
  },
  {
    title: '⑥ 결제 뒤에 일어나는 일',
    body: '승인과 같은 트랜잭션에서 결제 완료 이벤트를 남기고 장바구니에서 산 수량을 뺍니다. 그 뒤 Kafka로 랭킹·알림이 따라옵니다. 곧 머리줄 알림 종에 숫자가 붙습니다.',
    route: onRoute('#/result'),
    target: () => [document.querySelector('#view .result .mark'), document.querySelector('#view .result h1')], // 결과 상자 전체는 좁은 화면에서 카드 둘 곳이 없어 표시와 제목만 밝힌다
    next: '다음',
  },
  {
    title: '다음에 해 볼 것',
    body: '<ul class="tour-list"><li>결제 결과 탭에서 <b>결과 불명(202)</b>을 고르고 다시 결제 → 결과 화면이 확정을 기다립니다.</li><li>다른 사람들 탭에서 <b>다른 사람들 활동</b>을 켜기 → 홈의 랭킹·전시·품절이 저절로 바뀝니다.</li><li>주문 내역에서 <b>부분 취소</b> → 재고가 돌아옵니다.</li></ul>머리줄의 「둘러보기」로 언제든 다시 볼 수 있습니다.',
    next: '끝내기',
  },
];

const tour = { on: false, at: 0, enteredAt: 0, enterHash: '', calls: [], frame: 0, lit: false, scrolled: false, waitSince: 0, rect: '' };

// 사용자 본인의 요청만 기록한다(봇은 다른 토큰으로 부른다)
const tourApi = api;
api = async (method, path, body, options = {}) => { // eslint-disable-line no-global-assign
  const result = await tourApi(method, path, body, options);
  const mine = (options.token ?? state.token) != null && (options.token ?? state.token) === state.token && options.tag !== 'bot';
  if (tour.on && mine) tour.calls.push({ method, path, status: result.status, at: performance.now() });
  return result;
};
const seenSince = (method, prefix, status) => tour.calls.some((call) => call.at >= tour.enteredAt && call.method === method && call.path.startsWith(prefix) && call.status === status);

function tourSave(value) {
  try {
    localStorage.setItem(TOUR_KEY, value);
  } catch (blocked) {
    tour.unsaved = true; // 기억을 못 해도 둘러보기는 그대로 돈다
  }
}

function tourSeen() {
  try {
    return localStorage.getItem(TOUR_KEY) != null;
  } catch (blocked) {
    return false;
  }
}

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
  tour.enteredAt = performance.now();
  tour.enterHash = location.hash;
  tour.scrolled = false;
  tour.waitSince = performance.now();
  tour.rect = '';
  const step = TOUR_STEPS[tour.at];
  if (step.skipIfDone && !back && step.done?.(seenSince)) { tourGo(tour.at + 1); return; }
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
  $('tour-card').classList.remove('in');
  void $('tour-card').offsetWidth;
  $('tour-card').classList.add('in');
  $('tour-title').focus({ preventScroll: true });
}

function tourStart(index = 0) {
  closeMenu();
  tour.on = true;
  tour.calls = [];
  document.documentElement.classList.add('touring');
  tourGo(index);
  cancelAnimationFrame(tour.frame);
  tour.frame = requestAnimationFrame(tourTick);
}

function tourStop() {
  tour.on = false;
  cancelAnimationFrame(tour.frame);
  document.documentElement.classList.remove('touring');
  ['tour-card', 'tour-spot', 'tour-dim'].forEach((id) => { $(id).hidden = true; });
  tourSave('seen');
  $('tour-btn').focus({ preventScroll: true });
}

// 매 프레임: 밝힐 곳을 다시 찾아(화면이 비동기로 그려지고 홈은 4초마다 다시 그려진다) 자리를 맞추고, 단계가 끝났는지 본다
function tourTick() {
  if (!tour.on) return;
  tour.frame = requestAnimationFrame(tourTick);
  const step = TOUR_STEPS[tour.at];
  const routeOk = !step.route || step.route();
  if (step.done?.(seenSince)) { tourGo(tour.at + 1); return; }
  const els = routeOk && step.target ? step.target().filter((el) => el?.isConnected && el.getClientRects().length) : [];
  let note = '';
  if (!routeOk) note = '이 단계는 다른 화면에서 합니다.';
  else if (step.target && !els.length && performance.now() - tour.waitSince > 1500) note = step.missing ?? '화면을 그리는 중입니다…';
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
    if (tour.rect === 'none') return;
    tour.rect = 'none';
    spot.hidden = true;
    $('tour-dim').hidden = false;
    card.style.left = `${Math.max(16, (innerWidth - card.offsetWidth) / 2)}px`;
    card.style.top = `${Math.max(16, (innerHeight - card.offsetHeight) / 2)}px`;
    return;
  }
  if (!tour.scrolled) {
    tour.scrolled = true;
    const box = els[0].getBoundingClientRect();
    if (box.top < 112 || box.bottom > innerHeight - 160) els[0].scrollIntoView({ block: 'center', behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' });
  }
  const rects = els.map((el) => el.getBoundingClientRect());
  const pad = 6;
  const top = Math.min(...rects.map((r) => r.top)) - pad;
  const left = Math.min(...rects.map((r) => r.left)) - pad;
  const right = Math.max(...rects.map((r) => r.right)) + pad;
  const bottom = Math.max(...rects.map((r) => r.bottom)) + pad;
  const key = [top, left, right, bottom, card.offsetHeight, innerWidth, innerHeight].map(Math.round).join();
  if (key === tour.rect) return;
  tour.rect = key;
  $('tour-dim').hidden = true;
  spot.hidden = false;
  Object.assign(spot.style, { top: `${top}px`, left: `${left}px`, width: `${right - left}px`, height: `${bottom - top}px` });
  // 카드: 아래 → 위 → 왼쪽 → 오른쪽 순으로 들어가는 곳에 두고, 화면 밖으로 나가지 않게 자른다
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
  tourStart: () => tourStart(0),
  tourClose: tourStop,
  tourPrev: () => tourGo(tour.at - 1, true),
  tourNext: () => (tour.at === TOUR_STEPS.length - 1 ? tourStop() : tourGo(tour.at + 1)),
  async tourAct(button) {
    const step = TOUR_STEPS[tour.at];
    if (!step.route || step.route()) {
      button.disabled = true;
      try {
        await step.act();
      } finally {
        button.disabled = false;
      }
    } else if (step.goto) {
      location.hash = step.goto;
    }
  },
});

tourEls();
document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape' && tour.on && !(dev.open && !dev.wide.matches)) tourStop();
});
if (!tourSeen()) setTimeout(() => { if (!tour.on) tourStart(0); }, 700);
