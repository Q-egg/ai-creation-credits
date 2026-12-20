import { api, publicImage, user } from '../store.js';
import { image, list } from '../api.js';
import { esc, I, toast, report } from '../ui.js';

export const community = (path, method, data) => api('/community' + path, method, data);
export const mine = (id) => !!user.id && String(id) === user.id;
export const personId = (person) => person.authorId || person.userId || person.peerId || person.id;
export const avatar = (url) => esc(publicImage(url) || '/imgs/spring/alpine-dawn.webp');
export const preview = (id, thumb = true) =>
  `/api/community/public/images/${id}${thumb ? '?thumb=true' : ''}`;
export const timeOf = (iso) => new Date(iso && !iso.endsWith('Z') ? iso + 'Z' : iso);
export const shortDate = (iso) =>
  iso
    ? timeOf(iso)
        .toLocaleDateString('zh-CN', {
          timeZone: 'Asia/Shanghai',
          month: '2-digit',
          day: '2-digit',
        })
        .replace('/', '-')
    : '';

export const icons = {
  pin: '<path d="m15 3 6 6-3 1-4 5-.5 4-9-9L9 9l5-4zM3 21l6.2-6.2"/>',
  stack: '<rect x="3" y="7" width="14" height="14" rx="3"/><path d="M7 3h10a4 4 0 0 1 4 4v10"/>',
  share: '<path d="M13 3l9 8-9 8v-5c-4.9 0-8.4 1.7-11 6 0-7 3-12 11-12z"/>',
  chat: '<path d="M21 11.5a9 8.5 0 0 1-9.4 8.5 10 10 0 0 1-4.1-.9L3 20.5l1.3-4.2A8 8 0 0 1 3 11.5a9 8.5 0 0 1 18 0Z"/><path d="M8 12h.1m3.8 0h.1m3.8 0h.1" stroke-width="2.5"/>',
  emoji: '<circle cx="12" cy="12" r="9.5"/><path d="M8.2 14.2a4.3 4.3 0 0 0 7.6 0M9 9h.1m5.8 0h.1"/>',
  mute: '<path d="M9 4a6 6 0 0 1 9 5v3l1 2M5 6c-1 4 1 6-2 10h12M10 20h4M2 2l20 20"/>',
  stop: '<circle cx="12" cy="12" r="9.5"/><path d="m5 5 14 14"/>',
  chart: '<path d="M4 20V10m8 10V4m8 16v-7" stroke-width="3"/>',
  drag: '<path d="M9 5h.1M15 5h.1M9 12h.1M15 12h.1M9 19h.1M15 19h.1" stroke-width="3"/>',
};
for (const key of Object.keys(icons)) {
  icons[key] =
    `<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${icons[key]}</svg>`;
}

export function run(task) {
  return async (event) => {
    const node = event?.currentTarget;
    if (node?.dataset?.busy) return;
    if (node?.matches?.('button')) node.dataset.busy = 'true';
    try {
      await task(event);
    } catch (err) {
      report(err);
    } finally {
      if (node?.dataset) delete node.dataset.busy;
    }
  };
}

// 作品缩略图、详情和聊天图片都需要带当前会话，不能将令牌拼到图片地址。
export function loadPictures(root) {
  const win = (root.ownerDocument || root).defaultView;
  const lazy = new win.IntersectionObserver(
    (entries) => {
      for (const item of entries) {
        if (!item.isIntersecting) continue;
        const node = item.target;
        lazy.unobserve(node);
        image(node.dataset.src)
          .then((url) => {
            if (node.isConnected) node.src = url;
          })
          .catch(() => node.classList.add('unavailable'));
      }
    },
    { rootMargin: '360px' }
  );
  root.querySelectorAll('img[data-src]:not([src])').forEach((img) => lazy.observe(img));
}

