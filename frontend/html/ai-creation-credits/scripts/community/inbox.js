import { inboxEvents, image, forgetImage } from '../api.js';
import { user } from '../store.js';
import { I, esc, main, route, toast, popup, hidePopup, report } from '../ui.js';
import {
  allPages,
  community,
  layer,
  mine,
  avatar,
  icons,
  preview,
  timeOf,
  shortDate,
  loadPictures,
  emptyState,
  confirmAction,
  copy,
  run,
  bindPeople,
  followButton,
  personRow,
} from './common.js';
import { selectAssets } from './composer.js';

const labels = { EMOJI: '[表情]', PHOTO: '[图片]', ASSET: '[图片]', POST: '[作品]' };
const reactions = { LIKE: '点赞了你的作品', SAVE: '收藏了你的作品', FOLLOW: '关注了你' };
const emotes = [
  '😀',
  '😄',
  '🤩',
  '🥰',
  '🥹',
  '😎',
  '🤗',
  '😂',
  '😮',
  '🫶',
  '🤝',
  '👏',
  '👍',
  '✌️',
  '👌',
  '🙌',
  '❤️',
  '💙',
  '🎨',
  '✨',
  '🌸',
  '🌈',
  '🌙',
  '☀️',
  '📷',
  '🌊',
  '🎈',
  '🎉',
  '🍀',
  '🐱',
];
const by = (id) => document.getElementById(id);
const conversation = (id) => '/chats/' + id;
const messagePath = (id) => '/messages/' + id;
const photoPath = (id) => '/api/community' + messagePath(id) + '/image';
const badge = (n, muted = false) =>
  n
    ? `<i class="unread ${muted ? 'quiet' : ''}">${muted ? '' : Math.min(99, n) + (n > 99 ? '+' : '')}</i>`
    : '';
const drafts = new Map();
let inbox,
  active = '',
  thread,
  loadVersion = 0,
  inboxVersion = 0,
  refreshTimer,
  tab = 'PRIVATE',
  notices = [],
  listOffset = 0,
  loadedNotices = 0;
let messages = [],
  uploadPending = false;

function localTime(iso) {
  if (!iso) return '';
  const time = timeOf(iso),
    formatter = { timeZone: 'Asia/Shanghai', hour: '2-digit', minute: '2-digit', hour12: false };
  const today = new Date().toISOString();
  return shortDate(today) === shortDate(iso) ? time.toLocaleTimeString('zh-CN', formatter) : shortDate(iso);
}

function current() {
  return inbox?.conversations.find((c) => String(c.peerId) === active);
}
async function refresh() {
  const version = ++inboxVersion;
  const data = await community('/inbox');
  if (version !== inboxVersion) return;
  const old = inbox;
  inbox = data;
  const marker = by('inboxBadge');
  marker.hidden = !data.unread;
  marker.textContent = data.unread > 99 ? '99+' : data.unread;
  marker.setAttribute('aria-label', data.unread + ' 条未读消息');
  if (old && data.unread > old.unread && route.view !== 'messages') {
    const newMessage = data.conversations.find(
      (row) =>
        !row.muted && row.unread > (old.conversations.find((o) => o.peerId === row.peerId)?.unread || 0)
    );
    if (newMessage) toast(newMessage.nickName + ' 发来一条消息');
  }
  if (route.view !== 'messages' || !by('contacts')) return;
  drawList();
  if (active) await updateThread();
  else if ((tab === 'FOLLOW' && data.follows) || (tab === 'REACTION' && data.reactions)) await showNotices();
}

function schedule() {
  clearTimeout(refreshTimer);
  refreshTimer = setTimeout(() => refresh().catch(report), 120);
}
export function startInbox() {
  let stream;
  const connect = async () => {
    stream = new AbortController();
    try {
      await inboxEvents(schedule, stream.signal);
    } catch {
      if (!stream.signal.aborted) schedule();
    }
    if (!stream.signal.aborted) setTimeout(connect, 2500);
  };
  connect();
  window.addEventListener('pagehide', () => stream.abort());
  window.addEventListener('pageshow', (e) => {
    if (e.persisted) connect();
  });
  window.addEventListener('focus', () => {
    if (route.view === 'messages') schedule();
  });
}

