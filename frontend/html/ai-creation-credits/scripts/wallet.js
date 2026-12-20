import { api, content, plans, user, wallet, pad, pretty, mapOrder } from './store.js';
import { requestId } from './api.js';
import {
  $,
  all,
  el,
  modal,
  dialogPage,
  I,
  esc,
  n,
  money,
  b,
  pic,
  loadImages,
  button,
  round,
  tabs,
  facts,
  date,
  displayName,
  toast,
  report,
  openDialog,
  dialog,
  close,
  route,
  draw,
  favoriteButton,
} from './ui.js';

const faq = [
  [
    '点数可以用来做什么？',
    '生成图片会消耗点数。每张图片的费用取决于模型、画质和提示词复杂度，添加参考图也会增加费用。提交前可以在「生成图片」旁查看预计点数。',
  ],
  [
    '充值点数和开通会员有什么区别？',
    '充值只增加可用点数，1 元可购买 100 点。会员还会解锁更多模型或画质，每期生效时赠送点数。会员到期后，剩余点数会保留。',
  ],
  [
    '支付后，在哪里查看到账情况？',
    '点数充值和首次开通会员会在支付完成后立即到账。续费和预约降档会在新周期开始时发放赠点。你可以在「个人中心」的点数明细和订单记录里查看。',
  ],
  [
    '如何申请退款？',
    '在「订单记录」中打开已支付的订单。退款时会扣回这笔订单发放的点数，请确认可用点数充足。已生效的会员订单需在 7 天内申请，有升档时请先退最近一笔升档订单。尚未生效的预约单可直接全额退款。',
  ],
];
let amountMode = 0,
  coverNo = 0;
const amounts = [1000, 3000, 5000, 10000, 30000, 50000];
let walletTab = 0;
function enterWallet(tab) {
  walletTab = tab;
  planChoice = user.member >= 0 ? user.member : 1;
  coverNo = 0;
}
function covers() {
  const works = content
    .filter((c) => c.style.wallet)
    .sort((a, b) => a.style.wallet.position - b.style.wallet.position);
  return works.length
    ? works.map((c) => [c.key, c.style.wallet.title, c.body])
    : [['road', '沿着海岸线', '临海公路上的红色汽车']];
}
function photoFront() {
  const walletCovers = covers(),
    [img, title] = walletCovers[coverNo];
  return (
    button('coverDetail', pic(img, title), 'photo-link', '', 'aria-label="查看作品详情"') +
    `<div class="cover-foot"><div>${button('coverDetail', esc(title) + I.forward, 'photo-name chev')}</div><div class="dots">${walletCovers.map((_, i) => button('walletCover', '', '', i, `aria-label="作品 ${i + 1}" aria-pressed="${coverNo === i}"`)).join('')}</div></div>`
  );
}
let picked = 3000,
  custom = '',
  planChoice = 1,
  orderId = '',
  busy = false;
const perks = ['High 模型 · 1K', 'High 模型 · 1K / 2K', 'High、Max 模型 · 1K / 2K'];
const modes = {
  plain: '点数充值',
  open: '开通会员',
  renew: '续费会员',
  upgrade: '立即升档',
  lower: '预约降档',
};
const tick = `<i class="tick">${I.check}</i>`;
const planMode = (k) =>
  user.member < 0 ? 'open' : k === user.member ? 'renew' : k > user.member ? 'upgrade' : 'lower';
