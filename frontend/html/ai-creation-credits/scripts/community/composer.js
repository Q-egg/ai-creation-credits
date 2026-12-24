import { library, cats, safeImage, showOriginal } from '../store.js';
import { esc, I, toast, draw, route } from '../ui.js';
import { community, layer, run, confirmAction, emptyState, shortDate } from './common.js';
import { chooseVisibility, visibilityNames } from './visibility.js';

function photoFor(id) {
  return library.find((a) => a.assetId === String(id));
}
function item(asset) {
  return { assetId: asset.assetId, prompt: asset.prompt || '' };
}

// 选取接口只接受本人的成品。公开收藏以及已删除的资产不会出现在可选列表里。
export function selectAssets(selected = [], maximum = 10) {
  const chosen = new Set(selected);
  return new Promise((resolve) => {
    const box = layer(
      '从我的资产选择',
      `<label class="compact-search">${I.loupe}<input placeholder="搜索作品或提示词"></label><div class="asset-options"></div>`,
      '<button class="pill" data-dismiss>取消</button><button class="solid">确定</button>',
      'asset-select'
    );
    const list = box.querySelector('.asset-options'),
      save = box.querySelector('.solid');
    const search = box.querySelector('input');
    function paint() {
      const word = search.value.trim().toLowerCase();
      const available = library.filter(
        (a) =>
          !selected.includes(a.assetId) &&
          [a.prompt, a.title, a.category].join(' ').toLowerCase().includes(word)
      );
      list.innerHTML =
        available
          .map((a) => {
            const number = [...chosen].indexOf(a.assetId) + 1;
            return `<button data-pick="${a.assetId}" aria-label="${esc(a.title)}" aria-pressed="${number > 0}">
          <img loading="lazy" src="${esc(safeImage(a.key))}" alt=""><span>${number || ''}</span></button>`;
          })
          .join('') || emptyState(I.image, '没有可选择的图片');
      save.disabled = chosen.size === selected.length;
      save.textContent = `确定 (${chosen.size} / ${maximum})`;
    }
    search.oninput = paint;
    list.onclick = (e) => {
      const id = e.target.closest('[data-pick]')?.dataset.pick;
      if (!id) return;
      if (chosen.has(id)) chosen.delete(id);
      else if (chosen.size < maximum) chosen.add(id);
      else if (maximum === 1) {
        chosen.clear();
        chosen.add(id);
      } else return toast('最多选择 ' + maximum + ' 张');
      paint();
    };
    paint();
    save.onclick = () => {
      resolve([...chosen].slice(selected.length).map(photoFor));
      box.close();
    };
    box.addEventListener('close', () => resolve([]));
  });
}

export function reorderable(row, values, move) {
  let dragged;
  row.ondragstart = (e) => {
    const source = e.target.closest('[data-sort]');
    if (!source) return;
    dragged = +source.dataset.sort;
    e.dataTransfer.effectAllowed = 'move';
    e.dataTransfer.setData('text/plain', String(dragged));
    source.classList.add('moving');
  };
  row.ondragover = (e) => {
    if (dragged == null) return;
    e.preventDefault();
    const over = e.target.closest('[data-sort]');
    row.querySelector('.over')?.classList.remove('over');
    if (over) over.classList.add('over');
  };
  row.ondrop = (e) => {
    e.preventDefault();
    const target = e.target.closest('[data-sort]');
    if (target && dragged != null) {
      const to = +target.dataset.sort;
      if (to !== dragged && to < values.length) move(dragged, to);
    }
    dragged = null;
  };
  row.ondragend = () => {
    dragged = null;
    row.querySelectorAll('.moving,.over').forEach((node) => node.classList.remove('moving', 'over'));
  };
}

const toggles = [
  ['showPrompt', '公开提示词', '允许查看、复制每张图的发布提示词'],
  ['allowRemix', '允许生成同款', '使用公开的提示词和当前图片创作'],
  ['allowDownload', '允许下载原图', '关闭后仅展示压缩预览图'],
];