function drawList() {
  const query = by('contactQuery').value;
  const search = query.trim().toLowerCase();
  by('clearContacts').hidden = !query;
  by('noticeButtons').innerHTML = [
    ['PRIVATE', '私信', 0],
    ['REACTION', '赞和收藏', inbox.reactions],
    ['FOLLOW', '新增关注', inbox.follows],
  ].map(([key, title, count]) =>
    `<button data-thread="${key}" aria-pressed="${tab === key}"><span>${title}</span>${badge(count)}</button>`
  ).join('');

  const matches = (person) =>
    (person.nickName || '造相用户').toLowerCase().includes(search) || person.publicNo?.includes(search);
  by('contacts').hidden = tab !== 'PRIVATE';
  by('noticeList').hidden = tab === 'PRIVATE';
  if (tab !== 'PRIVATE') {
    drawNotices(notices.filter(matches));
    return;
  }

  by('contacts').innerHTML =
    inbox.conversations.filter(matches).map((c) => {
      const post = !c.recalled && c.lastKind === 'POST';
      const last = c.recalled
        ? '撤回了一条消息'
        : c.lastPostTitle || c.lastText || labels[c.lastKind] || '暂无消息';
      const mute = c.muted ? `<span title="消息免打扰">${icons.mute}</span>` : '';
      return `<div class="contact-row ${c.unread && !c.muted ? 'unseen' : ''}" data-chat="${c.peerId}">
        <button data-thread="${c.peerId}" aria-pressed="${active === String(c.peerId)}">
          <img src="${avatar(c.icon)}" alt="">
          <span class="contact-text">
            <strong>${esc(c.nickName)}${c.pinned ? icons.pin : ''}${mute}</strong>
            <small>${post ? I.image : ''}${esc(last)}</small>
          </span>
          <span class="contact-time"><time>${localTime(c.sentAt)}</time>${badge(c.unread, c.muted)}</span>
        </button>
        <button class="row-options circle" data-options="${c.peerId}" aria-label="会话操作">${I.dots}</button>
      </div>`;
    }).join('') || emptyState(icons.chat, search ? '没有找到联系人' : '暂无会话');
}

function menu(node, entries) {
  popup(node, entries.map(([label], i) => `<button data-menu-item="${i}">${esc(label)}</button>`).join(''));
  document.querySelectorAll('#popup [data-menu-item]').forEach(
    (b) =>
      (b.onclick = run(async () => {
        hidePopup();
        await entries[+b.dataset.menuItem][1]();
      }))
  );
}

function settings(node, peer, full) {
  const c = inbox.conversations.find((v) => String(v.peerId) === peer);
  const update = async (action, value = true) => {
    const erase = action === 'CLEAR' || action === 'HIDE_CLEAR';
    if (erase && !(await confirmAction('清空聊天记录？', '清空', '只清空你这一侧的记录，清空后无法恢复。')))
      return;
    await community(conversation(peer) + '?action=' + action + '&active=' + value, 'PUT');
    if (action.startsWith('HIDE') && active === peer) backToList();
    await refresh();
  };
  const items = [];
  if (full) items.push(['查看主页', () => window.app.social.goUser(peer)]);
  if (c) {
    items.push(
      [c.pinned ? '取消置顶' : '置顶聊天', () => update('PIN', !c.pinned)],
      [c.muted ? '关闭免打扰' : '消息免打扰', () => update('MUTE', !c.muted)]
    );
    if (full) items.push(['清空聊天记录', () => update('CLEAR')]);
    items.push(['删除对话', () => update('HIDE')], ['删除对话并清空聊天记录', () => update('HIDE_CLEAR')]);
  }
  menu(node, items);
}