export function layer(title, body, actions = '', style = '') {
  const el = document.createElement('dialog');
  el.className = 'community-layer ' + style;
  el.setAttribute('aria-label', title);
  el.innerHTML = `<div class="dialog-body">
    <div class="dialog-head"><h2>${esc(title)}</h2><button class="circle" aria-label="关闭" data-dismiss>${I.x}</button></div>
    ${body}
    ${actions ? '<div class="dialog-actions">' + actions + '</div>' : ''}
    </div>`;
  document.body.append(el);
  el.onclose = () => el.remove();
  el.onclick = (e) => {
    if (e.target.closest('[data-dismiss]')) el.close();
    if (e.target !== el) return;
    const r = el.getBoundingClientRect();
    if (e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom) el.close();
  };
  el.showModal();
  loadPictures(el);
  return el;
}

export function confirmAction(title, yes, note = '') {
  return new Promise((resolve) => {
    const popup = layer(
      title,
      note ? `<p>${esc(note)}</p>` : '',
      `<button class="pill" data-dismiss autofocus>取消</button><button class="solid">${esc(yes)}</button>`,
      'ask-action'
    );
    popup.querySelector('.solid').onclick = () => popup.close('yes');
    popup.addEventListener('close', () => resolve(popup.returnValue === 'yes'));
  });
}

export async function copy(value) {
  try {
    await navigator.clipboard.writeText(value);
    toast('已复制');
  } catch {
    const popup = layer('复制内容', `<input class="form-input" value="${esc(value)}" readonly>`);
    popup.querySelector('input').select();
  }
}

export function peoplePath(target, kind) {
  return `/users/${target}/people?kind=${kind}`;
}

export const allPages = (path) => list('/community' + path);

export function followLabel({ following, followsMe }) {
  return following ? (followsMe ? '互相关注' : '已关注') : followsMe ? '回关' : '关注';
}

export function followButton(person) {
  const id = personId(person);
  if (!id || mine(id) || person.blocked || person.blockedMe) return '';
  return `<button type="button" class="follow-author" data-follow="${id}" aria-pressed="${!!person.following}">${followLabel(person)}</button>`;
}

export async function follow(person) {
  if (!window.app.requireUser()) return;
  if (person.following && !(await confirmAction('不再关注该作者？', '不再关注'))) return;
  const id = personId(person);
  const updated = await community(`/users/${id}/follow?active=${!person.following}`, 'PUT');
  person.following = updated.following;
  person.followsMe = updated.followsMe;
  for (const root of [
    document,
    ...Array.from(document.querySelectorAll('iframe'), (f) => f.contentDocument),
  ]) {
    for (const node of root?.querySelectorAll(`[data-follow="${id}"]`) || []) {
      node.textContent = followLabel(updated);
      node.setAttribute('aria-pressed', String(updated.following));
    }
  }
  document.dispatchEvent(new CustomEvent('relationship', { detail: updated }));
  return updated;
}

export function personRow(p, sub = '', end = followButton(p)) {
  return `<div class="person-row">
    <button class="person-info" data-person="${personId(p)}">
      <img src="${avatar(p.icon)}" alt="">
      <span><strong>${esc(p.nickName || '造相用户')}</strong>
        <small>${esc(sub || '造相号 ' + p.publicNo)}</small></span>
    </button>${end}
  </div>`;
}

export function bindPeople(root, people) {
  root.querySelectorAll('[data-person]').forEach(
    (b) => (b.onclick = () => window.app.social.goUser(b.dataset.person))
  );
  root.querySelectorAll('[data-follow]').forEach(
    (b) =>
      (b.onclick = run(() => {
        const person = people.find((p) => String(personId(p)) === b.dataset.follow);
        person.following = b.getAttribute('aria-pressed') === 'true';
        return follow(person);
      }))
  );
}

export function emptyState(icon, title, text = '', action = '') {
  return `<div class="feed-empty">${icon}<strong>${esc(title)}</strong>${text ? '<p>' + esc(text) + '</p>' : ''}${action}</div>`;
}
