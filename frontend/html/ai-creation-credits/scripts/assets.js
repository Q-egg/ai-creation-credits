export function mountLibrary(ctx) {
  const {
    $,
    all,
    id,
    app,
    albums,
    shots,
    drafts,
    fav,
    pic,
    newDraft,
    shelfUp,
    detail,
    light,
    panel,
    pop,
    modal,
    popup,
    choices,
    say,
    closePop,
    editProject,
    openDetails,
    dismissDetails,
    snapshot,
    tween,
    play,
    shade,
    noMotion,
    saveWork,
  } = ctx;
  const { cats, user, esc: escaped, icon: icons } = app;

  const vault = id('vault'),
    wall = id('wall'),
    lookup = id('lookup');
  const files = [],
    byKey = new Map(),
    selected = new Set();
  let timeMode = 'all',
    area = 'all',
    folder = null,
    multi = false,
    filterCat = '',
    dateFrom = '',
    dateTo = '',
    ascending = false,
    compact = false;
  let shownFiles = [],
    coverScroll = 0,
    lastWidth = 0;
  const activeDir = (i) => !!albums[i] && !albums[i].trashed;
  const belongs = (file, p) => file.project === p || file.extra.includes(p);
  const homeOf = (file) => [file.project, ...file.extra].find(activeDir);
  const available = (file) => !file.onlySaved && !file.gone && !file.trash && homeOf(file) != null;
  function addFile(row, onlySaved = false) {
    const index = byKey.get(row.key) ?? shots.length;
    byKey.set(row.key, index);
    const settings = {
      ...newDraft(row.prompt, [], row.ratio, 1),
      model: { mini: 'Mini', high: 'High', max: 'Max' }[row.modelCode] || 'Normal',
      quality: row.quality || '1K',
    };
    files[index] = {
      id: index,
      ...row,
      onlySaved,
      category: cats.indexOf(row.category),
      created: row.createTime || '',
    };
    shots[index] = [row.title, row.when, row.prompt, [row.key], row.ratio, row.aspect, settings];
    if (!drafts[index]) drafts[index] = { ...settings, refs: [] };
    return index;
  }
  function syncDirs() {
    for (const album of albums) album.ids = [];
    albums.forEach((album, p) => {
      album.ids = files
        .filter((f) => available(f) && belongs(f, p))
        .sort((a, b) => b.created.localeCompare(a.created))
        .map((f) => f.id);
      if (!album.ids.includes(album.last)) album.last = album.ids[0] ?? null;
    });
  }
  function sync() {
    for (const row of files) if (row) row.gone = true;
    for (const row of [...app.library, ...app.trash]) addFile(row);
    for (const key of user.favorites) {
      const work = app.workFor(key),
        asset = app.assetFor(key);
      if (!work || (asset && !asset.trash)) continue;
      const d = work.style.asset || {};
      const day = app.today();
      // 收藏的公开作品不属于用户，不能通过此入口更改原作、分类或项目。
      const borrowed = 'saved-' + key;
      const i = addFile(
        {
          key: borrowed,
          project: null,
          extra: [],
          day,
          when: day.slice(5),
          category: work.category,
          title: work.title,
          prompt: work.body,
          ratio: d.ratio || '3:4',
          aspect: d.aspect || 1.25,
          trash: false,
        },
        true
      );
      shots[i][3] = [key];
      files[i].key = key;
    }
    if (folder !== null && !activeDir(folder)) folder = null;
    syncDirs();
    if (shelfUp() && !detail.open) libraryView();
  }

  const stamp = (idx) => shots[idx][1].slice(0, 5);
  function metrics() {
    id('cntAll').textContent = files.filter(available).length;
    id('cntFav').textContent = user.favorites.size;
    id('cntDirs').textContent = albums.filter((group, p) => activeDir(p)).length;
  }
  function galleryItem(f) {
    const i = f.id,
      s = shots[i],
      name = escaped(s[0]),
      bin = area === 'bin',
      chosen = selected.has(i);
    const tag = homeOf(f) ?? f.project,
      secondary = albums[tag]?.name || '灵感推荐';
    const title = bin ? '恢复作品' : fav.has(i) ? '取消收藏' : '收藏作品';
    const coverImage =
      '<button class="surface" style="aspect-ratio:1/' +
      s[5] +
      '" aria-label="' +
      (multi ? '选择' : '查看') +
      name +
      '" ' +
      (multi ? 'aria-pressed="' + chosen + '"' : 'aria-haspopup="dialog"') +
      '>' +
      pic(s[3][0], s[0]) +
      '</button>';
    const detail =
      '<div class="assetTitle"><button class="openName">' +
      name +
      '</button>' +
      (multi
        ? ''
        : '<button class="heart" aria-pressed="' +
          (!bin && fav.has(i)) +
          '" aria-label="' +
          title +
          '" title="' +
          title +
          '">' +
          (bin ? icons.restore : icons.like) +
          '</button>') +
      '</div>';
    const meta = '<div class="assetMeta">' + escaped(secondary) + '<span>·</span>' + stamp(i) + '</div>';
    const action = multi
      ? '<i class="marker">' + (chosen ? icons.check : '') + '</i>'
      : '<button class="quick" aria-label="作品操作" title="作品操作">' + icons.dots + '</button>';
    return (
      '<article class="asset' +
      (chosen ? ' picked' : '') +
      '" data-file="' +
      i +
      '">' +
      coverImage +
      '<div class="assetText">' +
      detail +
      meta +
      '</div>' +
      action +
      '</article>'
    );
  }
  function libraryView() {
    const query = lookup.value.trim().toLowerCase(),
      dirView = area === 'projects' && folder === null,
      bin = area === 'bin';
    const filters = [
      query ? '“' + query + '”' : '',
      filterCat,
      dateFrom || dateTo ? (dateFrom || '最早') + ' 至 ' + (dateTo || '今天') : '',
      ascending ? '最早创建' : '',
    ].filter(Boolean);
    const within = (day) => (!dateFrom || day >= dateFrom) && (!dateTo || day <= dateTo);
    const cols = Number(getComputedStyle(vault).getPropertyValue('--cols')) || 5;
    lastWidth = innerWidth;
    metrics();
    all('[data-area]').forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.area === area)));
    if (!window.frameElement.hidden) app.markRail({ saved: 'faves', projects: 'projects' }[area] || 'assets');
    id('newFolder').hidden = !dirView;
    id('pickMany').hidden = dirView;
    $('.sections').hidden = folder !== null;
    $('.pickedProject').hidden = folder === null;
    $('.pickedProject strong').textContent = folder !== null ? albums[folder].name : '';
    $('.filterSummary').hidden = !filters.length;
    $('.filterSummary span').textContent = filters.join('　');
    id('narrow').classList.toggle('filtered', !!filters.length);
    wall.className = dirView ? 'covers' : compact ? 'rows' : '';
    id('lostProjects').hidden = true;

    shownFiles = files
      .filter((f) => {
        if (f.gone || !(bin ? f.trash : available(f) || (area === 'saved' && f.onlySaved && !f.trash)))
          return false;
        if ((area === 'saved' && !fav.has(f.id)) || (folder !== null && !belongs(f, folder))) return false;
        const s = shots[f.id];
        if (!within(f.day) || (filterCat && cats[f.category] !== filterCat)) return false;
        return [
          s[0],
          s[2],
          cats[f.category],
          ...[f.project, ...f.extra].filter(activeDir).map((i) => albums[i].name),
        ]
          .join(' ')
          .toLowerCase()
          .includes(query);
      })
      .sort((a, b) => (b.created.localeCompare(a.created) || b.id - a.id) * (ascending ? -1 : 1));
    let hasContent = shownFiles.length > 0;
    if (dirView) {
      const projects = albums
        .map((p, i) => i)
        .filter((i) => activeDir(i) && albums[i].name.toLowerCase().includes(query) && within(albums[i].date))
        .sort((a, b) => albums[b].date.localeCompare(albums[a].date) * (ascending ? -1 : 1));
      wall.innerHTML = projects.map(folderTile).join('');
      hasContent = projects.length > 0;
    } else if (compact) wall.innerHTML = shownFiles.map(galleryItem).join('');
    else {
      const items = Array.from({ length: cols }, () => []),
        heights = items.map(() => 0);
      shownFiles.forEach((f) => {
        const n = heights.indexOf(Math.min(...heights));
        items[n].push(galleryItem(f));
        heights[n] += shots[f.id][5] + 0.33;
      });
      wall.innerHTML = items.map((set) => '<div class="fileColumn">' + set.join('') + '</div>').join('');
    }
    if (bin) {
      const lost = albums
        .map((a, p) => p)
        .filter(
          (p) =>
            albums[p].trashed &&
            albums[p].name.toLowerCase().includes(query) &&
            within(albums[p].date) &&
            !filterCat
        );
      id('lostProjects').hidden = !lost.length;
      id('lostProjects').innerHTML = lost.map(folderTile).join('');
      hasContent = hasContent || lost.length > 0;
    }
    id('zero').hidden = hasContent;
    if (!hasContent) {
      $('#zero b').textContent = filters.length
        ? '没有找到匹配的内容'
        : bin
          ? '回收站是空的'
          : area === 'saved'
            ? '还没有收藏作品'
            : folder !== null
              ? '项目中还没有作品'
              : '还没有作品';
      $('#zero p').textContent = filters.length
        ? '试试其他关键词，或清除筛选条件。'
        : bin
          ? '删除的作品和项目会出现在这里。'
          : area === 'saved'
            ? '点一下作品下方的爱心就可以收藏。'
            : '你可以从全部作品中选择图片，或开始创作。';
      $('#zero button').textContent = filters.length ? '清除筛选' : '查看全部作品';
      $('#zero button').onclick = () => (filters.length ? resetNarrow() : navigateShelf('all'));
    }
    const currentIds = new Set(shownFiles.map((f) => f.id));
    selected.forEach((i) => {
      if (!currentIds.has(i)) selected.delete(i);
    });
    showSettings(filters, dirView ? wall.children.length : shownFiles.length);
    updateBulk();
  }
  function resetNarrow() {
    timeMode = 'all';
    lookup.value = '';
    filterCat = dateFrom = dateTo = '';
    ascending = false;
    selected.clear();
    libraryView();
    vault.scrollTop = 0;
  }
  function navigateShelf(to, which = null) {
    closePop();
    selected.clear();
    multi = false;
    folder = which;
    area = to;
    document.body.classList.add('insideAssets');
    $('header h1').textContent = '我的资产';
    document.title = '我的资产 · 造相';
    id('goAssets').hidden = true;
    resetNarrow();
  }

  function folderTile(i) {
    const dir = albums[i],
      count = dir.ids.length,
      thumbs = dir.ids.slice(0, 3);
    const del = dir.trashed,
      action = del ? '恢复项目' : '项目操作';
    const covers = thumbs.length
      ? thumbs.map((fid) => '<span class="sq">' + pic(shots[fid][3][0]) + '</span>').join('')
      : '<span class="sq noCover">' + icons.folder + '</span>';
    const caption = del ? '已移入回收站' : count + ' 张作品' + (i === 0 ? '　默认项目' : '');
    return (
      '<article class="dir" data-folder="' +
      i +
      '"><button class="mosaic" aria-label="' +
      escaped(dir.name) +
      '">' +
      covers +
      '</button><div class="projectBar"><div class="dirText"><button class="dirName">' +
      escaped(dir.name) +
      '</button><small>' +
      caption +
      '</small></div><button data-pmenu aria-label="' +
      action +
      '" title="' +
      action +
      '">' +
      (del ? icons.restore : icons.dots) +
      '</button></div></article>'
    );
  }
  function updateBulk() {
    const items = [...selected],
      n = items.length,
      trash = area === 'bin',
      liked = items.every((i) => fav.has(i));
    id('pickMany').setAttribute('aria-pressed', String(multi));
    $('#pickMany span').textContent = multi ? '完成' : '批量管理';
    id('pickMany').setAttribute('aria-label', multi ? '完成' : '批量管理');
    id('bulk').hidden = !multi;
    id('chosen').textContent = '已选 ' + n + ' 张';
    id('selectAll').disabled = !shownFiles.length;
    id('selectAll').checked = n > 0 && n === shownFiles.length;
    id('selectAll').indeterminate = n > 0 && n !== shownFiles.length;
    all('#bulk [data-do]').forEach((b) => {
      const key = b.dataset.do;
      b.hidden = ['undo', 'purge'].includes(key)
        ? !trash
        : trash ||
          (key === 'detach' && (folder === null || !n || items.some((i) => files[i].project === folder)));
      b.disabled =
        !n || (items.some((i) => files[i].onlySaved) && key !== 'like' && !(key === 'save' && n === 1));
      if (key === 'like') b.querySelector('span').textContent = n && liked ? '取消收藏' : '收藏';
    });
  }
  function confirmChange(title, explain, label, fn) {
    modal(
      title,
      '<p class="confirmText">' +
        escaped(explain) +
        '</p><div class="dialogBtns"><button id="skip">取消</button><button id="confirm" class="primary">' +
        label +
        '</button></div>'
    );
    id('skip').onclick = () => panel.close();
    id('confirm').onclick = () => {
      panel.close();
      fn();
    };
  }

  function choose(title, options, act) {
    modal(
      title,
      '<div class="chooseList">' +
        options
          .map(
            ([name, symbol, , suffix, disabled]) =>
              '<button ' +
              (disabled ? 'disabled' : '') +
              '>' +
              icons[symbol] +
              '<span>' +
              escaped(name) +
              '</span><small>' +
              escaped(suffix || '') +
              '</small></button>'
          )
          .join('') +
        '</div>'
    );
    all('.chooseList button').forEach(
      (b, i) =>
        (b.onclick = () => {
          panel.close();
          act(options[i][2]);
        })
    );
  }
  let writing = false;
  async function commit(change, message, leaveNote = true, refreshAll = false) {
    if (writing) return;
    writing = true;
    try {
      if ((await change()) === false) return;
      if (refreshAll) await app.refresh();
      else await app.works();
      selected.clear();
      multi = false;
      if (detail.open) {
        if (leaveNote) {
          pendingMessage = message;
          dismissDetails();
        } else updateNote(ctx.detailData.index);
      } else {
        libraryView();
        if (message) say(message);
      }
    } catch (err) {
      say(err.message);
    } finally {
      writing = false;
    }
  }
  function doAction(action, items) {
    if (!items.length) return;
    const rows = items.map((i) => files[i]);
    const assetIds = rows.filter((row) => !row.onlySaved).map((row) => row.assetId);
    const extras = rows.filter((row) => row.onlySaved);
    const batch = (action, params = {}) => app.api('/assets/batch', 'POST', { assetIds, action, ...params });
    if (action === 'publish') {
      if (extras.length) return say('只能发布自己的作品');
      return app.publish(rows.map((row) => row.key));
    }
    if (action === 'save') {
      if (items.length === 1) return app.savePhoto(rows[0].key).catch((e) => say(e.message));
      if (extras.length) return say('公开作品请单独下载');
      return app.download('/assets/download', '造相作品', { assetIds }).catch((e) => say(e.message));
    }
    if (action === 'like') {
      const remove = items.every((i) => fav.has(i));
      return commit(async () => {
        if (assetIds.length) await batch(remove ? 'UNFAVORITE' : 'FAVORITE');
        for (const row of extras) await app.reaction(row.key, 'SAVE', !remove);
      }, '');
    }
    if (extras.length) return say('仅可管理自己的作品');
    if (action === 'folder') {
      const attach = (p) =>
        commit(
          () => batch('ADD', { projectId: albums[p].projectId }),
          '已加入「' + albums[p].name + '」',
          false
        );
      const options = albums.flatMap((album, i) => {
        if (!activeDir(i)) return [];
        const exists = rows.every((f) => belongs(f, i));
        return [[album.name, 'folder', i, exists ? '已在项目中' : album.ids.length + ' 张', exists]];
      });
      options.push(['新建项目', 'add', -1]);
      return choose('加入项目', options, (p) => (p === -1 ? editProject(null, attach) : attach(p)));
    }
    if (action === 'tag') {
      return choose(
        '设置分类',
        cats.map((c, k) => [c, 'grid', k, rows.every((f) => f.category === k) ? '当前分类' : '']),
        (k) => commit(() => batch('CATEGORY', { category: cats[k] }), '已更新分类', false)
      );
    }
    if (action === 'detach')
      return commit(() => batch('REMOVE', { projectId: albums[folder].projectId }), '已移出项目，原作已保留');
    if (action === 'undo') return commit(() => batch('RESTORE'), '已恢复 ' + items.length + ' 张作品');
    if (!['trash', 'purge'].includes(action)) return;
    const purge = action === 'purge';
    const title = purge ? '彻底删除这 ' + items.length + ' 张作品？' : '移入回收站？';
    const desc = purge
      ? '彻底删除后无法恢复这些作品。'
      : '这 ' + items.length + ' 张作品会从作品墙和项目中隐藏。可在回收站恢复，生成记录会保留。';
    confirmChange(title, desc, purge ? '彻底删除' : '移入回收站', () =>
      commit(
        async () => {
          try {
            await batch(purge ? 'PURGE' : 'TRASH');
          } catch (error) {
            if (error.message.includes('关联发布') && (await app.showRelated(assetIds))) return false;
            throw error;
          }
          if (purge) for (const row of rows) app.forgetImage(row.imageUrl);
        },
        purge ? '已彻底删除' : '已移入回收站'
      )
    );
  }
  function projectClick(e) {
    const card = e.target.closest('.dir');
    if (!card) return false;
    const p = Number(card.dataset.folder),
      a = albums[p],
      button = card.querySelector('[data-pmenu]');
    const path = '/projects/' + a.projectId;
    const setTrash = (trashed) =>
      commit(
        () => app.api(path + '/settings', 'PATCH', { trashed }),
        trashed ? '已移入回收站' : '已恢复「' + a.name + '」',
        true,
        true
      );
    if (a.trashed) {
      if (e.target.closest('button[data-pmenu]')) setTrash(false);
      else
        choose(
          a.name,
          [
            ['恢复项目', 'restore', 'undo'],
            ['彻底删除项目', 'clear', 'purge'],
          ],
          (choice) => {
            if (choice === 'undo') return setTrash(false);
            confirmChange(
              '彻底删除项目？',
              '原属作品会归入默认项目「' + albums[0].name + '」，作品的其他关联会保留。',
              '彻底删除',
              () => commit(() => app.api(path, 'DELETE'), '已删除项目', true, true)
            );
          }
        );
    } else if (e.target.closest('[data-pmenu]')) {
      const ops = [['重命名', 'edit', () => editProject(p)]];
      if (!a.isDefault)
        ops.push([
          '移入回收站',
          'clear',
          () =>
            confirmChange(
              '将项目移入回收站？',
              '只属于「' + a.name + '」的作品将暂时隐藏。恢复项目后可重新查看。',
              '移入回收站',
              () => setTrash(true)
            ),
        ]);
      choices(button, ops);
    } else navigateShelf('projects', p);
    return true;
  }

  wall.onclick = (e) => {
    if (projectClick(e)) return;
    const card = e.target.closest('.asset');
    if (!card) return;
    const i = Number(card.dataset.file);
    if (multi) {
      if (selected.has(i)) selected.delete(i);
      else if (selected.size < 50) selected.add(i);
      else return say('一次最多选择 50 张作品');
      const on = selected.has(i);
      card.classList.toggle('picked', on);
      card.querySelector('.marker').innerHTML = on ? icons.check : '';
      card.querySelector('.surface').setAttribute('aria-pressed', String(on));
      updateBulk();
      return;
    }
    if (e.target.closest('.heart')) {
      if (area === 'bin') return doAction('undo', [i]);
      return saveWork(shots[i][3][0]);
    }
    if (e.target.closest('.quick')) {
      const ops = files[i].onlySaved
        ? [
            ['下载原图', 'download', 'save'],
            ['取消收藏', 'like', 'like'],
          ]
        : area === 'bin'
          ? [
              ['恢复作品', 'restore', 'undo'],
              ['彻底删除', 'clear', 'purge'],
            ]
          : [
              ['发布作品', 'create', 'publish'],
              ['加入项目', 'folder', 'folder'],
              ['设置分类', 'grid', 'tag'],
              ['下载原图', 'download', 'save'],
              ['移入回收站', 'clear', 'trash'],
            ];
      if (folder !== null && folder !== files[i].project) ops.splice(1, 0, ['移出项目', 'x', 'detach']);
      choices(
        card.querySelector('.quick'),
        ops.map(([name, symbol, op]) => [name, symbol, () => doAction(op, [i])])
      );
      return;
    }
    openDetails(i, card.querySelector('.surface'));
  };
  id('lostProjects').onclick = projectClick;
  id('newFolder').onclick = () => editProject();
  id('toProjects').onclick = () => navigateShelf('projects');
  id('pickMany').onclick = () => {
    multi = !multi;
    selected.clear();
    libraryView();
  };
  id('selectAll').onchange = (e) => {
    selected.clear();
    if (e.target.checked) shownFiles.slice(0, 50).forEach((f) => selected.add(f.id));
    libraryView();
  };
  id('bulk').onclick = (e) => {
    const b = e.target.closest('[data-do]');
    if (b) doAction(b.dataset.do, [...selected]);
  };
  all('[data-area]').forEach((b) => (b.onclick = () => navigateShelf(b.dataset.area)));
  id('resetAll').onclick = resetNarrow;
  lookup.oninput = () => {
    selected.clear();
    libraryView();
    vault.scrollTop = 0;
  };
  lookup.onkeydown = (e) => {
    if (e.key === 'Enter') lookup.blur();
  };
  id('clearLookup').onclick = () => {
    lookup.value = '';
    lookup.oninput();
    lookup.focus();
  };
  id('doSearch').onclick = () => {
    lookup.focus();
    lookup.select();
  };

  id('taskHistory').onclick = () => app.navigate('history');
  id('profileEdit').onclick = app.editProfile;
  let pendingMessage = '';
  function assetNote(i) {
    const s = shots[i];
    return {
      record: true,
      index: i,
      title: s[0],
      by: $('.nick h2').textContent,
      date: s[1],
      text: s[2],
      files: s[3],
      ratio: s[4],
      model: s[6]?.model || 'Normal',
      quality: s[6]?.quality || '1K',
    };
  }
  function updateNote(i) {
    const f = files[i];
    detail.classList.toggle('trashed', f.trash);
    detail.classList.toggle('collected', !!f.onlySaved);
    $('#linkedFolders').innerHTML = [f.project, ...f.extra]
      .filter((p) => activeDir(p))
      .map((p) => '<span>' + escaped(albums[p].name) + '</span>')
      .join('');
    $('#changeTag span').textContent = cats[f.category];
    id('changeTag').disabled = f.trash;
  }
  function afterNote() {
    const current = vault.scrollTop;
    libraryView();
    vault.scrollTop = current;
    const next = $('.asset[data-file="' + ctx.detailData.index + '"] .surface');
    if (next) next.focus({ preventScroll: true });
    if (pendingMessage) {
      say(pendingMessage);
      pendingMessage = '';
    }
  }
  id('deleteOne').onclick = () => doAction('trash', [ctx.detailData.index]);
  id('undoOne').onclick = () => doAction('undo', [ctx.detailData.index]);
  id('eraseOne').onclick = () => doAction('purge', [ctx.detailData.index]);
  id('changeTag').onclick = () => doAction('tag', [ctx.detailData.index]);
  id('toFolder').onclick = () => doAction('folder', [ctx.detailData.index]);
  function cloneShelf() {
    const r = vault.getBoundingClientRect(),
      scroll = vault.scrollTop;
    const clone = vault.cloneNode(true);
    clone.classList.add('assetPrevious');
    clone.setAttribute('aria-hidden', 'true');
    clone.inert = true;
    Object.assign(clone.style, {
      display: 'block',
      top: r.top + 'px',
      left: r.left + 'px',
      height: r.height + 'px',
      width: r.width + 'px',
      pointerEvents: 'none',
      background: 'white',
    });
    return (before) => {
      if (before) detail.insertBefore(clone, shade);
      else document.body.append(clone);
      clone.scrollTop = scroll;
      return clone;
    };
  }

  function startStudio(i) {
    closePop();
    coverScroll = vault.scrollTop;
    document.body.classList.remove('insideAssets');
    $('header h1').textContent = '图像创作';
    document.title = '图像创作 · 造相';
    app.markRail('studio');
    id('goAssets').hidden = false;
    id('fresh').innerHTML = icons.back + '返回我的资产';
    window.scrollTo(0, 0);
    return folder !== null && belongs(files[i], folder) ? folder : (homeOf(files[i]) ?? 0);
  }
  function backToShelf(next) {
    if (shelfUp()) {
      navigateShelf(next || 'all');
      return;
    }
    const mount = snapshot();
    closePop();
    document.body.classList.add('insideAssets');
    $('header h1').textContent = '我的资产';
    document.title = '我的资产 · 造相';
    id('goAssets').hidden = true;
    syncDirs();
    if (next || (folder !== null && !activeDir(folder))) navigateShelf(next || 'projects');
    else {
      libraryView();
      vault.scrollTop = coverScroll;
    }
    const layer = mount(false);
    layer.style.display = innerWidth <= 985 || layer.classList.contains('blank') ? 'flex' : 'grid';
    tween(layer, [{ opacity: 1 }, { opacity: 0 }], 180);
    play(() => layer.remove());
  }
  id('goAssets').onclick = () => backToShelf();

  const tray = id('artFilters'),
    lever = id('narrow');
  const anchorDay = new Date(app.today() + 'T12:00:00');
  function idForDay(dt) {
    return (
      dt.getFullYear() +
      '-' +
      String(dt.getMonth() + 1).padStart(2, '0') +
      '-' +
      String(dt.getDate()).padStart(2, '0')
    );
  }
  function dateAgo(n) {
    return idForDay(new Date(anchorDay.getFullYear(), anchorDay.getMonth(), anchorDay.getDate() - n));
  }
  const shortDate = (d) => (d ? d.slice(5).replace('-', '/') : '');
  function timeLabel() {
    if (!dateFrom && !dateTo) return '自定义';
    if (dateFrom === dateTo) return dateFrom.split('-').join('/');
    const fmt = (d) =>
      dateFrom && dateTo && dateFrom.slice(0, 4) === dateTo.slice(0, 4)
        ? shortDate(d)
        : d.replaceAll('-', '/');
    return dateFrom && dateTo
      ? fmt(dateFrom) + ' – ' + fmt(dateTo)
      : dateFrom
        ? fmt(dateFrom) + ' 起'
        : '至 ' + fmt(dateTo);
  }
  id('filterTypes').innerHTML = ['全部', ...cats]
    .map((s, i) => '<button data-type="' + i + '">' + s + '</button>')
    .join('');
  lever.innerHTML += icons.down.replace('<svg ', '<svg class="slip" ');
  lever.setAttribute('aria-controls', 'artFilters');
  lever.setAttribute('aria-expanded', 'true');
  function showSettings(view, count) {
    const boards = area === 'projects' && folder === null;
    tray.classList.toggle('boardMode', boards);
    id('catLine').hidden = boards;
    id('layoutChoices').hidden = boards;
    all('#filterTypes button').forEach((btn) => {
      const n = +btn.dataset.type;
      btn.setAttribute('aria-pressed', String((cats[n - 1] || '') === filterCat));
      btn.classList.toggle('chosen', n > 0);
    });
    all('[data-duration]').forEach((btn) => {
      const label = btn.dataset.duration;
      btn.setAttribute('aria-pressed', String(label === timeMode));
      btn.classList.toggle('chosen', label !== 'all');
    });
    id('chooseDate').classList.toggle('chosen', timeMode === 'custom');
    id('chooseDate').setAttribute('aria-pressed', String(timeMode === 'custom'));
    $('#chooseDate span').textContent = timeMode === 'custom' ? timeLabel() : '自定义';
    $('#chronology span').textContent = ascending ? '最早创建' : '最新创建';
    all('[data-style]').forEach((b) =>
      b.setAttribute('aria-pressed', String((b.dataset.style === 'rows') === compact))
    );
    id('matched').textContent = boards ? '共 ' + count + ' 个项目' : '共 ' + count + ' 张';
    id('resetFilters').disabled = !filterCat && !dateFrom && !dateTo && !ascending && !compact;
    $('.filterSummary').hidden = !tray.hidden || !view.length;
  }
  function refreshWall() {
    closePop();
    const maxTop =
      id('identity').offsetTop +
      id('identity').offsetHeight +
      parseFloat(getComputedStyle(id('identity')).marginBottom) -
      vault.getBoundingClientRect().top;
    const before = vault.scrollTop;
    libraryView();
    vault.scrollTop = Math.min(before, maxTop);
  }
  function toggleFilters(show) {
    if (show === !tray.hidden) return;
    closePop();
    const nav = id('libraryNav'),
      old = wall.getBoundingClientRect().top;
    lever.setAttribute('aria-expanded', String(show));
    tray.hidden = !show;
    libraryView();
    if (!noMotion.matches) {
      const diff = old - wall.getBoundingClientRect().top;
      if (show)
        tray.animate(
          [
            { opacity: 0, transform: 'translateY(-5px)' },
            { opacity: 1, transform: 'translateY(0)' },
          ],
          { duration: 180, easing: 'ease-out' }
        );
      wall.animate([{ transform: 'translateY(' + diff + 'px)' }, { transform: 'none' }], {
        duration: 200,
        easing: 'cubic-bezier(.23,.65,.25,1)',
      });
    }
    if (
      show &&
      innerWidth < 720 &&
      nav.getBoundingClientRect().top < $('header').getBoundingClientRect().bottom
    )
      vault.scrollTop = 0;
  }
  lever.onclick = () => toggleFilters(tray.hidden);
  id('filterTypes').onclick = (e) => {
    const b = e.target.closest('button');
    if (!b) return;
    filterCat = cats[+b.dataset.type - 1] || '';
    refreshWall();
  };
  id('filterTime').onclick = (e) => {
    const b = e.target.closest('[data-duration]');
    if (!b) return;
    timeMode = b.dataset.duration;
    dateFrom = timeMode === 'all' ? '' : dateAgo(Number(timeMode) - 1);
    dateTo = timeMode === 'all' ? '' : dateAgo(0);
    refreshWall();
  };
  id('chronology').onclick = () =>
    choices(id('chronology'), [
      [
        '最新创建',
        null,
        () => {
          ascending = false;
          refreshWall();
        },
        !ascending,
      ],
      [
        '最早创建',
        null,
        () => {
          ascending = true;
          refreshWall();
        },
        ascending,
      ],
    ]);
  id('layoutChoices').onclick = (e) => {
    const b = e.target.closest('button');
    if (!b) return;
    compact = b.dataset.style === 'rows';
    refreshWall();
  };
  id('resetFilters').onclick = () => {
    filterCat = dateFrom = dateTo = '';
    timeMode = 'all';
    ascending = compact = false;
    refreshWall();
  };
  document.addEventListener('keydown', (e) => {
    if (
      e.key === 'Escape' &&
      !e.defaultPrevented &&
      shelfUp() &&
      !detail.open &&
      !panel.open &&
      !light.open &&
      !tray.hidden
    ) {
      e.preventDefault();
      toggleFilters(false);
      lever.focus({ preventScroll: true });
    }
  });

  function placeCalendar() {
    if (ctx.opener !== id('chooseDate') || pop.hidden) return;
    const r = ctx.opener.getBoundingClientRect(),
      w = pop.offsetWidth,
      h = pop.offsetHeight;
    const x = Math.min(innerWidth - w - 10, Math.max(10, r.left - 16));
    let y = r.bottom + 8;
    if (y + h + 10 > innerHeight) y = r.top - h - 8;
    if (y < 8) y = Math.max(8, Math.min(innerHeight - h - 10, r.bottom + 8));
    pop.style.left = x + 'px';
    pop.style.top = y + 'px';
  }
  id('chooseDate').onclick = () => {
    const custom = timeMode === 'custom';
    let first = custom ? dateFrom : '',
      last = custom ? dateTo : '';
    const cursor = first || last || dateAgo(0);
    let year = Number(cursor.slice(0, 4)),
      month = Number(cursor.slice(5, 7)) - 1,
      editing = 'from';
    if (
      !popup(
        id('chooseDate'),
        '<div class="monthName"><button aria-label="上个月" id="earlier">' +
          icons.back +
          '</button><b aria-live="polite"></b><button id="later" aria-label="下个月">' +
          icons.forward +
          '</button></div><div class="weekRow">' +
          Array.from('一二三四五六日', (d) => '<span>' + d + '</span>').join('') +
          '</div><div class="calDays"></div><div class="calPair"><button id="pickFrom" aria-label="开始日期"></button>至<button id="pickTo" aria-label="结束日期"></button></div><div class="calActions"><button id="clearDates">清除</button><button id="useDates">确定</button></div>',
        'calendar'
      )
    )
      return;
    function paint() {
      $('.monthName b').textContent = year + ' 年 ' + (month + 1) + ' 月';
      const offset = (new Date(year, month, 1).getDay() + 6) % 7,
        days = new Date(year, month + 1, 0).getDate();
      let markup = '<i></i>'.repeat(offset);
      for (let d = 1; d <= days; d++) {
        const value = idForDay(new Date(year, month, d));
        const selected = value === first || value === last;
        const side =
          first && last && first !== last
            ? value === first
              ? 'from'
              : value === last
                ? 'until'
                : first < value && value < last
                  ? 'mid'
                  : ''
            : '';
        markup +=
          '<button data-date="' +
          value +
          '" aria-label="' +
          value +
          '" class="' +
          side +
          '" aria-pressed="' +
          selected +
          '" ' +
          (value > dateAgo(0) ? 'disabled' : '') +
          '><span>' +
          d +
          '</span></button>';
      }
      $('.calDays').innerHTML = markup;
      id('earlier').disabled = year <= 1 && month === 0;
      id('later').disabled = year === anchorDay.getFullYear() && month === anchorDay.getMonth();
      id('pickFrom').textContent = first ? first.replaceAll('-', '/') : '开始日期';
      id('pickTo').textContent = last ? last.replaceAll('-', '/') : '结束日期';
      id('pickFrom').setAttribute('aria-pressed', String(editing === 'from'));
      id('pickTo').setAttribute('aria-pressed', String(editing === 'to'));
      id('useDates').disabled = !first && !last;
      placeCalendar();
    }
    function switchMonth(amount) {
      const next = new Date(year, month + amount, 1);
      year = next.getFullYear();
      month = next.getMonth();
      paint();
    }
    id('earlier').onclick = () => switchMonth(-1);
    id('later').onclick = () => switchMonth(1);
    id('pickFrom').onclick = () => {
      editing = 'from';
      paint();
    };
    id('pickTo').onclick = () => {
      editing = 'to';
      paint();
    };
    $('.calDays').onclick = (e) => {
      const cell = e.target.closest('button');
      if (!cell || cell.disabled) return;
      const value = cell.dataset.date;
      if (editing === 'from') {
        first = value;
        if (last < first) last = '';
        editing = 'to';
      } else {
        last = value;
        if (first && last < first) [first, last] = [last, first];
        editing = 'from';
      }
      paint();
      if (e.detail === 0) $('[data-date="' + value + '"]').focus({ preventScroll: true });
    };
    id('useDates').onclick = () => {
      timeMode = 'custom';
      dateFrom = first;
      dateTo = last;
      refreshWall();
      id('chooseDate').focus({ preventScroll: true });
    };
    id('clearDates').onclick = () => {
      timeMode = 'all';
      dateFrom = dateTo = '';
      refreshWall();
    };
    paint();
    if (!noMotion.matches)
      pop.animate(
        [
          { opacity: 0.25, transform: 'translateY(-4px)' },
          { opacity: 1, transform: 'none' },
        ],
        { duration: 130 }
      );
  };
  vault.addEventListener(
    'scroll',
    () => {
      if (ctx.opener === id('chooseDate') || ctx.opener === id('chronology')) closePop();
    },
    { passive: true }
  );

  window.openAsset = (key) => {
    navigateShelf('all');
    const button = wall.querySelector('.asset[data-file="' + byKey.get(key) + '"] .surface');
    if (button) {
      button.scrollIntoView({ block: 'center' });
      button.click();
    }
  };
  window.activate = (name, restoring) => {
    if (restoring) {
      if (shelfUp()) libraryView();
      return;
    }
    const mode = { faves: 'saved', projects: 'projects' }[name] || 'all';
    if (!shelfUp() || mode !== area || folder !== null) backToShelf(mode);
    else libraryView();
  };
  sync();
  navigateShelf('all');
  window.addEventListener('resize', () => {
    if (shelfUp() && innerWidth !== lastWidth && !detail.open) libraryView();
  });
  document.addEventListener('keydown', (e) => {
    if (!shelfUp() || panel.open || detail.open || light.open) return;
    if (e.key === 'Escape' && !e.defaultPrevented && multi) {
      e.preventDefault();
      multi = false;
      selected.clear();
      libraryView();
    }
  });
  return {
    sync,
    resetNarrow,
    assetNote,
    updateNote,
    cloneShelf,
    afterNote,
    startStudio,
    backToShelf,
    indexOf: (k) => byKey.get(k),
  };
}
