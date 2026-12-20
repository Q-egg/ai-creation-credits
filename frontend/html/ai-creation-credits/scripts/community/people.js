import { esc, I, main, button, round, popup, report, toast, navigate, route, draw } from '../ui.js';
import { events, user, workFor, library, safeImage } from '../store.js';
import {
  allPages,
  avatar,
  bindPeople,
  community,
  confirmAction,
  copy,
  emptyState,
  followButton,
  icons,
  layer,
  mine,
  peoplePath,
  personRow,
  run,
  timeOf,
} from './common.js';
import { syncCards, templateCard, wall } from './cards.js';
import { draftBox, managePins } from './publish.js';

import { chooseVisibility, visibilityNames, names } from './visibility.js';

let owner,
  tab = 'PROFILE',
  historyTab = 'LIKE',
  revision = 0;

export async function privacySettings() {
  if (!window.app.requireUser()) return;
  const rules = await community('/privacy');
  const settings = layer(
    '隐私设置',
    '<div id="listRules"></div><button class="choice-row" id="blockedUsers"><span>黑名单</span>' +
      I.forward +
      '</button>'
  );
  function refresh() {
    settings.querySelector('#listRules').innerHTML = Object.entries(names)
      .map(
        ([kind, name]) =>
          `<button class="choice-row" data-list="${kind}"><span>谁可以查看我的${name}</span><small>${visibilityNames[rules[kind].visibility]}</small>${I.forward}</button>`
      )
      .join('');
  }
  refresh();
  settings.querySelector('#listRules').onclick = run(async (e) => {
    const kind = e.target.closest('[data-list]')?.dataset.list;
    if (!kind) return;
    const rule = await chooseVisibility(rules[kind], kind);
    if (!rule) return;
    await community('/privacy/' + kind, 'PUT', rule);
    rules[kind] = rule;
    refresh();
    toast('隐私设置已保存');
  });
  settings.querySelector('#blockedUsers').onclick = run(() => peopleList(user.id, 'BLOCKS'));
}

async function peopleList(id, kind, position) {
  if (!window.app.requireUser()) return;
  const profile = main.firstElementChild;
  const people = await allPages(peoplePath(id, kind));
  if (!profile.isConnected) return;
  const box = layer(
    names[kind] || '黑名单',
    `<label class="compact-search">${I.loupe}<input placeholder="搜索昵称或造相号"></label><div class="person-list"></div>`
  );
  const input = box.querySelector('input'),
    list = box.querySelector('.person-list');
  list.dataset.kind = kind;
  input.value = position?.query || '';
  function paint() {
    const word = input.value.trim().toLowerCase();
    list.innerHTML =
      people
        .filter((p) => p.nickName.toLowerCase().includes(word) || p.publicNo?.includes(word))
        .map((p) =>
          personRow(
            p,
            '',
            kind === 'BLOCKS' ? `<button class="line" data-free="${p.id}">解除拉黑</button>` : followButton(p)
          )
        )
        .join('') || emptyState(I.people, word ? '没有找到相关用户' : '这里暂时没有用户');
    bindPeople(list, people);
    list.querySelectorAll('[data-free]').forEach(
      (btn) =>
        (btn.onclick = run(async () => {
          await community('/users/' + btn.dataset.free + '/block?active=false', 'PUT');
          people.splice(
            people.findIndex((p) => String(p.id) === btn.dataset.free),
            1
          );
          paint();
          window.app.reloadFeed();
        }))
    );
  }
  input.oninput = paint;
  paint();
  if (position) list.scrollTop = position.scroll;
}

async function block(person) {
  if (!window.app.requireUser()) return;
  const active = !person.blocked;
  if (
    active &&
    !(await confirmAction(
      '确认拉黑该用户？',
      '拉黑',
      '双方将无法关注、私信或查看彼此的作品。已有的关注、点赞和收藏将被清除，解除拉黑后不会恢复。'
    ))
  )
    return;
  await community('/users/' + person.id + '/block?active=' + active, 'PUT');
  window.app.reloadFeed();
  draw();
  toast(active ? '已拉黑' : '已解除拉黑');
}

