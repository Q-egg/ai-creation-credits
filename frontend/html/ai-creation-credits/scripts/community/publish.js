import { user } from '../store.js';
import { I, esc, toast, navigate, draw, route } from '../ui.js';
import {
  community,
  allPages,
  confirmAction,
  emptyState,
  icons,
  layer,
  loadPictures,
  mine,
  preview,
  run,
} from './common.js';
import { publish, reorderable } from './composer.js';
import { share } from './inbox.js';

export { publish, draftBox } from './composer.js';

const ownPosts = (tab) => allPages('/public/feed?tab=' + tab + '&authorId=' + user.id);
function changed() {
  if (route.view === 'profile') draw();
  window.app.reloadFeed();
}

async function stats(post) {
  const data = await community('/posts/' + post.id + '/stats');
  const items = [
    ['浏览量', data.views],
    ['点赞', data.likeCount],
    ['收藏', data.saveCount],
    ['同款次数', data.remixCount],
    ['同款人数', data.remixUsers],
  ];
  const max = Math.max(1, ...data.images.map((i) => i.remixCount));
  layer(
    '作品数据',
    `<h3>${esc(post.title)}</h3><div class="post-numbers">
    ${items.map(([name, n]) => `<div><small>${name}</small><b>${n.toLocaleString()}</b></div>`).join('')}
    </div><h4>各图片生成同款次数</h4>
    <div class="picture-stats">${data.images
      .map(
        (img, i) => `<div>
      <img alt="第 ${i + 1} 张" data-src="${preview(img.id)}"><div><i style="width:${(100 * img.remixCount) / max}%"></i></div>
      <b>${img.remixCount}</b></div>`
      )
      .join('')}</div>`,
    '',
    'analytics'
  );
}

export async function showRelated(assetIds) {
  const lists = await Promise.all(assetIds.map((id) => community('/assets/' + id + '/posts')));
  const links = new Map(lists.flat().map((p) => [p.id, p.title]));
  if (!links.size) return false;
  const box = layer(
    '暂时无法删除',
    `<p class="dialog-note">图片已用于以下作品。请先取消所有关联发布，再删除原始图片。</p>
    <div class="related-list">${[...links.entries()].map(([id, title]) => `<button class="choice-row" data-id="${id}"><span>${esc(title)}</span>${I.forward}</button>`).join('')}</div>`
  );
  box.querySelectorAll('[data-id]').forEach(
    (b) =>
      (b.onclick = () => {
        box.close();
        window.app.openWork('p' + b.dataset.id);
      })
  );
  return true;
}

function pinLimitDialog(limit) {
  const premium = limit < 100;
  const box = layer(
    '置顶数量已达上限',
    `<p>当前最多可置顶 ${limit} 篇作品。${premium ? '升级会员可获得更多置顶额度。' : ''}</p>`,
    `<button class="pill">管理置顶</button>${premium ? '<button class="solid">升级会员</button>' : ''}`
  );
  box.querySelector('.pill').onclick = run(() => {
    box.close();
    return managePins();
  });
  if (premium)
    box.querySelector('.solid').onclick = () => {
      box.close();
      navigate('wallet', 1);
    };
}