function offer() {
  if (!walletTab) {
    const points = custom ? Number(custom) : picked;
    return {
      title: '点数充值',
      fee: points,
      points,
      mode: 'plain',
      valid: !!points && Number.isInteger(points) && points > 0 && points <= 2147483647,
    };
  }
  const p = plans[planChoice],
    mode = planMode(planChoice),
    base = mode === 'upgrade' ? plans[user.member] : null;
  return {
    title: p.name,
    fee: p.fee - (base?.fee || 0),
    points: p.points - (base?.points || 0),
    mode,
    plan: planChoice,
    prev: user.member,
    valid: p.enabled,
  };
}
function walletPage() {
  return `<div class="wallet"><div class="purchase">
 <div class="sea">${photoFront()}</div>
 <div class="buy">
 <div class="owner-row row">${button('profile', pic(user.avatar) + '<div class="owner-copy"><strong class="clip">' + displayName(user.nick) + '</strong><span>' + esc(plans[user.member]?.name || '普通用户') + '</span></div>', 'owner')}
 <div class="flex">${button('ledger', '点数明细' + I.forward, 'plain chev')}</div></div>
 <div class="row balance-block"><div class="flex"><span>可用点数</span><strong class="num" data-balance>${n(user.balance)}</strong></div><span class="dim">${walletTab ? '按月开通' : '1 元 = 100 点'}</span></div>
 <div class="row buy-selector">${tabs('buyTab', ['点数充值', '会员套餐'], walletTab)}${walletTab ? button('compare', '权益对比' + I.forward, 'plain chev') : button('customSwitch', amountMode ? '选择套餐' : I.edit + '自定义点数', 'plain')}</div>
 <div id="selector">${buyBody()}</div></div></div>
 <section class="qa"><h2>常见问题</h2>${faq.map(([q, a]) => `<details name="faq"><summary>${q}${I.down}</summary><p>${a}</p></details>`).join('')}</section></div>`;
}
const options = () =>
  amounts
    .map((p) =>
      button(
        'pick',
        `<span>${b(n(p))} 点</span><span class="price">${money(p)}</span>${p === picked ? tick : ''}`,
        'choice',
        p,
        `aria-pressed="${picked === p}"`
      )
    )
    .join('');
function buyBody() {
  return (
    (walletTab
      ? `
 <div class="plan-options">${plans.map((p, i) => button('choosePlan', `<span class="grow"><strong>${esc(p.name)}${i === user.member ? ' · 当前' : ''}</strong><small>每月送 ${n(p.points)} 点　${perks[i]}</small></span><span class="plan-price">${b(money(p.fee))}<small>/ 月</small></span>${i === planChoice ? tick : '<i class="ring"></i>'}`, 'choice plan-choice', i, `aria-pressed="${planChoice === i}" ${p.enabled ? '' : 'disabled'}`)).join('')}</div>`
      : !amountMode
        ? `<div class="amounts">${options()}</div>`
        : `<label class="custom ${custom ? 'chosen' : ''}">自定义点数<input id="custom" inputmode="numeric" placeholder="输入点数" value="${esc(custom)}" maxlength="10" autocomplete="off">点</label><div id="capacity" aria-live="polite"></div>`) +
    `<div class="row pay-foot"><div class="pay-copy"><div id="amountPay"></div><div id="estimate"></div></div><div id="checkout"></div></div>`
  );
}
function syncOffer() {
  const o = offer(),
    later = ['renew', 'lower'].includes(o.mode),
    up = o.mode === 'upgrade';
  if (el('capacity')) {
    const num = Math.floor((o.points || 0) / 30);
    el('capacity').innerHTML =
      o.valid && num
        ? '<div>' +
          I.image +
          '<span>本次充值约可生成 ' +
          b(n(num)) +
          ' 张图片</span></div><p>按 Normal 模型、1K 画质和简单提示词估算，每张 30 点。</p>'
        : '<p>可按需购买任意正整数点数，按 1 点 0.01 元换算。</p>';
  }
  el('estimate').innerHTML =
    !o.valid && walletTab
      ? '此套餐已停售'
      : !o.valid && !custom
        ? '输入点数后可查看应付金额'
        : !o.valid
          ? '<span class="warn">请输入正整数点数，最多 2,147,483,647 点</span>'
          : later
            ? `新周期生效时发放 ${n(o.points)} 点`
            : up
              ? `补差价后立即升级，补发 ${n(o.points)} 点，到期时间不变`
              : walletTab
                ? `赠 ${n(o.points)} 点，到期后保留剩余点数`
                : `充值后余额 ${n(o.points + user.balance)} 点`;
  el('amountPay').innerHTML = `<div class="flex"><span>应付</span>${b(o.valid ? money(o.fee) : '—')}</div>`;
  el('checkout').innerHTML = button(
    'checkout',
    walletTab ? modes[o.mode] : '立即充值',
    'solid',
    '',
    o.valid ? '' : 'disabled'
  );
}
function selectBody() {
  el('selector').innerHTML = buyBody();
  syncOffer();
}
function compare() {
  const rows = [
    ['月费', ...plans.map((p) => money(p.fee))],
    ['主页置顶', ...plans.map((p) => p.pinLimit + ' 篇')],
    ['每月赠点', ...plans.map((p) => n(p.points) + ' 点')],
    ['Mini / Normal', '可用', '可用', '可用'],
    ['High', '可用', '可用', '可用'],
    ['Max', '—', '—', '可用'],
    ['图片画质', '1K', '1K / 2K', '1K / 2K'],
    ['到期剩余点数', '保留', '保留', '保留'],
  ];
  dialog(
    'compare',
    '会员权益对比',
    `<table class="matrix"><thead><tr><th>套餐权益</th>${plans.map((p) => `<th>${esc(p.name)}</th>`).join('')}</tr></thead><tbody>${rows.map((r) => '<tr>' + r.map((c) => '<td>' + c + '</td>').join('') + '</tr>').join('')}</tbody></table>`,
    button('close', '知道了', 'black'),
    'compare'
  );
}
const activeOrder = () => user.orders.find((o) => o.id === orderId);
const status = ['待支付', '已支付', '已取消', '已关闭', '已退款'];

