export function shippingSection() {
  return `<section class="panel checkout-shipping" aria-labelledby="shipping-heading">
    <div class="shipping-heading"><h2 class="section-title" id="shipping-heading">배송지</h2><span class="sub">시연용</span></div>
    <div class="shipping-address">
      <p><strong>김커머스</strong></p>
      <p>서울시 중구 커머스로 12, 301호</p>
      <p class="sub">010-0000-0000</p>
    </div>
  </section>`;
}

const testCards = [
  { id: 'blue', name: '커머스 블루', ending: '1042' },
  { id: 'green', name: '커머스 그린', ending: '2860' },
  { id: 'silver', name: '커머스 실버', ending: '7931' },
];

function testCardOf(id) {
  return testCards.find((card) => card.id === id) ?? testCards[0];
}

function installmentChoices(amount) {
  return amount >= 50_000 ? [1, 2, 3, 6] : [1];
}

function installmentLabel(months) {
  return months === 1 ? '일시불' : `${months}개월 할부`;
}

export function cardSelection(cardId, months, amount) {
  const card = testCardOf(cardId);
  const requested = Number(months);
  return { cardId: card.id, installments: installmentChoices(amount).includes(requested) ? requested : 1 };
}

export function paymentCardLabel(payment) {
  const card = testCardOf(payment.cardId);
  return `${card.name} •• ${card.ending} · ${installmentLabel(payment.installments ?? 1)}`;
}

export function paymentPage(payment, { product, amountLabel, backHref, backLabel }) {
  const selection = cardSelection(payment.cardId, payment.installments, payment.amount);
  const installments = installmentChoices(payment.amount);
  return `<section class="pg" aria-labelledby="pg-title">
    <header class="pg-head"><strong>commerce<span>.</span></strong><span class="pg-test-label">테스트 결제</span></header>
    <div class="pg-layout">
      <aside class="pg-receipt" aria-label="주문 요약">
        <p class="sub">결제할 금액</p><p class="pg-amount">${amountLabel}</p>
        <dl><dt>상품</dt><dd>${product}</dd><dt>주문번호</dt><dd>${payment.orderId}</dd></dl>
        <a class="pg-back" href="${backHref}">← ${backLabel}</a>
      </aside>
      <div class="pg-body" id="pg-body">
        <div class="pg-form" id="pg-form">
          <h1 id="pg-title">카드 결제</h1>
          <fieldset class="pg-cards"><legend>테스트 카드 선택</legend>
            ${testCards.map((card) => `<label class="pg-card" data-card="${card.id}">
              <input type="radio" name="pg-card" value="${card.id}"${selection.cardId === card.id ? ' checked' : ''}>
              <span class="pg-card-swatch" aria-hidden="true"></span>
              <span class="pg-card-copy"><strong>${card.name}</strong><small>끝자리 ${card.ending}</small></span>
            </label>`).join('')}
          </fieldset>
          <div class="pg-installments">
            <label for="pg-installments">할부</label>
            <select id="pg-installments"${installments.length === 1 ? ' disabled' : ''}>
              ${installments.map((months) => `<option value="${months}"${selection.installments === months ? ' selected' : ''}>${installmentLabel(months)}</option>`).join('')}
            </select>
          </div>
          <p class="sub pg-test-note">선택한 카드와 할부는 시연용입니다. 실제 청구는 없습니다.</p>
          <button class="btn primary lg block" type="button" data-do="pgPay">${amountLabel} 테스트 결제</button>
        </div>
        <div class="pg-processing" id="pg-processing" tabindex="-1" hidden>
          <h2>카드 결제를 진행하고 있어요</h2>
          <p class="sub" id="pg-selected-card"></p>
          <div id="pg-progress" role="status" aria-live="polite"></div>
        </div>
      </div>
    </div>
  </section>`;
}

const paymentSteps = ['카드사 인증', '쇼핑몰 승인 요청', '결제 결과 확인'];

export function paymentProgress(current, checkIcon) {
  return `<ol class="steps" aria-label="결제 진행 상태">${paymentSteps.map((label, index) => {
    const state = index < current ? 'done' : index === current ? 'run' : '';
    const indicator = state === 'done' ? checkIcon : state === 'run' ? '<span class="spin"></span>' : '';
    return `<li class="${state}"${state === 'run' ? ' aria-current="step"' : ''}><span class="mark" aria-hidden="true">${indicator}</span>${label}</li>`;
  }).join('')}</ol>`;
}