async function showNotices(more = false, position) {
  const kind = tab;
  const token = ++loadVersion;
  const target = more ? loadedNotices + 1 : position?.pages || loadedNotices || 1;
  const rows = more ? notices.slice() : [];
  let page = more ? loadedNotices : 0;
  while (page < target) {
    const batch = await community('/notices/' + kind + '?current=' + ++page);
    if (token !== loadVersion) return;
    rows.push(...batch);
    if (batch.length < 30) break;
  }
  notices = rows;
  loadedNotices = page;
  drawList();
  if (position) by('noticeList').scrollTop = position.scroll;
  if (!more && (kind === 'FOLLOW' ? inbox.follows : inbox.reactions)) {
    await community('/notices/' + kind + '/read', 'PUT');
  }
}

function noticeRow(row) {
  const summary = reactions[row.kind] + '　' + localTime(row.createdAt);
  if (row.kind === 'FOLLOW') return personRow(row, summary, followButton({ ...row, followsMe: true }));

  const name = esc(row.nickName || '造相用户');
  return `<div class="person-row reaction-notice">
    <button class="notice-avatar" data-person="${row.userId}" aria-label="查看${name}的主页">
      <img src="${avatar(row.icon)}" alt="">
    </button>
    <button class="person-info" data-notice="${row.postId}">
      <span><strong>${name}</strong><small>${esc(summary)}</small></span>
      <img data-src="${preview(row.coverId)}" alt="${esc(row.title)}" title="${esc(row.title)}">
    </button>
  </div>`;
}

function drawNotices(rows) {
  const list = by('noticeList');
  const more = loadedNotices && notices.length === loadedNotices * 30;
  const empty = by('contactQuery').value.trim() ? '没有找到相关消息' : '暂无通知';
  list.innerHTML =
    rows.map(noticeRow).join('') || (loadedNotices && !more ? emptyState(I.blankheart, empty) : '');
  loadPictures(list);
  bindPeople(list, rows);
  list.querySelectorAll('[data-notice]').forEach(
    (button) => (button.onclick = () => window.app.openWork('p' + button.dataset.notice))
  );
  if (more) {
    list.insertAdjacentHTML('beforeend', '<button data-load class="plain">查看更多</button>');
    list.querySelector('[data-load]').onclick = run(() => showNotices(true));
  }
}

function bubble(m) {
  if (m.kind === 'PHOTO' || m.kind === 'ASSET')
    return `<button data-photo="${m.id}" class="chat-photo"><img data-src="${photoPath(m.id)}" alt="聊天图片"></button>`;
  if (m.kind === 'POST') {
    if (!m.postId) return '<span class="unavailable-post">该作品暂不可见</span>';
    const count =
      m.postImageCount > 1 ? `<span class="post-count">${icons.stack}${m.postImageCount}</span>` : '';
    const author = m.postAuthorName
      ? `<span class="post-by"><img src="${avatar(m.postAuthorIcon)}" alt="">${esc(m.postAuthorName)}${I.forward}</span>`
      : '';
    return `<button data-open-post="${m.postId}" class="shared-post">
      <img class="post-cover" data-src="${preview(m.coverId)}" alt="">${count}
      <strong>${esc(m.postTitle)}</strong>${author}
    </button>`;
  }
  return `<span class="message-text ${m.kind === 'EMOJI' ? 'emoji' : ''}">${esc(m.text)}</span>`;
}