function intro(p, own) {
  const controls = own
    ? button('edit', '编辑资料', 'line') + round('profileMenu', 'dots', '账号操作')
    : p.blocked
      ? '<button class="line" id="unblock">解除拉黑</button>'
      : `<button class="line" id="sendDirect">私信</button>${followButton(p)}<button class="circle" aria-label="更多操作" id="profileMore">${I.dots}</button>`;
  return `<section class="landscape" style="--cover-at:${p.cover === '/imgs/spring/alpine-dawn.webp' ? '12%' : '45%'}">
    <img src="${avatar(p.cover)}" alt="个人封面">${own ? button('cover', I.camera + '更换封面') : ''}
    </section>
    <section class="identity">
      <button ${own ? 'data-act="edit" aria-label="更换头像"' : 'id="zoomAvatar" aria-label="查看头像"'} class="photo">
        <img src="${avatar(p.icon)}" alt="头像"></button>
      <div class="profile-copy">
        <div class="flex"><h2>${esc(p.nickName)}</h2>${p.city ? `<span class="flex place">${I.location}${esc(p.city)}</span>` : ''}</div>
        <button class="user-number" title="复制造相号" id="publicNo">造相号　${p.publicNo} ${I.copy}</button>
        ${p.introduce ? `<p>${esc(p.introduce)}</p>` : ''}
        ${
          p.blocked
            ? ''
            : `<div class="stats">
           <button data-people="FOLLOWING"><b class="num">${p.followee}</b>关注</button>
           <button data-people="FANS"><b class="num">${p.fans}</b>粉丝</button>
           <span><b class="num">${p.received}</b>获赞与收藏</span>
        </div>`
        }
      </div>
      <div class="personal-actions flex">${controls}</div>
    </section>`;
}

function privateHistory(kind) {
  const items = [];
  for (const [key, state] of user.reactions) {
    if (kind === 'SAVE' ? state.saved : state.liked) {
      const item = workFor(key);
      if (item) items.push(templateCard(item, kind === 'SAVE' ? state.savedAt : state.likedAt));
    }
  }
  if (kind === 'SAVE')
    for (const asset of library) {
      if (asset.favorite && !workFor(asset.key))
        items.push({
          ...asset,
          icon: safeImage(user.avatar),
          nickName: user.nick,
          reactedAt: asset.favoriteAt || asset.createTime,
        });
    }
  return items;
}

async function showWorks(p, own) {
  const tag = ++revision;
  const wallArea = main.querySelector('#profileList');
  if (!wallArea) return;
  const history = tab === 'HISTORY';
  const mode = history ? historyTab : 'PROFILE';
  main
    .querySelectorAll('[data-section]')
    .forEach((btn) => btn.setAttribute('aria-pressed', String(btn.dataset.section === tab)));
  main
    .querySelectorAll('[data-history]')
    .forEach((btn) => btn.setAttribute('aria-pressed', String(btn.dataset.history === historyTab)));
  main.querySelector('.history-selector').hidden = !history;
  if (own) main.querySelector('#pinManage').hidden = history;
  if (history && !p.visibleLists.includes(mode)) {
    wallArea.className = '';
    wallArea.innerHTML = emptyState(I.lock, '对方设置了隐私权限');
    return;
  }
  const [posts, drafts] = await Promise.all([
    allPages(`/public/feed?tab=${mode}&authorId=${p.id}`),
    own && !history ? community('/drafts') : [],
  ]);
  if (!wallArea.isConnected || tag !== revision) return;
  if (history && own) {
    posts.push(...privateHistory(mode));
    posts.sort((a, b) => timeOf(b.reactedAt) - timeOf(a.reactedAt));
  }
  let entry;
  if (drafts.length) {
    const keys = drafts
      .flatMap((d) => d.content.images)
      .map((img) => library.find((a) => a.assetId === img.assetId)?.key);
    const first = keys.find(Boolean);
    entry = {
      markup: `<button class="draft-entry">${first ? `<img alt="" src="${esc(safeImage(first))}">` : ''}
      <span>${I.edit}草稿箱 · ${drafts.length}</span></button>`,
      open: run(() => draftBox()),
    };
  }
  if (!entry && !posts.length) {
    wallArea.className = '';
    wallArea.innerHTML = emptyState(I.image, history ? '还没有' + names[mode] + '的作品' : '还没有发布作品');
    return;
  }
  wall(wallArea, posts, entry);
}

