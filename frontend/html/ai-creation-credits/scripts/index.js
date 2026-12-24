import * as store from './store.js';
import { user, events, reaction, initialize, guides } from './store.js';
import * as creation from './generation.js';
import { upload, download, image } from './api.js';
import { icon, photos, creditBlock, shortcut } from './visuals.js';
import { authActions, authHeader, authBackdrop, startAuth, updateOtp } from './auth.js';
import * as common from './community/common.js';
import { mountDiscover } from './community/explore.js';
import { interact } from './community/cards.js';
import { showProfile, profilePosition, privacySettings } from './community/people.js';
import { publish, postAction, showRelated } from './community/publish.js';
import { showInbox, inboxPosition, startInbox, leaveInbox, share } from './community/inbox.js';
import { accountPage, profileActions, enterProfile, currentTab, editProfile } from './profile.js';
import { historyPage, historyActions, searchBar, search, renderStories, updatePrice } from './history.js';
import { walletPage, enterWallet, syncOffer, walletActions, updateCustom } from './wallet.js';
import {
  $,
  all,
  el,
  main,
  header,
  pop,
  dialogPage,
  I,
  esc,
  n,
  pic,
  loadImages,
  button,
  round,
  empty,
  toast,
  report,
  hidePopup,
  menu,
  dialog,
  close,
  route,
  navigate,
  draw,
  renderSave,
  askPrice,
} from './ui.js';
const names = {
  wallet: '充值中心',
  profile: '我',
  user: '个人主页',
  account: '账户中心',
  messages: '消息',
  history: '生成记录',
  login: '登录注册',
};
const views = {
  home: '首页',
  assets: '我的资产',
  faves: '我的收藏',
  projects: '我的项目',
  studio: '图像创作',
  events: '热门活动',
};

const labels = ['首页', '图像创作', '我的资产', '热门活动', '消息', '我', '更多', '说明'];
el('inboxLink').innerHTML = common.icons.chat + '<i id="inboxBadge" hidden></i>';
all('.sidebar a').forEach((link, i) => {
  link.dataset.label = labels[i];
  link.insertAdjacentHTML('beforeend', '<span class="rail-word">' + labels[i] + '</span>');
  link.setAttribute('aria-label', link.title);
});
const sidebarActions = ['home', 'studio', 'assets', 'events', 'messages', 'profile'];
all('.shortcuts a').forEach((a, i) => {
  a.dataset.act = sidebarActions[i];
  a.tabIndex = 0;
  a.setAttribute('role', 'button');
  a.setAttribute('aria-label', a.title);
});
el('switcher').dataset.act = 'switch';
el('info').dataset.act = 'about';
all('.bottom a').forEach((a) => {
  a.tabIndex = 0;
  a.setAttribute('role', 'button');
  a.setAttribute('aria-label', a.title);
});
document.addEventListener('keydown', (e) => {
  if (e.target.matches('a[role=button]') && [' ', 'Enter'].includes(e.key)) {
    e.preventDefault();
    e.target.click();
  }
});

function render(position) {
  const view = route.view;
  if (!Object.hasOwn(names, view)) return;
  document.title = names[view] + ' · 造相';
  el('userAvatar').innerHTML =
    (view === 'login' ? I.user : pic(user.avatar, '个人中心')) + '<span class="rail-word">我</span>';
  markRail(view);
  header.hidden = view === 'messages';
  if (view === 'messages') {
    header.replaceChildren();
    loadImages(el('userAvatar'));
    showInbox(route.target, position).catch(report);
    return;
  }
  header.innerHTML =
    view === 'login'
      ? authHeader()
      : `<h1>${names[view]}</h1>${view === 'history' ? searchBar() : ''}${view === 'wallet' ? '<div class="credit vA">' + button('faq', '常见问题', 'plain') + '<i class="divider"></i>' + button('orders', I.order + '订单记录', 'plain') + round('exitWallet', 'x', '关闭充值中心', '', 'exit-wallet') + '</div>' : creditBlock}`;
  if (view === 'profile' || view === 'user') {
    const fromWork = history.state?.fromWork;
    if (view === 'user' || history.state?.fromApp) {
      header.insertAdjacentHTML('afterbegin', round('profileBack', 'back', fromWork ? '返回笔记' : '返回'));
    }
    showProfile(view === 'profile' ? user.id : route.target, position).catch(report);
  } else {
    main.innerHTML = { wallet: walletPage, account: accountPage, history: historyPage, login: authBackdrop }[
      view
    ]();
  }
  if (view === 'wallet') syncOffer();
  showBalance();
  loadImages();
}

const frames = new Map();
let assetIntent = null;
let walletFrom = { page: 'home', y: 0 },
  ready = false,
  editorIntent = null;