function paintMessages(older = false) {
  const viewer = by('threadMessages');
  if (!viewer || !thread) return;
  const oldTop = viewer.scrollTop,
    oldHeight = viewer.scrollHeight;
  const atBottom = oldHeight - oldTop - viewer.clientHeight < 90;
  const previous = messages[0]?.id;
  const latest = messages.at(-1)?.id;
  viewer.innerHTML =
    (older || messages.length >= 30 ? '<button id="loadPast">查看更早的消息</button>' : '') +
    messages
      .map((m, i) => {
        const own = mine(m.senderId);
        const label =
          i === 0 || timeOf(m.sentAt) - timeOf(messages[i - 1].sentAt) > 300000
            ? `<time>${localTime(m.sentAt)}</time>`
            : '';
        if (m.recalled) {
          forgetImage(photoPath(m.id));
          return (
            label +
            `<div class="message-recall">${own ? '你' : '对方'}撤回了一条消息
          ${own && m.kind === 'TEXT' ? `<button data-edit="${m.id}">重新编辑</button>` : ''}</div>`
          );
        }
        const src = own ? user.avatar : thread.peer.icon;
        return (
          label +
          `<div data-message="${m.id}" class="chat-line ${own ? 'outgoing' : ''}">
        <button data-profile="${m.senderId}"><img src="${own ? esc(window.app.safeImage(src)) : avatar(src)}" alt="查看主页"></button>
        ${bubble(m)}
        <button class="message-actions circle" aria-label="消息操作">${I.dots}</button></div>`
        );
      })
      .join('');
  const olderButton = by('loadPast');
  if (olderButton)
    olderButton.onclick = run(async () => {
      const peer = active,
        data = await community(conversation(peer) + '?before=' + previous);
      if (peer !== active || viewer !== by('threadMessages')) return;
      if (!data.messages.length) {
        olderButton.remove();
        return;
      }
      if (messages[0]?.id !== previous) return;
      messages.unshift(...data.messages);
      paintMessages(true);
      if (data.messages.length < 30) by('loadPast')?.remove();
    });
  loadPictures(viewer);
  if (!older && atBottom) viewer.scrollTop = viewer.scrollHeight;
  else viewer.scrollTop = older ? oldTop + viewer.scrollHeight - oldHeight : oldTop;
  if (latest && current()?.unread)
    community(conversation(active) + '/read?through=' + latest, 'PUT').catch(report);
}

function controls() {
  const peer = thread.peer,
    blocked = peer.blocked || peer.blockedMe;
  const hint = by('threadHint');
  hint.textContent = blocked
    ? '当前无法向对方发送消息'
    : !thread.canSend
      ? '对方回复后才能继续发送消息'
      : !peer.mutual && !messages.length
        ? '对方回复前，只能发送一条消息'
        : '';
  hint.hidden = !hint.textContent;
  by('writeMessage').disabled = !thread.canSend || uploadPending;
  by('sendMessage').disabled = !thread.canSend || uploadPending || !by('writeMessage').value.trim();
  by('chatTools').inert = !thread.canSend || uploadPending;
}

async function updateThread(position) {
  if (!active) return;
  const peer = active,
    token = ++loadVersion;
  const data = await community(conversation(peer) + '?size=30');
  if (token !== loadVersion || peer !== active) return;
  const initial = !thread;
  const next = data.messages;
  // 已向上翻过的记录也可能被对方撤回，或被作者修改作品权限。
  const start = !initial && messages.length > 30 ? messages[0].id : position?.first;
  while (start && next.length >= 30 && BigInt(next[0].id) > BigInt(start)) {
    const older = await community(conversation(peer) + '?before=' + next[0].id);
    if (token !== loadVersion || peer !== active) return;
    next.unshift(...older.messages);
    if (older.messages.length < 30) break;
  }
  const changed = initial || JSON.stringify(messages) !== JSON.stringify(next);
  thread = data;
  messages = next;
  by('peerName').textContent = thread.peer.nickName;
  if (initial) buildThread();
  if (changed) paintMessages();
  controls();
  if (position?.threadScroll != null) by('threadMessages').scrollTop = position.threadScroll;
}

function messageMenu(node) {
  const row = node.closest('[data-message]');
  if (!row) return;
  const message = messages.find((m) => m.id === row.dataset.message);
  const options = [];
  if (message.text) options.push(['复制', () => copy(message.text)]);
  if (mine(message.senderId) && Date.now() - timeOf(message.sentAt) <= 120000) {
    options.push([
      '撤回',
      async () => {
        await community(messagePath(message.id) + '/recall', 'PUT');
        await updateThread();
      },
    ]);
  }
  options.push([
    '删除',
    async () => {
      await community(messagePath(message.id), 'DELETE');
      forgetImage(photoPath(message.id));
      await updateThread();
    },
  ]);
  menu(row.querySelector('.message-actions'), options);
}