export function publish(keys, draft, post, openPrivacy = false) {
  if (!window.app.requireUser()) return;
  if (document.querySelector('.publisher[open]')) return;
  const form = draft
    ? structuredClone(draft)
    : post
      ? {
          title: post.title,
          body: post.body,
          topics: post.topics,
          category: post.category,
          visibility: post.visibility,
          showPrompt: post.showPrompt,
          allowRemix: post.allowRemix,
          allowDownload: post.allowDownload,
          excluded: post.excluded || [],
          images: post.images.map(({ assetId, prompt }) => ({ assetId, prompt })),
        }
      : {
          title: '',
          body: '',
          topics: '',
          category: '',
          visibility: 'PUBLIC',
          excluded: [],
          showPrompt: true,
          allowRemix: true,
          allowDownload: false,
          images: keys
            .map((key) => library.find((a) => a.key === key))
            .filter(Boolean)
            .map(item),
        };
  if (!draft && !post && !form.images.length) return toast('请先选择本人生成的图片');
  if (form.images.length > 10) return toast('一篇作品最多发布 10 张图片');
  const dialog = layer(
    post ? '编辑作品' : '发布作品',
    `
    <div class="compose-layout">
      <div class="compose-photos">
        <div class="compose-preview"></div>
        <div class="compose-strip"></div>
        <div class="compose-info"><span id="countPictures"></span><button id="makeCover">设为封面</button></div>
      </div>
      <div class="compose-fields">
        <div class="field-box title-field"><input id="postTitle" placeholder="添加标题" maxlength="20" value="${esc(form.title)}"><small></small></div>
        <div class="field-box"><textarea id="postBody" placeholder="分享你的创作灵感…" maxlength="1000">${esc(form.body)}</textarea><small></small></div>
        <label class="topic-field"><b>#</b><input id="postTopics" placeholder="添加话题，空格分隔" maxlength="400" value="${esc(form.topics)}"></label>
        <label class="choice-row"><span>作品分类</span><select id="postCategory" aria-label="作品分类">
          <option value="">请选择</option>${cats.map((c) => `<option ${form.category === c ? 'selected' : ''}>${c}</option>`).join('')}</select></label>
        <div class="post-prompt">
          <label for="postPrompt">发布提示词</label><small></small>
          <textarea id="postPrompt" maxlength="500" placeholder="为当前图片填写发布提示词"></textarea>
          <div id="sourceParams"></div>
        </div>
        ${toggles
          .map(
            ([key, title, description]) => `<label class="choice-row">
          <span>${title}<small>${description}</small></span>
          <input type="checkbox" role="switch" id="${key}" ${form[key] ? 'checked' : ''}></label>`
          )
          .join('')}
        <button class="choice-row" id="postScope"><span>谁可以看</span><small></small>${I.forward}</button>
      </div>
    </div>`,
    `<span class="save-state" role="status"></span>${post ? '' : '<button id="saveDraft" class="pill">存草稿</button>'}
     <button id="publishNow" class="solid">${post ? '保存修改' : '确认发布'}</button>`,
    'publisher'
  );

  const find = (s) => dialog.querySelector(s);
  let index = 0,
    change = 0,
    saved = 0,
    queued = Promise.resolve(),
    timer,
    finished = false;
  const state = find('.save-state'),
    submit = find('#publishNow'),
    prompt = find('#postPrompt');
  function save() {
    clearTimeout(timer);
    queued = queued
      .catch(() => {})
      .then(async () => {
        if (finished || post || (saved === change && form.draftId)) return;
        const version = change;
        state.textContent = '保存中…';
        const row = await community('/drafts', 'PUT', form);
        form.draftId = row.id;
        form.revision = row.revision;
        saved = version;
        state.textContent = saved === change ? '草稿已保存' : '正在编辑';
      });
    return queued;
  }
  function modified() {
    change++;
    if (post || finished) return;
    state.textContent = '正在编辑';
    clearTimeout(timer);
    timer = setTimeout(
      () =>
        save().catch((err) => {
          state.textContent = err.message;
        }),
      950
    );
  }
  function availability() {
    find('#allowRemix').disabled = !form.showPrompt;
    if (!form.showPrompt) form.allowRemix = find('#allowRemix').checked = false;
    find('.post-prompt').hidden = !form.showPrompt;
    find('#postScope small').textContent =
      visibilityNames[form.visibility] +
      (form.visibility === 'EXCEPT' ? ' · ' + form.excluded.length + ' 人' : '');
  }
  function render() {
    index = Math.max(0, Math.min(index, form.images.length - 1));
    const current = form.images[index],
      asset = current && photoFor(current.assetId);
    const invalid = form.images.some((img) => !photoFor(img.assetId));
    const strip = find('.compose-strip');
    find('.compose-preview').innerHTML =
      (asset
        ? `<img src="${esc(safeImage(asset.key))}" alt="当前图片">`
        : emptyState(
            I.image,
            current ? '图片已失效' : '请添加图片',
            current ? '移除后可重新选择' : '从我的资产选择作品'
          )) + (form.images.length > 1 ? `<span>${index + 1} / ${form.images.length}</span>` : '');
    if (asset) showOriginal(find('.compose-preview img'), asset.key);
    strip.innerHTML =
      form.images
        .map(({ assetId }, i) => {
          const row = photoFor(assetId);
          return `<div class="compose-thumb" data-sort="${i}" draggable="true">
        <button data-page="${i}" aria-pressed="${index === i}" aria-label="编辑第 ${i + 1} 张">
          ${row ? `<img src="${esc(safeImage(row.key))}" draggable="false" alt="">` : '已失效'}
          ${i === 0 ? '<span>封面</span>' : ''}</button>
        ${post ? '' : `<button data-remove="${i}" aria-label="移除第 ${i + 1} 张">${I.x}</button>`}</div>`;
        })
        .join('') +
      (!post && form.images.length < 10
        ? `<button id="addAsset" aria-label="添加图片">${I.add}</button>`
        : '');
    strip.querySelector('[aria-pressed=true]')?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
    find('#countPictures').textContent = invalid
      ? '含失效图片，请移除后重新选择'
      : form.images.length + ' / 10 张' + (form.images.length > 1 ? '　拖动图片调整顺序' : '');
    find('#makeCover').disabled = !asset || index === 0;
    prompt.value = current?.prompt || '';
    prompt.disabled = !asset;
    find('.post-prompt small').textContent = current ? '第 ' + (index + 1) + ' 张' : '';
    find('#sourceParams').textContent = asset ? `${asset.modelCode}　${asset.ratio}　${asset.quality}` : '';
    submit.disabled = invalid || !form.images.length;
    availability();
  }
  function move(from, to) {
    form.images.splice(to, 0, form.images.splice(from, 1)[0]);
    index = to;
    render();
    modified();
  }
  for (const [selector, field] of [
    ['#postTitle', 'title'],
    ['#postBody', 'body'],
    ['#postTopics', 'topics'],
    ['#postCategory', 'category'],
  ]) {
    const node = find(selector);
    const updateCount = () => {
      const num = node.closest('.field-box')?.querySelector('small');
      if (num) num.textContent = Array.from(node.value).length + ' / ' + node.maxLength;
    };
    node.oninput = () => {
      form[field] = node.value;
      updateCount();
      modified();
    };
    updateCount();
  }
  prompt.oninput = () => {
    form.images[index].prompt = prompt.value;
    modified();
  };
  for (const [key] of toggles)
    find('#' + key).onchange = (e) => {
      form[key] = e.target.checked;
      availability();
      modified();
    };
  find('#postScope').onclick = run(async () => {
    const result = await chooseVisibility(form);
    if (result) {
      Object.assign(form, result);
      availability();
      modified();
    }
  });
  find('#makeCover').onclick = () => move(index, 0);
  const strip = find('.compose-strip');
  reorderable(strip, form.images, move);
  strip.onclick = run(async (e) => {
    const btn = e.target.closest('button');
    if (!btn) return;
    if (btn.id === 'addAsset') {
      const added = await selectAssets(form.images.map((i) => i.assetId));
      if (!added.length) return;
      index = form.images.length;
      form.images.push(...added.map(item));
      modified();
    } else if (btn.dataset.remove != null) {
      const removed = +btn.dataset.remove;
      form.images.splice(removed, 1);
      if (index > removed) index--;
      modified();
    } else index = +btn.dataset.page;
    render();
  });

  function done() {
    clearTimeout(timer);
    finished = true;
    dialog.close();
    if (route.view === 'profile') draw();
  }
  async function requestClose() {
    if (submit.dataset.busy || finished || dialog.inert) return;
    clearTimeout(timer);
    if (post && change && !(await confirmAction('放弃本次修改？', '放弃修改', '已发布的内容将保留。')))
      return;
    const saving = !post && saved !== change;
    if (saving) {
      dialog.inert = true;
      try {
        await save();
      } catch (err) {
        if (!(await confirmAction('草稿未保存', '放弃编辑', err.message + '。退出后本次修改将丢失。')))
          return;
      } finally {
        dialog.inert = false;
      }
    }
    done();
    if (saving && saved === change) toast('已保存到草稿箱');
  }
  dialog.oncancel = (e) => {
    e.preventDefault();
    requestClose();
  };
  dialog.onclick = (e) => {
    if (e.target.closest('[data-dismiss]')) requestClose();
  };
  function protectChanges(event) {
    if (finished || saved === change) return;
    event.preventDefault();
    event.returnValue = true;
  }
  window.addEventListener('beforeunload', protectChanges);
  dialog.addEventListener('close', () => {
    clearTimeout(timer);
    window.removeEventListener('beforeunload', protectChanges);
  });
  if (!post)
    find('#saveDraft').onclick = run(async () => {
      dialog.inert = true;
      try {
        await save();
        done();
        toast('已保存到草稿箱');
      } finally {
        dialog.inert = false;
      }
    });
  submit.onclick = run(async () => {
    if (!form.title.trim()) {
      find('#postTitle').focus();
      return toast('请填写标题');
    }
    if (!form.category) {
      find('#postCategory').focus();
      return toast('请选择作品分类');
    }
    const missing = form.images.findIndex((i) => !i.prompt?.trim());
    if (form.showPrompt && missing !== -1) {
      index = missing;
      render();
      prompt.focus();
      return toast('请填写发布提示词');
    }
    clearTimeout(timer);
    const fields = find('.compose-layout');
    fields.inert = true;
    if (!post) find('#saveDraft').disabled = true;
    try {
      await queued.catch(() => {});
      await community(post ? '/posts/' + post.id : '/posts', post ? 'PUT' : 'POST', form);
      done();
      window.app.reloadFeed();
      if (!post) document.dispatchEvent(new Event('published'));
      toast(post ? '修改已保存' : '发布成功');
    } catch (error) {
      if (!post && change !== saved)
        await save().catch((err) => {
          state.textContent = err.message;
        });
      throw error;
    } finally {
      fields.inert = false;
      if (!post) find('#saveDraft').disabled = false;
    }
  });
  render();
  if (openPrivacy) find('#postScope').click();
}

