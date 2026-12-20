import { icon } from './visuals.js';
import { user, savedLabel, safeImage } from './store.js';

const $ = (s) => document.querySelector(s),
  all = (s) => Array.from(document.querySelectorAll(s)),
  el = (id) => document.getElementById(id);
const main = el('page'),
  header = el('top'),
  modal = el('pop'),
  pop = el('popup'),
  toastNode = el('nudge'),
  I = icon;
const esc = (x) =>
  String(x ?? '').replace(
    /[&<>"']/g,
    (c) => ({ '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;', '&': '&amp;' })[c]
  );
const n = (x) => x.toLocaleString('zh-CN'),
  money = (v) =>
    '¥' +
    (v / 100).toLocaleString('zh-CN', { minimumFractionDigits: v % 100 ? 2 : 0, maximumFractionDigits: 2 }),
  b = (v, c = '') => `<b class="num ${c}">${v}</b>`;
const pic = (key, alt = '', c = '') => `<img class="${c}" data-pic="${esc(key)}" alt="${esc(alt)}">`;
function loadImages(root = document) {
  root.querySelectorAll('img[data-pic]').forEach((img) => {
    const src = safeImage(img.dataset.pic);
    if (src) img.src = src;
    else img.classList.add('unavailable');
    img.removeAttribute('data-pic');
  });
}
const button = (a, title, c = '', v = '', extra = '') =>
  `<button type="button" data-act="${a}" data-v="${esc(v)}" class="${c}" ${extra}>${title}</button>`;
const round = (a, ic, label, v = '', c = '') =>
  button(a, I[ic], `circle ${c}`, v, `title="${label}" aria-label="${label}"`);
const tabs = (a, names, value, c = '') =>
  `<div class="tabs ${c}">${names.map((name, index) => button(a, name, '', index, `aria-pressed="${value === index}"`)).join('')}</div>`;
const facts = (rows) =>
  '<dl class="facts">' +
  rows
    .filter(Boolean)
    .map(([x, y]) => `<div><dt>${x}</dt><dd>${y}</dd></div>`)
    .join('') +
  '</dl>';
const empty = (ic, t, act = '') => `<div class="empty">${I[ic]}<h3>${t}</h3>${act}</div>`;

const date = (d) =>
  d.toLocaleDateString('zh-CN', {
    year: 'numeric',
    month: 'long',
    day: 'numeric',
    timeZone: 'Asia/Shanghai',
  });
let toastTimer,
  menuFrom,
  restoreFocus,
  dialogPage = '';
const route = { view: '', returnView: 'home' };
function navigate(page, tab = 0, restoring = false) {
  document.dispatchEvent(new CustomEvent('navigate', { detail: { page, tab, restoring } }));
}
function draw() {
  document.dispatchEvent(new Event('render'));
}
const displayName = (s, l = 18) => esc([...s].slice(0, l).join('') + ([...s].length > l ? '…' : ''));
function toast(s) {
  clearTimeout(toastTimer);
  (Array.from(document.querySelectorAll('dialog[open]')).at(-1) || document.body).append(toastNode);
  toastNode.textContent = s;
  toastNode.className = 'show';
  toastTimer = setTimeout(() => {
    toastNode.className = '';
  }, 2100);
}
function hidePopup() {
  if (menuFrom) menuFrom.classList.remove('on');
  menuFrom = null;
  pop.hidden = true;
}
function popup(node, content, side = false) {
  if (menuFrom === node) {
    hidePopup();
    return;
  }
  hidePopup();
  menuFrom = node;
  node.classList.add('on');
  pop.innerHTML = content;
  pop.hidden = false;
  const r = node.getBoundingClientRect();
  const y = side ? r.bottom - pop.offsetHeight : r.bottom + 6;
  pop.style.top = Math.max(8, Math.min(y, innerHeight - pop.offsetHeight - 10)) + 'px';
  pop.style.left =
    Math.min(
      innerWidth - pop.offsetWidth - 12,
      Math.max(10, side ? r.right + 13 : r.right - pop.offsetWidth)
    ) + 'px';
}
const filter = (act, text, iconName) => button(act, (iconName ? I[iconName] : '') + text + I.down, 'filter');
function filterMenu(node, key, opts, value) {
  popup(
    node,
    opts
      .map((v, i) =>
        button(
          key,
          v + (value === i ? '<span class="grow"></span>' + I.check : ''),
          '',
          i,
          `aria-pressed="${value === i}"`
        )
      )
      .join('')
  );
}
function menu(node) {
  popup(
    node,
    button('wallet', I.money + '充值中心') +
      button('account', I.user + '账户中心') +
      button('privacy', I.lock + '隐私设置') +
      button('login', I.lock + '登录注册') +
      '<hr>' +
      button('about', I.about + '使用说明') +
      (user.id ? button('logout', I.exit + '退出登录') : ''),
    true
  );
}
function openDialog(type, markup, style = '') {
  hidePopup();
  if (!modal.open) restoreFocus = document.activeElement;
  clearTimeout(toastTimer);
  toastNode.className = '';
  dialogPage = type;
  modal.className = style;
  modal.innerHTML = markup;
  loadImages(modal);
  if (!modal.open) modal.showModal();
  modal.scrollTop = 0;
}
function dialog(type, title, content, actions = '', style = '') {
  openDialog(
    type,
    `<div class="dialog-body"><div class="dialog-head"><h2 id="modalTitle">${title}</h2>${round('close', 'x', '关闭')}</div>${content}${actions ? `<div class="dialog-actions">${actions}</div>` : ''}</div>`,
    style
  );
}
function close(silent = false) {
  if (!modal.open) return;
  const isAuth = dialogPage === 'auth';
  dialogPage = '';
  modal.close();
  modal.innerHTML = '';
  clearTimeout(toastTimer);
  toastNode.className = '';
  if (!silent && isAuth && route.view === 'login') {
    navigate(route.returnView);
    return;
  }
  if (restoreFocus?.isConnected) restoreFocus.focus({ preventScroll: true });
}
modal.addEventListener('cancel', (e) => {
  e.preventDefault();
  close();
});
modal.addEventListener('click', (e) => {
  if (e.target !== modal) return;
  const r = modal.getBoundingClientRect();
  if (e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom) close();
});
document.addEventListener('pointerdown', (e) => {
  if (!pop.contains(e.target) && !menuFrom?.contains(e.target)) hidePopup();
});
document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape' && !pop.hidden) {
    menuFrom?.focus();
    hidePopup();
  }
});
window.addEventListener('resize', hidePopup);
window.addEventListener('scroll', hidePopup, { passive: true });
function favoriteButton(key) {
  const active = user.favorites.has(key);
  return button(
    'toggleSaved',
    I.like + `<span aria-live="polite">${savedLabel(key)}</span>`,
    'save-work',
    key,
    `aria-label="${active ? '取消收藏' : '收藏'}" aria-pressed="${active}"`
  );
}