async function send(payload) {
  const peer = active;
  if (uploadPending || !thread?.canSend) return;
  uploadPending = true;
  controls();
  try {
    const photo = payload instanceof FormData;
    await community(conversation(peer) + (photo ? '/photos' : ''), 'POST', payload);
    if (payload.kind === 'TEXT') {
      drafts.delete(peer);
      if (active === peer && by('writeMessage')) by('writeMessage').value = '';
    }
    if (active !== peer) return;
    await refresh();
    const viewer = by('threadMessages');
    if (active === peer && viewer) viewer.scrollTop = viewer.scrollHeight;
  } finally {
    uploadPending = false;
    if (thread && by('writeMessage')) controls();
  }
}

function buildThread() {
  by('chatPanel').insertAdjacentHTML(
    'beforeend',
    `<div id="threadMessages"></div>
    <div id="threadHint" hidden></div>
    <div id="chatComposer">
      <textarea id="writeMessage" maxlength="2000" aria-label="输入消息" placeholder="发消息…" title="Enter 发送，Shift + Enter 换行"></textarea>
      <div id="chatTools">
        <button title="表情">${icons.emoji}</button>
        <button title="发送本地图片">${I.image}</button>
        <button title="我的资产">${I.folder}</button>
        <button title="分享作品">${icons.share}</button>
      </div>
      <input type="file" accept="image/jpeg,image/png,image/webp" id="chatUpload" hidden>
      <button class="solid" id="sendMessage">发送</button>
    </div>`
  );
  const text = by('writeMessage'),
    toolbar = by('chatTools'),
    upload = by('chatUpload');
  text.value = drafts.get(active) || '';
  text.oninput = () => {
    drafts.set(active, text.value);
    controls();
  };
  text.onkeydown = (e) => {
    if (!e.isComposing && e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      by('sendMessage').click();
    }
  };
  by('sendMessage').onclick = run(() => send({ kind: 'TEXT', text: text.value.trim() }));
  const [emoji, photo, asset, work] = toolbar.querySelectorAll('button');
  emoji.onclick = () => {
    popup(emoji, `<div class="emoji-options">${emotes.map((e) => `<button>${e}</button>`).join('')}</div>`);
    document.querySelectorAll('.emoji-options button').forEach(
      (b) =>
        (b.onclick = run(() => {
          hidePopup();
          if (text.value) {
            text.setRangeText(b.textContent, text.selectionStart, text.selectionEnd, 'end');
            text.focus();
            text.oninput();
          } else return send({ kind: 'EMOJI', text: b.textContent });
        }))
    );
  };
  photo.onclick = () => upload.click();
  upload.onchange = run(() => {
    const file = upload.files[0];
    upload.value = '';
    if (!file) return;
    if (file.size > 10485760) return toast('图片不能超过 10 MB');
    const data = new FormData();
    data.append('file', file);
    return send(data);
  });
  asset.onclick = run(async () => {
    const [selected] = await selectAssets([], 1);
    if (selected) await send({ kind: 'ASSET', assetId: selected.assetId });
  });
  work.onclick = run(async () => {
    const rows = (await allPages('/public/feed?tab=PROFILE&authorId=' + user.id)).filter(
      (p) => p.visibility !== 'SELF'
    );
    const box = layer(
      '分享作品',
      `<div class="asset-options">${
        rows
          .map(
            (p) =>
              `<button data-post="${p.id}"><img data-src="${preview(p.coverId)}" alt="${esc(p.title)}"></button>`
          )
          .join('') || emptyState(I.image, '暂无可分享的作品')
      }</div>`,
      '',
      'asset-select'
    );
    box.querySelectorAll('[data-post]').forEach(
      (b) =>
        (b.onclick = run(async () => {
          await send({ kind: 'POST', postId: b.dataset.post });
          box.close();
        }))
    );
  });
  const viewer = by('threadMessages');
  viewer.oncontextmenu = (e) => {
    if (!e.target.closest('[data-message]')) return;
    e.preventDefault();
    messageMenu(e.target);
  };
  viewer.onclick = run(async (e) => {
    const b = e.target.closest('button');
    if (!b) return;
    const d = b.dataset;
    if (d.edit) {
      text.value = messages.find((m) => m.id === d.edit).text;
      text.oninput();
      text.focus();
    } else if (d.profile) window.app.social.goUser(d.profile);
    else if (d.openPost) await window.app.openWork('p' + d.openPost);
    else if (d.photo)
      layer(
        '查看图片',
        `<img class="chat-zoom" src="${esc(await image(photoPath(d.photo)))}" alt="私信图片">`,
        '',
        'photo-modal'
      );
    else if (b.classList.contains('message-actions')) messageMenu(b);
  });
}