function countdown(o) {
  const t = Math.max(0, Math.ceil((o.deadline - Date.now()) / 1000));
  return pad(Math.floor(t / 60)) + ':' + pad(t % 60);
}
// 待付款订单可能已被超时任务关闭。打开历史订单前以服务端状态为准。
async function inspectOrder(id) {
  const page = route.view;
  const latest = mapOrder(await api('/recharges/' + id));
  if (route.view !== page) return;
  const index = user.orders.findIndex((o) => o.id === id);
  if (index >= 0) user.orders[index] = latest;
  order(id);
}
function order(id) {
  orderId = id;
  const o = activeOrder();
  if (!o) return toast('没有找到对应的订单');
  const pending = !o.status,
    later = ['renew', 'lower'].includes(o.mode),
    up = o.mode === 'upgrade';
  const desc = later ? '下个预约周期开始时发放赠点' : up ? '补发差额点数，原到期时间不变' : '支付后立即到账';
  const title = esc(o.title) + (o.plan != null ? ' · ' + modes[o.mode] : '');
  const content =
    `<div class="pay-amount center">${money(o.fee)}</div><div class="pay-desc">${title} · ${n(o.points)} 点</div>` +
    facts([
      ['下单账号', displayName(user.nick)],
      ['订单编号', o.id],
      ['创建时间', pretty(o.time)],
      pending
        ? ['支付剩余时间', `<span class="timer" id="timer">${countdown(o)}</span>`]
        : ['订单状态', status[o.status]],
      o.paidTime && ['支付时间', pretty(o.paidTime)],
      o.status === 1 && o.start && ['生效日期', date(o.start)],
      o.status === 4 && ['退款时间', pretty(o.refunded)],
    ]) +
    (pending
      ? `<p class="dialog-note">${desc}。本次为模拟支付，不会实际扣款。</p>`
      : o.status === 1
        ? `<p class="dialog-note">${o.deferred ? '已预约，生效前可全额退款。' : '已发放 ' + n(o.points) + ' 点。退款时扣回相应点数。'}</p>`
        : '') +
    '<p class="warn padded" id="orderError" role="alert"></p>';
  dialog(
    'order',
    pending ? '确认支付' : '订单详情',
    content,
    pending
      ? button('cancelOrder', '取消订单', 'pill') + button('pay', '模拟支付 ' + money(o.fee), 'solid')
      : (o.status === 1 ? button('askRefund', '申请退款', 'pill') : '') + button('close', '完成', 'black')
  );
}