export async function draftBox() {
  const drafts = await community('/drafts');
  const box = layer(
    '草稿箱',
    '<div class="draft-actions"><span></span><button class="plain">批量管理</button></div><div class="draft-list"></div>',
    '<button class="solid" hidden>删除所选</button>',
    'draft-box'
  );
  const list = box.querySelector('.draft-list'),
    manage = box.querySelector('.plain'),
    remove = box.querySelector('.solid');
  const selected = new Set();
  let editing = false;
  function paint() {
    box.querySelector('.draft-actions span').textContent = `${drafts.length} / 100 篇`;
    manage.textContent = editing ? '完成' : '批量管理';
    remove.hidden = !editing;
    remove.disabled = !selected.size;
    remove.textContent = '删除所选 (' + selected.size + ')';
    list.innerHTML = drafts
      .map(({ id, content, updatedAt }) => {
        const asset = photoFor(content.images[0]?.assetId);
        return `<div><button data-draft="${id}" aria-pressed="${selected.has(id)}">
        ${asset ? `<img src="${esc(safeImage(asset.key))}" alt="">` : '<span>图片待补充</span>'}
        <strong>${esc(content.title || '未填写标题')}</strong><small>${shortDate(updatedAt)} · ${content.images.length} 张</small>
        ${editing ? I.check : ''}</button>${editing ? '' : `<button class="circle" data-remove="${id}" aria-label="删除草稿">${I.clear}</button>`}</div>`;
      })
      .join('');
  }
  async function erase(ids) {
    if (
      !(await confirmAction('删除所选的 ' + ids.length + ' 篇草稿？', '删除', '原始图片将保留在我的资产中。'))
    )
      return;
    await community('/drafts', 'DELETE', ids);
    ids.forEach((id) =>
      drafts.splice(
        drafts.findIndex((d) => d.id === id),
        1
      )
    );
    selected.clear();
    if (drafts.length) paint();
    else box.close();
    draw();
  }
  manage.onclick = () => {
    editing = !editing;
    selected.clear();
    paint();
  };
  remove.onclick = run(() => erase([...selected]));
  list.onclick = run((e) => {
    const button = e.target.closest('button');
    if (!button) return;
    if (button.dataset.remove) return erase([button.dataset.remove]);
    const id = button.dataset.draft;
    if (editing) {
      if (selected.has(id)) selected.delete(id);
      else selected.add(id);
      paint();
    } else {
      box.close();
      publish([], drafts.find((d) => d.id === id).content);
    }
  });
  paint();
}