function markRail(v) {
  if (['history', 'projects', 'faves'].includes(v)) v = 'assets';
  if (v === 'account') v = 'profile';
  for (const a of all('.shortcuts a')) {
    const on = a.dataset.act === v || (v === 'login' && a.dataset.act === 'home');
    a.classList.toggle('active', on);
    if (on) a.setAttribute('aria-current', 'page');
    else a.removeAttribute('aria-current');
  }
}
function refreshIdentity() {
  for (const f of frames.values()) f.contentWindow.updateIdentity?.();
}
function showBalance() {
  for (const s of all('[data-balance],.credit strong')) s.textContent = n(user.balance);
  for (const f of frames.values()) {
    const d = f.contentDocument;
    if (!d) continue;
    for (const s of d.querySelectorAll('.credit strong')) s.textContent = n(user.balance);
    f.contentWindow.showBalance?.(user.balance);
  }
}
function leaveFrame() {
  document.body.classList.remove('show-prior', 'prior-dialog');
  for (const frame of frames.values()) frame.hidden = true;
}
function enterFrame(name, restoring = false, position) {
  const group = ['faves', 'projects'].includes(name) ? 'assets' : name;
  const avatar = el('userAvatar');
  avatar.innerHTML = (user.id ? pic(user.avatar, '个人中心') : I.user) + '<span class="rail-word">我</span>';
  loadImages(avatar);
  document.body.classList.add('show-prior');
  document.title = views[name] + ' · 造相';
  markRail(restoring && walletFrom.active ? walletFrom.active : name);
  const select = (f) => {
    f.classList.remove('detail-host');
    f.contentDocument?.body?.classList.remove('detail-only');
    if (f.hidden) return;
    if (group === 'home' && position) f.contentWindow.restoreFeed(position).catch(report);
    else f.contentWindow.activate?.(route.view, restoring || !!position);
    if (group === 'assets' && assetIntent && f.contentWindow.openAsset) {
      f.contentWindow.openAsset(assetIntent);
      assetIntent = null;
    }
    if (group === 'studio' && editorIntent && f.contentWindow.createFrom) {
      const value = editorIntent;
      editorIntent = null;
      f.contentWindow.createFrom(value);
    }
    document.body.classList.toggle('prior-dialog', !!f.contentDocument?.querySelector('dialog[open]'));
    showBalance();
  };
  const f = getFrame(group);
  f.hidden = false;
  f.ready.then(() => {
    if (route.view === name) select(f);
  });
}
function getFrame(group) {
  if (frames.has(group)) return frames.get(group);
  // 页面拥有各自的滚动区域和编辑状态，打开充值中心时保留原页面。
  const f = document.createElement('iframe');
  frames.set(group, f);
  f.className = 'priorFrame';
  f.title = views[group];
  f.src = group + '.html';
  f.hidden = true;
  f.ready = new Promise(
    (resolve) =>
      (f.onload = () => {
        const d = f.contentDocument;
        if (!d) return;
        for (const x of d.querySelectorAll('.credit .topup,.credit .balance')) {
          if (!user.id) {
            x.hidden = true;
            continue;
          }
          if (group === 'events' && x.classList.contains('balance')) continue;
          x.tabIndex = 0;
          x.setAttribute('role', 'button');
          x.onclick = () => navigate(x.classList.contains('balance') ? 'account' : 'wallet');
          x.onkeydown = (e) => {
            if (['Enter', ' '].includes(e.key)) {
              e.preventDefault();
              x.click();
            }
          };
        }
        if (!user.id && d.querySelector('.credit')) {
          const sign = d.createElement('button');
          sign.className = 'topup';
          sign.textContent = '登录';
          sign.onclick = () => navigate('login');
          d.querySelector('.credit').replaceChildren(sign);
        }
        d.addEventListener('pointerdown', hidePopup, true);
        new MutationObserver(() => {
          if (!f.hidden) document.body.classList.toggle('prior-dialog', !!d.querySelector('dialog[open]'));
        }).observe(d.body, { subtree: true, attributes: true, attributeFilter: ['open'] });
        resolve();
      })
  );
  document.body.append(f);
  return f;
}

// 每个历史条目独立保存位置，只记界面状态和编号，内容仍按当前权限获取。
function rememberPosition() {
  const home = frames.get('home')?.contentWindow;
  let position;
  if (route.view === 'messages') position = inboxPosition();
  else if (route.view === 'user' || route.view === 'profile') position = profilePosition();
  else if (route.view === 'home') position = home?.feedPosition?.();
  else position = { scroll: window.scrollY };

  const work = home?.workPosition?.();
  const picker = $('.community-layer[open] .person-list');
  if (picker && position) {
    const list = {
      query: picker.parentElement.querySelector('input').value,
      scroll: picker.scrollTop,
    };
    if (picker.dataset.kind) position.people = { ...list, kind: picker.dataset.kind };
    else if (work) work.share = list;
  }
  history.replaceState({ ...history.state, position, work }, '');
}