function setPeer(id) {
  hidePopup();
  const root = by('inbox');
  const pane = root.querySelector('.chat-sidebar');
  const changed = Boolean(active) !== Boolean(id);
  const start = pane.getBoundingClientRect().left;
  resetThread(id);
  root.classList.toggle('has-active', Boolean(id));
  by('chatPanel').replaceChildren();
  if (changed && matchMedia('(min-width: 921px) and (prefers-reduced-motion: no-preference)').matches) {
    const offset = start - pane.getBoundingClientRect().left;
    pane.animate([{ transform: 'translateX(' + offset + 'px)' }, { transform: 'none' }], {
      duration: 225,
      easing: 'cubic-bezier(.22,.68,.18,1)',
    });
  }
  route.target = id || undefined;
  route.path = id ? 'messages/' + id : 'messages';
  if (location.hash.slice(1) !== route.path) history.replaceState(null, '', '#' + route.path);
  drawList();
}

function backToList() {
  const peer = active;
  setPeer('');
  by('contacts').scrollTop = listOffset;
  by('contacts').querySelector(`[data-thread="${peer}"]`)?.focus({ preventScroll: true });
}

async function open(id, position) {
  if (active === id) return;
  if (!active) listOffset = position?.listOffset ?? by('contacts').scrollTop;
  setPeer(id);
  if (!position) by('contacts').querySelector('[aria-pressed=true]')?.scrollIntoView({ block: 'nearest' });
  // 加载聊天记录时也可以直接返回，迟到的响应由 loadVersion 丢弃。
  by('chatPanel').innerHTML = `
    <div class="thread-title">
      <button class="circle" id="backToList" title="返回消息列表" aria-label="返回消息列表">${I.back}</button>
      <button id="peerName">${esc(current()?.nickName || '加载中…')}</button>
      <button class="circle" id="chatMenu" aria-label="聊天设置">${I.dots}</button>
    </div>`;
  const back = by('backToList');
  back.onclick = backToList;
  back.focus({ preventScroll: true });
  by('peerName').onclick = () => window.app.social.goUser(id);
  by('chatMenu').onclick = (e) => settings(e.currentTarget, id, true);
  try {
    await updateThread(position);
  } catch (err) {
    if (!back.isConnected) return;
    backToList();
    toast(err.message);
  }
}

async function switchTab(key) {
  if (active) backToList();
  if (tab === key && (tab === 'PRIVATE' || loadedNotices)) return;
  leaveInbox();
  tab = key;
  by('contactQuery').value = '';
  by('contacts').scrollTop = by('noticeList').scrollTop = 0;
  drawList();
  if (tab !== 'PRIVATE') await showNotices();
}

function resetThread(id) {
  active = id;
  messages = [];
  thread = null;
  loadVersion++;
}

export function leaveInbox() {
  resetThread('');
  tab = 'PRIVATE';
  notices = [];
  loadedNotices = 0;
}

export function inboxPosition() {
  const viewer = by('threadMessages');
  const scroll = tab === 'PRIVATE' ? by('contacts').scrollTop : by('noticeList').scrollTop;
  return {
    tab,
    query: by('contactQuery').value,
    scroll,
    pages: loadedNotices,
    listOffset,
    first: messages[0]?.id,
    threadScroll: viewer?.scrollTop,
  };
}

