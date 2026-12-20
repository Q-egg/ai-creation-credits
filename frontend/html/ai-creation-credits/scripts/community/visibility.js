import { user } from '../store.js';
import { esc, I } from '../ui.js';
import { allPages, avatar, community, emptyState, layer, peoplePath, run } from './common.js';

export const names = { SAVE: '收藏', LIKE: '点赞', FOLLOWING: '关注列表', FANS: '粉丝列表' };
export const visibilityNames = {
  PUBLIC: '公开可见',
  FRIENDS: '仅共同好友可见',
  SELF: '仅自己可见',
  EXCEPT: '自定义不可见',
};

function editableList(popup, people, excluded) {
  const picked = new Set(excluded);
  const search = popup.querySelector('input');
  const list = popup.querySelector('.person-list');
  const tabs = popup.querySelector('.choice-tabs');
  const confirm = popup.querySelector('.solid');
  let filter = 'FANS';
  function refresh() {
    tabs.innerHTML = [
      ['FANS', '粉丝'],
      ['FRIENDS', '互相关注'],
      ['SELECTED', '已选择'],
    ]
      .map(([key, text]) => `<button data-filter="${key}" aria-pressed="${filter === key}">${text}</button>`)
      .join('');
    const word = search.value.trim().toLowerCase();
    const filtered = people.filter(
      (p) =>
        (filter === 'SELECTED' ? picked.has(p.id) : filter === 'FRIENDS' ? p.mutual : p.followsMe) &&
        [p.nickName, p.publicNo].some((text) => String(text).toLowerCase().includes(word))
    );
    list.innerHTML =
      filtered
        .map(
          (p) => `<label class="candidate">
      <img src="${avatar(p.icon)}" alt=""><span>${esc(p.nickName)}</span>
      <input type="checkbox" value="${p.id}" ${picked.has(p.id) ? 'checked' : ''}></label>`
        )
        .join('') || emptyState(I.people, '没有符合条件的用户');
    confirm.textContent = '确定' + (picked.size ? ' (' + picked.size + ')' : '');
  }
  tabs.onclick = (e) => {
    if (e.target.dataset.filter) {
      filter = e.target.dataset.filter;
      refresh();
    }
  };
  list.onchange = (e) => {
    if (e.target.checked) picked.add(Number(e.target.value));
    else picked.delete(Number(e.target.value));
    refresh();
  };
  search.oninput = refresh;
  refresh();
  return picked;
}

async function exclusions(current, kind) {
  const people = await allPages(peoplePath(user.id, 'FANS'));
  const known = new Set(people.map((p) => p.id));
  if (current.some((id) => !known.has(id))) {
    const others = kind
      ? await community('/privacy/' + kind + '/excluded')
      : await Promise.all(
          current
            .filter((id) => !known.has(id))
            .map((id) => community('/public/users/' + id).catch(() => ({ id, nickName: '已选用户 ' + id })))
        );
    people.push(...others.filter((p) => !known.has(p.id)));
  }
  const box = layer(
    '选择不可见的用户',
    `<label class="compact-search">${I.loupe}<input placeholder="搜索昵称或造相号"></label>
    <div class="choice-tabs"></div><div class="person-list"></div>`,
    '<button class="pill" data-dismiss>取消</button><button class="solid">确定</button>',
    'exclusions'
  );
  const picked = editableList(box, people, current);
  box.querySelector('.solid').onclick = () => box.close('ok');
  return new Promise((resolve) =>
    box.addEventListener('close', () => resolve(box.returnValue === 'ok' ? [...picked] : null))
  );
}

export function chooseVisibility(rule, kind = '') {
  const current = rule.visibility || 'PUBLIC';
  const box = layer(
    kind ? '谁可以查看我的' + names[kind] : '谁可以看',
    Object.entries(visibilityNames)
      .map(
        ([
          value,
          title,
        ]) => `<button class="choice-row" data-scope="${value}" aria-pressed="${value === current}">
      <span>${title}${value === 'EXCEPT' && rule.excluded?.length ? ' (' + rule.excluded.length + ')' : ''}</span>
      ${value === 'EXCEPT' ? I.forward : value === current ? I.check : ''}</button>`
      )
      .join('')
  );
  return new Promise((resolve) => {
    box.addEventListener('close', () => resolve(null));
    for (const option of box.querySelectorAll('[data-scope]')) {
      option.onclick = run(async () => {
        const visibility = option.dataset.scope;
        const excluded = visibility === 'EXCEPT' ? await exclusions(rule.excluded || [], kind) : [];
        if (!excluded) return;
        resolve({ visibility, excluded });
        box.close();
      });
    }
  });
}