function goUser(id) {
  const path = common.mine(id) ? 'profile' : 'user/' + id;
  rememberPosition();
  history.pushState({ fromApp: true, fromWork: !!history.state.work }, '', '#' + path);
  go(path);
}

async function openWork(key, order, restore) {
  const origin = route.path;
  const frame = getFrame('home');
  try {
    await frame.ready;
    if (route.path !== origin) return;
    const overlay = route.view !== 'home';
    frame.classList.toggle('detail-host', overlay);
    frame.contentDocument.body.classList.toggle('detail-only', overlay);
    if (overlay) frame.hidden = false;
    await frame.contentWindow.openWork(key, order, restore);
  } catch (error) {
    if (route.path !== origin) return;
    workClosed();
    report(error);
  }
}

function workClosed() {
  const frame = frames.get('home');
  if (frame?.classList.contains('detail-host')) {
    frame.hidden = true;
    frame.classList.remove('detail-host');
    frame.contentDocument.body.classList.remove('detail-only');
    document.body.classList.remove('prior-dialog');
  }
  if (route.path?.startsWith('post/')) {
    if (location.hash.slice(1) === route.path) history.replaceState(null, '', '#home');
    route.path = 'home';
  } else if (history.state?.work && location.hash.slice(1) === route.path) {
    history.replaceState({ ...history.state, work: null }, '');
  }
}
function go(page, tab = 0, restoring = false, position) {
  if (!ready) return;
  const match = /^(user|messages|post)\/(\d+)$/.exec(page);
  let target = match?.[2];
  if (match) page = match[1] === 'post' ? 'home' : match[1];
  if (!Object.hasOwn(names, page) && !Object.hasOwn(views, page)) page = 'home';
  if (page === 'user' && common.mine(target)) page = 'profile';
  if (!user.id && !['home', 'user', 'login', 'events'].includes(page)) page = 'login';
  const path = match && (match[1] === page || match[1] === 'post') ? match[0] : page;
  if (page === 'wallet' && !position && route.view && route.view !== 'wallet' && route.view !== 'login') {
    walletFrom = {
      page: route.path,
      y: window.scrollY,
      tab: currentTab(),
      active: $('.shortcuts a.active')?.dataset.act,
    };
  }
  if (page === 'login' && route.view && route.view !== 'login') route.returnView = route.path;
  if (page === 'home' && route.view && route.view !== 'home' && location.hash.slice(1) === route.path) {
    rememberPosition();
  }
  if (route.view === 'messages') leaveInbox();
  document.querySelectorAll('.community-layer[open]').forEach((dialog) => dialog.close());
  const home = frames.get('home');
  // 游客在首页操作被要求登录时，关闭登录框后继续查看刚才的作品。
  if (home?.classList.contains('detail-host') || (route.view === 'home' && page !== 'login')) {
    home?.contentWindow.closeWork?.();
  }
  hidePopup();
  close(true);
  leaveFrame();
  route.view = page;
  route.target = target;
  route.path = path;
  document.body.dataset.view = page;
  if (location.hash.slice(1) !== path) location.hash = path;
  const work = history.state?.work;
  if (Object.hasOwn(views, page)) {
    enterFrame(page, restoring, position);
    if (!work && match?.[1] === 'post') openWork('p' + target);
  } else {
    if (!position && page === 'account') enterProfile(tab, restoring);
    if (!position && page === 'wallet') enterWallet(tab);
    render(position);
    window.scrollTo(0, restoring ? walletFrom.y : position?.scroll || 0);
    if (page === 'login') startAuth();
  }
  if (work) openWork(work.key, work.order, work);
}
function about() {
  const list = guides
    .map((g) => `<details><summary>${esc(g.title)}${I.down}</summary><p>${esc(g.body)}</p></details>`)
    .join('');
  dialog(
    'about',
    '使用说明',
    list || '<p>在创作页输入提示词，并设置模型与画面比例。已生成的图片可在资产页查看和管理。</p>',
    button('close', '知道了', 'black')
  );
}
function createFrom(draft) {
  editorIntent = draft;
  navigate('studio');
}
const commands = {
  ...authActions,
  ...profileActions,
  ...walletActions,
  ...historyActions,
  switch: (v, node) => menu(node),
  about,
  close: () => close(),
  exitWallet: () => go(walletFrom.page, walletFrom.tab, true),
  profileBack: () => (history.state?.fromApp ? history.back() : go('home')),
  privacy: privacySettings,
  ledger: () => go('account'),
  membership: () => go('wallet', 1),
  orders: () => go('account', 2),
  usePhoto: (text) => createFrom({ text }),
  toggleSaved: async (k, node) => {
    await reaction(k, 'SAVE', !user.favorites.has(k));
    renderSave(node, k);
  },
};
document.addEventListener('navigate', ({ detail }) => go(detail.page, detail.tab, detail.restoring));
document.addEventListener('render', () => render());
document.addEventListener('click', async (e) => {
  const node = e.target.closest('[data-act]');
  if (!node || node.disabled || node.dataset.pending) return;
  const a = node.dataset.act;
  if (pop.contains(node)) hidePopup();
  if (a === 'home' && route.path === 'home' && !document.body.classList.contains('prior-dialog')) {
    hidePopup();
    return frames.get('home')?.contentWindow.revisitHome?.();
  }
  if (Object.hasOwn(views, a) || Object.hasOwn(names, a)) return go(a);
  if (!Object.hasOwn(commands, a)) return;
  node.dataset.pending = '1';
  try {
    await commands[a](node.dataset.v, node, e);
  } catch (err) {
    report(err);
  } finally {
    delete node.dataset.pending;
  }
});
document.addEventListener('input', (e) => {
  const f = e.target;
  if (f.id === 'custom') updateCustom(f);
  if (f.id === 'query') search(f.value);
  if (dialogPage === 'editor') updatePrice();
  if (dialogPage === 'auth' && ['phone', 'sms'].includes(f.id) && f.inputMode === 'numeric') {
    f.value = f.value.replace(/[^\d]/g, '');
    if (f.id === 'phone') {
      if (el('sms')) el('sms').value = '';
      updateOtp();
    }
  }
});
document.addEventListener('keydown', (e) => {
  if (e.key !== 'Enter' || e.isComposing || e.target.tagName !== 'INPUT') return;
  if (dialogPage === 'auth') $('[data-act="loginNow"]')?.click();
  if (e.target.id === 'custom') $('[data-act="checkout"]')?.click();
});
events.addEventListener('balance', showBalance);
events.addEventListener('reactions', () => {
  for (const f of frames.values()) f.contentWindow.syncSaved?.();
  if (route.view === 'profile') draw();
  renderStories();
});
events.addEventListener('works', () => {
  for (const f of frames.values()) f.contentWindow.refreshWorks?.();
});
events.addEventListener('settled', () => {
  if (['account', 'wallet'].includes(route.view)) draw();
});
events.addEventListener('pollError', () => toast('任务已受理，可在我的资产中查看生成记录'));
// 连续访问同一主页时 URL 不变，浏览器只触发 popstate。
window.addEventListener('popstate', ({ state }) => {
  if (location.hash.slice(1) === route.path && (state?.position || state?.fromApp)) {
    go(route.path, 0, false, state.position);
  }
});
window.addEventListener('hashchange', () => {
  const page = location.hash.slice(1) || 'home';
  if (page === route.path) return;
  // 使用浏览器返回时也走发布页的存稿与放弃修改确认。
  if (document.querySelector('.publisher[open]')) {
    history.replaceState(null, '', '#' + route.path);
    const top = [...document.querySelectorAll('.community-layer[open]')].at(-1);
    top.querySelector('[data-dismiss]').click();
    return;
  }
  go(page, 0, false, history.state?.position);
});
window.app = {
  ...store,
  social: { ...common, mountDiscover, interact, postAction, goUser, share },
  openWork,
  workClosed,
  publish,
  showRelated,
  openAsset(key) {
    assetIntent = key;
    go('assets');
  },
  reloadFeed() {
    frames.get('home')?.contentWindow.activate?.();
  },
  ...creation,
  photos,
  icon,
  shortcut,
  upload,
  download,
  image,
  navigate,
  createFrom,
  renderSave,
  report,
  refreshIdentity,
  askPrice,
  esc,
  markRail,
  route,
  editProfile() {
    go('profile');
    editProfile();
  },
  requireUser() {
    if (user.id) return true;
    go('login');
    return false;
  },
};
async function boot(attempt = 0) {
  try {
    await initialize();
    ready = true;
    go(location.hash.slice(1) || (user.id ? 'home' : 'login'), 0, false, history.state?.position);
    creation.resume();
    if (user.id) startInbox();
  } catch (error) {
    if (attempt < 3 && !ready) {
      main.innerHTML = empty('image', '正在连接造相…');
      setTimeout(() => boot(attempt + 1), 1200 * (attempt + 1));
      return;
    }
    main.innerHTML = empty('image', esc(error.message), button('retryBoot', '重新加载', 'pill'));
    commands.retryBoot = () => location.reload();
  }
}
boot();