function renderSave(btn, k) {
  const active = user.favorites.has(k);
  btn.setAttribute('aria-pressed', String(active));
  btn.setAttribute('aria-label', active ? '取消收藏' : '收藏');
  btn.querySelector('span').textContent = savedLabel(k);
}
function report(error) {
  toast(error.message || '操作未完成，请稍后重试');
}
function askPrice(points) {
  return new Promise((resolve) => {
    const dialog = document.createElement('dialog');
    dialog.setAttribute('aria-label', '确认生成费用');
    dialog.innerHTML =
      '<div class="dialog-body"><div class="dialog-head"><h2>确认生成费用</h2></div><p>本次报价为 ' +
      n(points) +
      ' 点，与预估费用不同。是否继续生成？</p><div class="dialog-actions"><button class="pill">返回编辑</button><button class="solid">确认生成</button></div></div>';
    dialog.querySelector('.pill').onclick = () => dialog.close();
    dialog.querySelector('.solid').onclick = () => dialog.close('ok');
    dialog.onclose = () => {
      resolve(dialog.returnValue === 'ok');
      dialog.remove();
    };
    document.body.append(dialog);
    dialog.showModal();
  });
}
export {
  $,
  all,
  el,
  main,
  header,
  modal,
  pop,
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
  empty,
  date,
  displayName,
  toast,
  report,
  hidePopup,
  popup,
  menu,
  filter,
  filterMenu,
  openDialog,
  dialog,
  close,
  route,
  navigate,
  draw,
  favoriteButton,
  renderSave,
  askPrice,
};