export function profilePosition() {
  return { tab, historyTab, scroll: window.scrollY };
}

export async function showProfile(id, position) {
  const own = mine(id);
  if (position) {
    tab = position.tab;
    historyTab = position.historyTab;
  } else if (owner?.id !== Number(id)) {
    tab = 'PROFILE';
    historyTab = 'LIKE';
  }
  const seq = ++revision;
  main.innerHTML = '<div class="profile-wrap member-page"></div>';
  const box = main.firstElementChild;
  let p;
  try {
    p = await community('/public/users/' + id);
  } catch (err) {
    box.innerHTML = emptyState(I.lock, err.message, '', button('home', '返回首页', 'pill'));
    return;
  }
  if (!box.isConnected || seq !== revision) return;
  owner = p;
  if (!own && p.following) community('/users/' + p.id + '/seen', 'PUT').catch(report);
  box.innerHTML =
    intro(p, own) +
    (p.blocked
      ? emptyState(I.lock, '已将对方加入黑名单')
      : `
    <div class="member-collections">
      <div class="community-tabs"><button data-section="PROFILE">作品</button><button data-section="HISTORY">历史</button></div>
      ${own ? `<button id="pinManage" class="plain">${icons.pin}管理置顶</button>` : ''}
    </div>
    <div class="history-selector choice-tabs" hidden><button data-history="LIKE">点赞</button><button data-history="SAVE">收藏</button></div>
    <div id="profileList"></div>`);
  const find = (s) => box.querySelector(s);
  find('#publicNo').onclick = () => copy(p.publicNo);
  if (!own) {
    find('#zoomAvatar').onclick = () =>
      layer(p.nickName, `<img class="avatar-zoom" src="${avatar(p.icon)}" alt="头像">`);
    if (p.blocked) {
      find('#unblock').onclick = run(() => block(p));
      return;
    }
    find('#sendDirect').onclick = () => navigate('messages/' + id);
    bindPeople(box, [p]);
    find('#profileMore').onclick = (e) => {
      popup(
        e.currentTarget,
        button('copyProfile', I.copy + '复制主页链接') + button('blockUser', icons.stop + '拉黑用户')
      );
      document.querySelector('[data-act=copyProfile]').onclick = () =>
        copy(location.origin + location.pathname + '#user/' + id);
      document.querySelector('[data-act=blockUser]').onclick = run(() => block(p));
    };
  } else find('#pinManage').onclick = run(() => managePins());
  box
    .querySelectorAll('[data-people]')
    .forEach((btn) => (btn.onclick = run(() => peopleList(id, btn.dataset.people))));
  box.querySelectorAll('[data-section],[data-history]').forEach(
    (btn) =>
      (btn.onclick = run(async () => {
        if ((btn.dataset.section === 'HISTORY' || btn.dataset.history) && !window.app.requireUser()) return;
        if (btn.dataset.section) tab = btn.dataset.section;
        if (btn.dataset.history) historyTab = btn.dataset.history;
        if (tab === 'HISTORY' && !p.visibleLists.includes(historyTab) && !btn.dataset.history) {
          historyTab = p.visibleLists.includes('SAVE') ? 'SAVE' : 'LIKE';
        }
        await showWorks(p, own);
      }))
  );
  await showWorks(p, own);
  if (!position || !box.isConnected) return;
  window.scrollTo(0, position.scroll);
  if (position.people) {
    const { kind } = position.people;
    if (kind === 'BLOCKS' && own) await privacySettings();
    if (box.isConnected) await peopleList(id, kind, position.people);
  }
}

const onProfile = () => ['profile', 'user'].includes(route.view);
document.addEventListener('published', () => {
  tab = 'PROFILE';
  navigate('profile');
});
document.addEventListener('relationship', () => {
  if (onProfile()) draw();
});
events.addEventListener('post-reaction', ({ detail: { post, kind } }) => {
  if (!onProfile()) return;
  if (tab === 'HISTORY' && mine(owner?.id) && kind === historyTab) showWorks(owner, true).catch(report);
  else syncCards(main, post);
});
