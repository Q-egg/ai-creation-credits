import { I, esc } from '../ui.js';
import { user, safeImage, reaction, events, workFor } from '../store.js';
import { avatar, preview, community, shortDate, icons, loadPictures, run } from './common.js';

const isPost = (p) => !!p.authorId;
const key = (p) => (isPost(p) ? 'p' + p.id : p.key);

export async function interact(post, kind) {
  if (!window.app.requireUser()) return;
  const active = !(kind === 'LIKE' ? post.liked : kind === 'SAVE' ? post.saved : false);
  const fresh = await community(`/posts/${post.id}/reactions?kind=${kind}&active=${active}`, 'PUT');
  Object.assign(post, fresh);
  events.dispatchEvent(new CustomEvent('post-reaction', { detail: { post, kind } }));
  return fresh;
}

export function syncCards(root, post) {
  root.querySelectorAll(`[data-work="${key(post)}"]`).forEach((node) => {
    const like = node.querySelector('.tile-like');
    if (like) {
      like.setAttribute('aria-pressed', String(post.liked));
      like.setAttribute('aria-label', post.liked ? '取消点赞' : '点赞');
      like.querySelector('span').textContent = post.likeCount;
    }
    node.querySelector('.saved-pip')?.toggleAttribute('hidden', !post.saved);
  });
}

function card(row) {
  const external = !isPost(row);
  const src = external ? 'src="' + esc(safeImage(row.key)) + '"' : 'data-src="' + preview(row.coverId) + '"';
  const isPrivate = external && !workFor(row.key);
  const locked = row.visibility === 'SELF' || isPrivate;
  const status =
    (locked ? I.lock : '') + (row.pinned ? '置顶' : isPrivate ? '私人图片' : locked ? '仅自己可见' : '');
  const profile = row.nickName || user.nick;
  const active = external ? user.reactions.get(row.key) : row;
  return `<article class="work-tile" data-work="${esc(key(row))}">
    <button class="tile-cover" aria-label="${esc(row.title)}">
      <img ${src} alt="${esc(row.title)}">
      ${status ? '<small class="tile-status">' + status + '</small>' : ''}
      ${row.imageCount > 1 ? '<span class="tile-many" aria-label="多图">' + icons.stack + '</span>' : ''}
      <span class="saved-pip" ${active?.saved || user.favorites.has(row.key) ? '' : 'hidden'}>${I.star}</span>
    </button>
    <button class="tile-title">${esc(row.title)}</button>
    <div class="tile-byline">
      <button class="tile-who" ${external ? 'disabled' : ''}>
        <img alt="" src="${avatar(row.icon)}">
        <span>${esc(profile)}<small>${esc(row.date || shortDate(row.publishedAt) || '造相')}</small></span>
      </button>
      ${active ? `<button class="tile-like" aria-label="${active.liked ? '取消点赞' : '点赞'}" aria-pressed="${!!active.liked}">${I.blankheart}<span>${active.likeCount}</span></button>` : ''}
    </div>
  </article>`;
}

// 按每列的实际宽度与封面比例依次放入最短列。卡片的逻辑顺序与翻页顺序保持一致。
export function wall(root, rows, first = null) {
  root.className = 'photo-wall';
  const width = root.getBoundingClientRect().width;
  const count = width >= 1160 ? 5 : width >= 850 ? 4 : width >= 610 ? 3 : 2;
  const heights = Array(count).fill(0);
  const cols = Array(count).fill('');
  const dx = width / count;
  if (first) {
    cols[0] += first.markup;
    heights[0] = dx * 1.14 + 78;
  }
  rows.forEach((row) => {
    const index = heights.indexOf(Math.min(...heights));
    const [w, h] = (row.ratio || '3:4').split(':').map(Number);
    const ratio = Math.max(0.69, Math.min(1.5, row.aspect || h / w || 1.25));
    cols[index] += `<div style="--aspect: ${ratio}">${card(row)}</div>`;
    heights[index] += ratio * dx + 90;
  });
  root.innerHTML = cols.map((s) => `<div class="wall-column">${s}</div>`).join('');
  const items = new Map(rows.map((row) => [key(row), row]));
  root.onclick = run(async (e) => {
    const el = e.target.closest('[data-work]');
    if (!el) return;
    const row = items.get(el.dataset.work);
    if (e.target.closest('.tile-like')) {
      if (!window.app.requireUser()) return;
      if (el.dataset.busy) return;
      el.dataset.busy = 'true';
      try {
        if (isPost(row)) {
          row.liked = el.querySelector('.tile-like').getAttribute('aria-pressed') === 'true';
          await interact(row, 'LIKE');
        } else await reaction(row.key, 'LIKE', !user.reactions.get(row.key)?.liked);
      } finally {
        delete el.dataset.busy;
      }
    } else if (e.target.closest('.tile-who')) {
      window.app.social.goUser(row.authorId);
    } else if (!isPost(row) && !workFor(row.key)) {
      window.app.openAsset(row.key);
    } else {
      await window.app.openWork(
        el.dataset.work,
        [...items.keys()].filter((k) => k.startsWith('p') || workFor(k))
      );
    }
  });
  if (first) root.querySelector('.draft-entry').onclick = first.open;
  loadPictures(root);
}

export function templateCard(item, reactedAt) {
  const home = item.style.home || {};
  return {
    key: item.key,
    title: item.title,
    nickName: home.author || '造相',
    icon: home.avatar || '/imgs/redesign/snow-lake.webp',
    date: home.date,
    aspect: home.height ? home.height / 292 : 1,
    reactedAt,
  };
}