export async function managePins() {
  const [me, posts, pins] = await Promise.all([
    community('/public/users/' + user.id),
    ownPosts('PROFILE'),
    ownPosts('PINS'),
  ]);
  const limit = me.pinLimit;
  const box = layer(
    '管理置顶',
    `<div class="pin-overview"><span></span><button class="line" id="pinAdd">${I.add}添加置顶</button></div>
    <div class="pin-list"></div>`,
    `<button id="clearSelected" class="plain" hidden>取消所选置顶</button><button class="solid">完成</button>`,
    'pin-box'
  );
  const selected = new Set();
  const list = box.querySelector('.pin-list'),
    cancel = box.querySelector('#clearSelected');
  function update() {
    cancel.hidden = !selected.size;
    cancel.textContent = `取消所选置顶 (${selected.size})`;
  }
  function paint() {
    update();
    box.querySelector('.pin-overview span').textContent =
      `已置顶 ${Math.min(pins.length, limit)} / ${limit} 篇` +
      (pins.length > limit ? '，另有 ' + (pins.length - limit) + ' 篇暂停' : '');
    list.innerHTML =
      pins
        .map(
          (p, i) => `<div class="pin-item" data-sort="${i}" draggable="true">
      <input type="checkbox" aria-label="选择${esc(p.title)}" ${selected.has(p.id) ? 'checked' : ''}>
      ${icons.drag}<img data-src="${preview(p.coverId)}" alt="" draggable="false">
      <span>${esc(p.title)}${i >= limit ? '<small>已暂停</small>' : ''}</span>
      <button data-up aria-label="上移" class="circle" ${i ? '' : 'disabled'}>${I.up}</button>
      <button data-down aria-label="下移" class="circle" ${i < pins.length - 1 ? '' : 'disabled'}>${I.down}</button>
      <button class="plain" data-unpin>取消置顶</button>
    </div>`
        )
        .join('') || emptyState(icons.pin, '还没有置顶的作品');
    loadPictures(list);
  }
  function move(source, to) {
    pins.splice(to, 0, pins.splice(source, 1)[0]);
    paint();
  }
  reorderable(list, pins, move);
  list.onchange = (e) => {
    const id = pins[+e.target.closest('[data-sort]').dataset.sort].id;
    if (e.target.checked) selected.add(id);
    else selected.delete(id);
    update();
  };
  list.onclick = (e) => {
    const b = e.target.closest('button');
    if (!b) return;
    const index = +b.closest('[data-sort]').dataset.sort;
    if (b.hasAttribute('data-unpin')) {
      selected.delete(pins[index].id);
      pins.splice(index, 1);
      paint();
    } else move(index, index + (b.hasAttribute('data-up') ? -1 : 1));
  };
  cancel.onclick = () => {
    for (let i = pins.length - 1; i >= 0; i--) if (selected.has(pins[i].id)) pins.splice(i, 1);
    selected.clear();
    paint();
  };
  box.querySelector('#pinAdd').onclick = () => {
    if (pins.length >= limit) return toast('已达上限，请先取消部分置顶');
    const choices = posts.filter((p) => !pins.some((x) => x.id === p.id));
    const picker = layer(
      '选择作品',
      `<div class="asset-options">${
        choices
          .map(
            (p, i) => `
      <button data-choice="${i}" aria-label="${esc(p.title)}"><img data-src="${preview(p.coverId)}" alt="${esc(p.title)}"></button>`
          )
          .join('') || emptyState(I.image, '暂无其他作品')
      }</div>`,
      '',
      'asset-select'
    );
    picker.querySelectorAll('[data-choice]').forEach(
      (b) =>
        (b.onclick = () => {
          pins.unshift(choices[+b.dataset.choice]);
          picker.close();
          paint();
        })
    );
  };
  box.querySelector('.solid').onclick = run(async () => {
    await community(
      '/pins',
      'PUT',
      pins.map((p) => p.id)
    );
    box.close();
    changed();
    toast('置顶顺序已保存');
  });
  paint();
}

export async function postAction(name, post) {
  if (name === 'share') {
    await share(post);
    return false;
  }
  if (!window.app.requireUser()) return false;
  if (name === 'dismiss') {
    await window.app.social.interact(post, 'DISMISS');
    toast('将减少类似作品推荐');
    return true;
  }
  if (!mine(post.authorId)) return false;
  if (name === 'stats') {
    await stats(post);
    return false;
  }
  if (name === 'edit' || name === 'visibility') {
    publish([], null, post, name === 'visibility');
    return true;
  }
  if (name === 'pin') {
    const pins = await ownPosts('PINS');
    const ids = pins.map((p) => p.id);
    const wasPinned = ids.includes(post.id);
    const { pinLimit } = await community('/public/users/' + user.id);
    if (!wasPinned && ids.length >= pinLimit) {
      pinLimitDialog(pinLimit);
      return true;
    }
    await community('/pins', 'PUT', wasPinned ? ids.filter((id) => id !== post.id) : [post.id, ...ids]);
    changed();
    toast(wasPinned ? '已取消置顶' : '已置顶');
    return true;
  }
  if (
    name === 'delete' &&
    (await confirmAction(
      '确认删除该作品？',
      '删除',
      '删除后其他用户将无法查看该作品，我的资产中的原始图片将保留。'
    ))
  ) {
    await community('/posts/' + post.id, 'DELETE');
    changed();
    toast('作品已删除');
    return true;
  }
  return false;
}