export async function showInbox(id, position) {
  main.innerHTML = `<div id="inbox">
    <div class="chat-sidebar">
      <div class="inbox-top">
        <h1>消息</h1>
        <div class="compact-search">
          ${I.loupe}<input placeholder="搜索联系人" aria-label="搜索联系人" id="contactQuery" autocomplete="off">
          <button id="clearContacts" aria-label="清空搜索" hidden>${I.x}</button>
        </div>
      </div>
      <div id="noticeButtons" role="group" aria-label="消息分类"></div>
      <div id="contacts"></div>
      <div id="noticeList" hidden></div>
    </div>
    <section id="chatPanel" aria-label="私信对话"></section>
  </div>`;
  const root = by('inbox');
  if (!inbox) {
    const data = await community('/inbox');
    inbox ??= data;
  }
  if (!root.isConnected) return;
  const search = by('contactQuery');
  tab = position?.tab || 'PRIVATE';
  search.value = position?.query || '';
  drawList();
  search.oninput = () => {
    listOffset = by('contacts').scrollTop = by('noticeList').scrollTop = 0;
    drawList();
  };
  by('clearContacts').onclick = () => {
    search.value = '';
    search.oninput();
    search.focus();
  };
  by('noticeButtons').onclick = run((e) => {
    const button = e.target.closest('[data-thread]');
    if (button) return switchTab(button.dataset.thread);
  });
  by('contacts').onclick = (e) => {
    const target = e.target.closest('[data-thread],[data-options]');
    if (target?.dataset.thread) open(target.dataset.thread);
    if (target?.dataset.options) settings(target, target.dataset.options, false);
  };
  by('contacts').oncontextmenu = (e) => {
    const row = e.target.closest('[data-chat]');
    if (!row) return;
    e.preventDefault();
    settings(row, row.dataset.chat, false);
  };
  root.onkeydown = (e) => {
    if (e.key !== 'Escape' || e.isComposing || !by('popup').hidden) return;
    if (e.target === search && search.value) by('clearContacts').click();
    else if (active) backToList();
  };
  if (tab !== 'PRIVATE') {
    await showNotices(false, position);
  } else {
    by('contacts').scrollTop = position?.scroll || 0;
    if (id) await open(String(id), position);
  }
}

export async function share(post, position) {
  const link = location.origin + location.pathname + '#post/' + post.id;
  const box = layer(
    '分享作品',
    `<button class="choice-row" id="copyLink">${I.copy}<span>复制作品链接</span></button>
    <label class="compact-search">${I.loupe}<input placeholder="搜索昵称或造相号"></label>
    <div class="person-list"></div>`,
    '',
    'share-post'
  );
  box.querySelector('#copyLink').onclick = run(async () => {
    box.close();
    await copy(link);
  });
  const list = box.querySelector('.person-list');
  const input = box.querySelector('input');
  let seq = 0;
  async function contacts() {
    const id = ++seq;
    const term = input.value.trim();
    let people;
    if (term) people = await community('/public/users?keyword=' + encodeURIComponent(term));
    else if (user.id) {
      const [recent, friends] = await Promise.all([
        community('/inbox'),
        allPages('/users/' + user.id + '/people?kind=FRIENDS'),
      ]);
      const mapped = new Map(recent.conversations.map((c) => [c.peerId, { ...c, id: c.peerId }]));
      friends.forEach((p) => mapped.set(p.id, p));
      people = [...mapped.values()];
    } else people = [];
    if (id !== seq || !box.open) return;
    list.innerHTML =
      people
        .filter((p) => !mine(p.id))
        .map((p) => personRow(p, '', `<button class="follow-author" data-share="${p.id}">发送</button>`))
        .join('') ||
      (user.id
        ? emptyState(I.people, '搜索用户，分享给朋友')
        : '<button data-act="login" class="line">登录后分享给朋友</button>');
    bindPeople(list, people);
    list.querySelectorAll('[data-share]').forEach(
      (b) =>
        (b.onclick = run(async () => {
          if (!window.app.requireUser()) return;
          await community(conversation(b.dataset.share), 'POST', { kind: 'POST', postId: post.id });
          b.textContent = '已发送';
          b.disabled = true;
        }))
    );
  }
  input.oninput = run(contacts);
  input.value = position?.query || '';
  await contacts();
  if (position) list.scrollTop = position.scroll;
}