let pendingOrder;
async function checkout() {
  const o = offer();
  if (!o.valid || busy || modal.open) return;
  busy = true;
  try {
    const orderData =
      o.plan == null
        ? { type: 'POINTS', points: o.points }
        : { type: 'MEMBERSHIP', planCode: plans[o.plan].code };
    const signature = JSON.stringify(orderData);
    if (pendingOrder?.signature !== signature) pendingOrder = { signature, id: requestId() };
    const created = await api('/recharges', 'POST', { ...orderData, requestId: pendingOrder.id });
    pendingOrder = null;
    await wallet();
    if (route.view === 'wallet') order(created.orderId);
  } finally {
    busy = false;
  }
}
function askRefund() {
  const o = activeOrder();
  dialog(
    'refund',
    '确认退款',
    `<p>退款金额 ${money(o.fee)}。${o.deferred ? '预约将被取消，不扣点数。' : '将扣回 ' + n(o.points) + ' 点。'}</p>`,
    button('order', '返回', 'pill', o.id) + button('refund', '确认退款', 'solid')
  );
}
async function updateOrder(action) {
  const o = activeOrder();
  if (!o || busy) return;
  busy = true;
  const buttons = all('#pop button');
  buttons.forEach((btn) => (btn.disabled = true));
  try {
    const result = await api('/recharges/' + o.id + '/' + action, 'POST');
    await wallet();
    if (route.view === 'account' || route.view === 'wallet') draw();
    if (!modal.open || o.id !== orderId) return;
    if (action === 'pay') {
      const paid = activeOrder();
      const desc = paid?.deferred
        ? esc(paid.title) + ' 将于 ' + date(paid.start) + ' 生效'
        : `${n(result.points)} 点已到账，当前余额 ${n(user.balance)} 点`;
      dialog(
        'paid',
        '',
        `<div class="center"><div class="pay-icon">${I.check}</div><h2>支付成功</h2><p class="padded">${desc}</p></div>`,
        button('orders', '查看订单', 'pill') + button('close', '完成', 'solid'),
        'receipt-done'
      );
    } else {
      close();
      toast(action === 'refund' ? '已退款 ' + money(result.refundFen) : '订单已取消');
    }
  } catch (err) {
    if (modal.open && orderId === o.id) {
      order(o.id);
      el('orderError').textContent = err.message;
    } else report(err);
  } finally {
    busy = false;
    buttons.forEach((btn) => (btn.disabled = false));
  }
}
function showCoverDetail() {
  const [img, title, text] = covers()[coverNo];
  openDialog(
    'art',
    '<div class="work">' +
      round('close', 'x', '关闭', '', 'float-close') +
      '<div class="poster">' +
      pic(img, title) +
      '</div><div class="inspector"><div><h2 id="modalTitle">' +
      esc(title) +
      '</h2><span class="dim">灵感推荐</span></div><div><h4>提示词</h4><p>' +
      esc(text) +
      '</p></div>' +
      facts([
        ['画面风格', ['旅行摄影', '风景摄影', '人像写真'][coverNo]],
        ['画面比例', ['4:5', '16:9', '3:4'][coverNo]],
      ]) +
      '<footer>' +
      favoriteButton(img) +
      button('close', '返回充值', 'pill') +
      button('usePhoto', '做同款', 'solid', text) +
      '</footer></div></div>',
    'viewer'
  );
}
function updateCustom(input) {
  custom = input.value = input.value.replace(/[^\d]/g, '').slice(0, 10);
  picked = null;
  $('.custom').classList.toggle('chosen', !!custom);
  syncOffer();
}
const walletActions = {
  customSwitch() {
    amountMode = 1 - amountMode;
    if (amountMode) {
      custom = '';
      picked = null;
    } else {
      picked = 3000;
      custom = '';
    }
    draw();
    el('custom')?.focus();
  },
  walletCover(v) {
    coverNo = +v;
    $('.sea').innerHTML = photoFront();
    loadImages($('.sea'));
  },
  coverDetail: showCoverDetail,
  faq() {
    $('.qa').scrollIntoView({
      behavior: matchMedia('(prefers-reduced-motion:reduce)').matches ? 'auto' : 'smooth',
    });
  },
  buyTab(v) {
    walletTab = +v;
    draw();
  },
  pick(v) {
    custom = '';
    picked = +v;
    selectBody();
  },
  choosePlan(v) {
    planChoice = +v;
    selectBody();
  },
  compare,
  checkout,
  order: inspectOrder,
  askRefund,
  pay: () => updateOrder('pay'),
  cancelOrder: () => updateOrder('cancel'),
  refund: () => updateOrder('refund'),
};
setInterval(async () => {
  if (dialogPage !== 'order' || !el('timer') || busy) return;
  const o = activeOrder();
  if (!o) return;
  el('timer').textContent = countdown(o);
  if (Date.now() >= o.deadline) {
    busy = true;
    try {
      await wallet();
      if (dialogPage === 'order' && orderId === o.id) {
        draw();
        order(o.id);
      }
    } catch (err) {
      report(err);
    } finally {
      busy = false;
    }
  }
}, 1000);

export { walletPage, enterWallet, syncOffer, walletActions, updateCustom, status, perks, inspectOrder };
