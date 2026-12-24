// 仅针对 run-v2.sh 临时容器中的样本账号。所有写入在容器销毁时清理。
const assert = require('node:assert/strict');
const path = require('node:path');
const fs = require('node:fs');
const base = 'http://127.0.0.1:18080/api';
const routes = new Set();
let requests = 0;
const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

function client(token = '') {
  let cookie = '';
  async function raw(url, method = 'GET', body, signal) {
    const upload = body instanceof FormData;
    const headers = upload ? {} : { 'Content-Type': 'application/json' };
    if (token) headers.authorization = token;
    if (cookie) headers.cookie = cookie;
    const response = await fetch(base + url, {
      method,
      headers,
      body: upload ? body : JSON.stringify(body),
      signal,
    });
    if (response.headers.has('set-cookie')) cookie = response.headers.get('set-cookie').split(';')[0];
    requests++;
    if (url.startsWith('/community/'))
      routes.add(
        method +
          ' ' +
          url
            .split('?')[0]
            .replace(/\/\d+/g, '/{id}')
            .replace(/\/(LIKE|SAVE|FOLLOW|FOLLOWING|FANS|REACTION)(?=\/|$)/g, '/{kind}')
      );
    return response;
  }
  const call = async (url, method, body, expected) => {
    const response = await raw(url, method, body);
    assert.equal(response.status, 200, url);
    const json = await response.json();
    if (expected) {
      assert.equal(json.success, false, url);
      assert.match(json.errorMsg, expected, url);
    } else {
      assert.equal(json.success, true, url + ' ' + json.errorMsg);
    }
    return json.data;
  };
  const go = (url, method, body, expected) => call('/community' + url, method, body, expected);
  go.raw = raw;
  go.api = call;
  return go;
}

async function login(number) {
  const phone = '1398800' + String(number).padStart(4, '0');
  return client(await client().api('/user/login', 'POST', { phone, password: 'zaoxiang' }));
}

async function run() {
  const guest = client();
  const me = client(await guest.api('/user/experience', 'POST'));
  assert.equal((await (await me.raw('/v2-test')).json()).mode, 'zx-v2-test');
  const a = await login(17),
    b = await login(22),
    third = await login(9);
  const owner = 31017,
    peer = 31022;
  const profile = '/public/users/' + owner,
    fans = '/users/' + owner + '/people?kind=FANS';
  const follow = (id, active = true) => '/users/' + id + '/follow?active=' + active;
  const block = (id, active) => '/users/' + id + '/block?active=' + active;
  const own = await a.api('/user/me');
  assert.match(own.publicNo, /^\d{9}$/);
  assert.equal((await guest('/public/users?keyword=' + own.publicNo))[0].id, owner);
  const pub = await guest(profile);
  for (const field of ['birthday', 'credits', 'phone', 'maskedPhone', 'password', 'hasPassword']) {
    assert.equal(field in pub, false, field);
  }
  assert.equal((await guest.raw('/community' + fans)).status, 401);
  assert.equal((await guest.raw('/community/inbox')).status, 401);
  assert.equal((await guest.raw('/community/posts', 'POST', {})).status, 401);
  for (const [user, id, limit] of [
    [me, 20001, 3],
    [await login(1), 31001, 10],
    [await login(2), 31002, 50],
    [await login(5), 31005, 100],
  ]) {
    assert.equal((await user('/public/users/' + id)).pinLimit, limit);
  }
  assert.equal((await guest('/public/users?keyword=小满画画')).length, 2);
  assert.equal((await guest('/public/search')).recent.length, 0);
  await a('/search?keyword=小满画画', 'PUT');
  assert.equal((await a('/public/search')).recent[0], '小满画画');
  await a('/search', 'DELETE');
  assert.equal((await a('/public/search')).recent.length, 0);
  const discovery = await a('/public/feed');
  assert.equal(discovery.length, 20);
  const more = await a('/public/feed?current=2');
  assert.equal(new Set([...discovery, ...more].map((x) => x.id)).size, 40);
  assert.ok((await a('/public/search')).trending.length);
  await a('/posts/' + discovery[0].id + '/reactions?kind=DISMISS&active=true', 'PUT');
  assert.ok(!(await a('/public/feed')).some((p) => p.id === discovery[0].id));
  await a('/posts/' + discovery[0].id + '/reactions?kind=DISMISS&active=false', 'PUT');
  const snapshot = '/public/feed?snapshot=discover-test&size=10';
  const firstPage = await a(snapshot);
  const opened = firstPage.find((p) => p.authorId !== owner);
  await a('/public/posts/' + opened.id);
  const secondPage = await a(snapshot + '&current=2&after=' + firstPage.at(-1).id);
  assert.equal(new Set([...firstPage, ...secondPage].map((p) => p.id)).size, 20);
  assert.ok(!(await a('/public/feed')).some((p) => p.id === opened.id));
  console.log('通过 · 访客、公开资料、会员限额、精确查号、搜索历史、混排、快照分页和已浏览过滤');

  await a(follow(owner), 'PUT', null, /请选择/);
  await a(follow(peer, false), 'PUT');
  await b(follow(owner, false), 'PUT');
  const old = (await b(profile)).fans;
  await Promise.all(Array.from({ length: 5 }, () => b(follow(owner), 'PUT')));
  assert.equal((await b(profile)).fans, old + 1);
  assert.equal((await a.api('/user/info/' + owner)).fans, old + 1);
  assert.equal((await a('/public/users/' + peer)).followsMe, true);
  assert.equal((await a(follow(peer), 'PUT')).mutual, true);
  await a('/privacy/FANS', 'PUT', { visibility: 'FRIENDS' });
  await b(fans);
  await third(fans, 'GET', undefined, /隐私/);
  await a('/privacy/FANS', 'PUT', { visibility: 'EXCEPT', excluded: [peer] });
  await b(fans, 'GET', undefined, /隐私/);
  await b(follow(owner, false), 'PUT');
  assert.equal((await a('/privacy/FANS/excluded'))[0].id, peer);
  await a('/privacy/FANS', 'PUT', { visibility: 'EXCEPT', excluded: [peer] });
  await b(fans, 'GET', undefined, /隐私/);
  assert.equal((await a('/privacy')).LIKE.visibility, 'PUBLIC');
  await a('/privacy/FANS', 'PUT', { visibility: 'PUBLIC' });
  await b(follow(owner), 'PUT');
  await b('/users/' + owner + '/seen', 'PUT');
  assert.equal(
    (await b('/users/' + peer + '/people?kind=UPDATES')).find((u) => u.id === owner).hasUpdates,
    false
  );
  console.log('通过 · 关注并发幂等、互关、红点、好友权限、取关后独立排除名单');

  const files = await a.api('/assets?size=50');
  assert.ok(files.length >= 2);
  const form = {
    title: '隔离联调一束光',
    body: '日落前的海面',
    topics: '海风 晚霞',
    category: '风景自然',
    images: files.slice(0, 2).map((file, i) => ({ assetId: file.assetId, prompt: '测试分享词橘光' + i })),
  };
  await a('/posts', 'POST', { ...form, title: '' }, /标题/);
  await a('/posts', 'POST', { ...form, title: '图'.repeat(21) }, /标题/);
  await a('/posts', 'POST', { ...form, body: '图'.repeat(1001) }, /正文/);
  await a('/posts', 'POST', { ...form, topics: '风 '.repeat(11) }, /话题/);
  await a('/posts', 'POST', { ...form, images: Array(11).fill(form.images[0]) }, /10/);
  await a('/posts', 'POST', { ...form, images: [form.images[0], form.images[0]] }, /重复/);
  await b('/posts', 'POST', form, /本人/);
  await b('/drafts', 'PUT', form, /本人/);
  const draft = await a('/drafts', 'PUT', { ...form, title: '' });
  const saved = await a('/drafts', 'PUT', { ...form, draftId: draft.id, revision: draft.revision });
  await a('/drafts', 'PUT', { ...form, draftId: draft.id, revision: draft.revision }, /其他页面/);
  await b('/drafts', 'DELETE', [draft.id], /草稿/);
  const spare = await a('/drafts', 'PUT', { title: '暂存' });
  await a('/drafts', 'DELETE', [spare.id]);
  const id = await a('/posts', 'POST', { ...form, draftId: draft.id, revision: saved.revision });
  assert.ok(!(await a('/drafts')).some((d) => d.id === draft.id));
  const post = '/posts/' + id,
    page = '/public' + post;
  const newPost = await a(page);
  assert.equal(newPost.images.length, 2);
  const image = '/community/public/images/' + newPost.coverId;
  const guestPost = await guest(page);
  assert.equal('assetId' in guestPost.images[0], false);
  assert.equal((await guest.raw(image + '/download')).status, 404);
  assert.match((await guest.raw(image + '?thumb=true')).headers.get('content-type'), /image\/jpeg/);
  await guest(page);
  assert.equal((await a(post + '/stats')).views, 1);
  await b(post + '/stats', 'GET', undefined, /仅作者/);
  await b(post, 'PUT', form, /无权/);
  await b(post, 'DELETE', undefined, /无权/);
  await a(post, 'PUT', { ...form, images: form.images.slice(1) }, /只能/);
  await a(post, 'PUT', { ...form, images: form.images.slice().reverse(), allowDownload: true });
  const edited = await a(page);
  assert.equal(edited.images[1].id, newPost.coverId);
  assert.equal(edited.publishedAt, newPost.publishedAt);
  assert.match((await guest.raw(image + '/download')).headers.get('content-disposition'), /attachment/);
  const related = await a('/assets/' + files[0].assetId + '/posts');
  assert.ok(related.some((x) => x.id === id));
  await a.api('/assets/batch', 'POST', { assetIds: [files[0].assetId], action: 'TRASH' }, /发布/);
  await a('/pins', 'PUT', [id]);
  assert.equal((await a('/public/feed?tab=PINS&authorId=' + owner))[0].id, id);
  const list = await a('/public/feed?tab=PROFILE&authorId=' + owner);
  assert.equal(list[0].pinned, true);
  assert.ok(list.length >= 4);
  await a(
    '/pins',
    'PUT',
    list.slice(0, 4).map((x) => x.id),
    /最多/
  );
  await a('/pins', 'PUT', [id, '23001'], /本人/);
  assert.equal((await a('/public/feed?tab=PINS&authorId=' + owner))[0].id, id);
  await a('/pins', 'PUT', []);
  console.log('通过 · 草稿版本、跨账号保护、多图编辑、复用资产的删除保护、置顶限额与回滚');

  const reaction = (kind, active = true) => post + '/reactions?kind=' + kind + '&active=' + active;
  await Promise.all([b(reaction('LIKE'), 'PUT'), b(reaction('LIKE'), 'PUT'), b(reaction('SAVE'), 'PUT')]);
  assert.equal((await a(page)).likeCount, 1);
  assert.equal((await a(page)).saveCount, 1);
  assert.ok((await b('/public/feed?tab=FOLLOWING')).some((p) => p.id === id));
  assert.ok((await b('/public/feed?keyword=测试分享词橘光')).some((p) => p.id === id));
  await a(post, 'PUT', { ...form, showPrompt: false });
  const hidden = await b(page);
  assert.equal(hidden.allowRemix, false);
  assert.equal('prompt' in hidden.images[0], false);
  assert.equal((await b('/public/feed?keyword=测试分享词橘光')).length, 0);
  const options = {
    prompt: '晚霞的颜色',
    modelCode: 'mini',
    aspectRatio: '1:1',
    quality: '1K',
    imageCount: 2,
    remixImageId: newPost.coverId,
  };
  await b.api('/image-tasks/estimate', 'POST', options, /同款/);
  await a(post, 'PUT', { ...form, visibility: 'EXCEPT', excluded: [peer] });
  await b(page, 'GET', undefined, /不可见/);
  await guest(page, 'GET', undefined, /不可见/);
  await third(page);
  assert.equal((await b.raw(image)).status, 404);
  assert.equal((await guest.raw(image)).status, 404);
  assert.equal((await guest.raw(image + '?thumb=true')).status, 404);
  await a(post, 'PUT', { ...form, visibility: 'FRIENDS' });
  await b(page);
  const search = '/public/feed?keyword=' + encodeURIComponent(form.title);
  assert.ok((await b(search)).some((p) => p.id === id));
  assert.ok(!(await third(search)).some((p) => p.id === id));
  assert.ok(!(await b('/public/feed')).some((p) => p.id === id));
  await third(page, 'GET', undefined, /不可见/);
  const viewsBeforeChat = (await a(post + '/stats')).views;
  const card = await a('/chats/' + peer, 'POST', { kind: 'POST', postId: id });
  const summary = async () => (await b('/inbox')).conversations.find((c) => c.peerId === owner);
  assert.equal((await summary()).lastPostTitle, form.title);
  assert.equal(card.postAuthorName, own.nickName);
  assert.equal(card.postAuthorIcon, own.icon);
  assert.equal(card.postImageCount, 2);
  assert.equal((await a(post + '/stats')).views, viewsBeforeChat);
  await a(post, 'PUT', { ...form, visibility: 'SELF' });
  const cardData = (await b('/chats/' + owner)).messages.find((m) => m.id === card.id);
  assert.equal('lastPostTitle' in (await summary()), false);
  for (const field of ['postTitle', 'postId', 'coverId', 'postAuthorName', 'postAuthorIcon', 'postImageCount']) {
    assert.equal(field in cardData, false, field);
  }
  assert.ok(!(await b('/public/feed?tab=SAVE&authorId=' + peer)).some((p) => p.id === id));
  await a(post, 'PUT', form);
  assert.equal((await summary()).lastPostTitle, form.title);
  const forwarded = await a('/chats/' + peer, 'POST', { kind: 'POST', postId: '22005' });
  assert.equal(forwarded.postAuthorName, '陈屿');
  assert.equal(forwarded.postImageCount, 3);
  await a('/messages/' + forwarded.id + '/recall', 'PUT');
  assert.equal('lastPostTitle' in (await summary()), false);
  assert.ok((await b('/public/feed?tab=SAVE&authorId=' + peer)).some((p) => p.id === id));
  await b('/privacy/SAVE', 'PUT', { visibility: 'SELF' });
  await third('/public/feed?tab=SAVE&authorId=' + peer, 'GET', undefined, /隐私/);
  await b('/privacy/SAVE', 'PUT', { visibility: 'PUBLIC' });
  assert.ok((await a('/notices/REACTION')).some((n) => n.postId === id));
  await a('/notices/REACTION/read', 'PUT');
  await a('/notices/FOLLOW');
  await a('/notices/FOLLOW/read', 'PUT');
  assert.equal((await a('/inbox')).reactions, 0);
  console.log('通过 · 四级作品权限、隐藏提示词、旧链接与卡片、互动恢复、通知与历史权限');

  async function generate(client, params, expected = 2) {
    const quote = await client.api('/image-tasks/estimate', 'POST', params);
    const retry = params.action === 'RETRY';
    const url = retry ? '/image-tasks/' + params.sourceTaskId + '/retry' : '/image-tasks';
    const body = { ...(retry ? {} : params), estimateId: quote.estimateId, requestId: crypto.randomUUID() };
    const { taskId } = await client.api(url, 'POST', body);
    assert.equal((await client.api(url, 'POST', body)).taskId, taskId);
    for (let n = 0; n < 100; n++) {
      const result = await client.api('/image-tasks/' + taskId);
      if (result.status > 1 && result.status !== 5) {
        assert.equal(result.status, expected, '任务实际状态 ' + result.status);
        return result;
      }
      await delay(250);
    }
    throw Error('任务未完成');
  }
  const created = await generate(b, options);
  assert.equal(created.images.length, 2);
  const stats = await a(post + '/stats');
  assert.equal(stats.remixCount, 1);
  assert.equal(stats.remixUsers, 1);
  assert.equal(stats.images[0].remixCount, 1);
  await generate(a, options);
  assert.equal((await a(post + '/stats')).remixCount, 1);
  const artist = await login(1);
  const another = { ...options, remixImageId: newPost.images[1].id };
  const failed = await generate(artist, { ...another, prompt: 'V21先失败 天光' }, 3);
  assert.equal((await a(post + '/stats')).remixCount, 1);
  const retry = (task) => generate(artist, { action: 'RETRY', sourceTaskId: task.taskId });
  await retry(failed);
  assert.equal((await a(post + '/stats')).remixCount, 2);
  const partial = await generate(artist, { ...another, prompt: 'V21先部分 晨雾', imageCount: 4 }, 6);
  assert.equal(partial.images.length, 3);
  assert.equal((await a(post + '/stats')).remixCount, 3);
  assert.equal((await retry(partial)).images.length, 1);
  const finalStats = await a(post + '/stats');
  assert.equal(finalStats.remixCount, 3);
  assert.equal(finalStats.remixUsers, 2);
  assert.deepEqual(
    finalStats.images.map((x) => x.remixCount),
    [1, 2]
  );
  console.log('通过 · 同款结算、请求重放、逐图计数、作者排除、首次失败重试及部分成功补图');

  await a(block(peer, true), 'PUT');
  assert.ok((await a('/users/' + owner + '/people?kind=BLOCKS')).some((p) => p.id === peer));
  await b(profile, 'GET', undefined, /不可见/);
  await b('/chats/' + owner, 'POST', { kind: 'TEXT', text: '不应送达' }, /无法向/);
  assert.equal((await a(page)).likeCount, 0);
  assert.equal((await a(page)).saveCount, 0);
  await a(block(peer, false), 'PUT');
  assert.equal((await b(profile)).following, false);
  assert.equal((await b(profile)).followsMe, false);
  assert.equal((await b('/chats/' + owner)).canSend, true);
  assert.equal((await a('/chats/' + peer)).canSend, false);
  await a('/chats/' + peer, 'POST', { kind: 'TEXT', text: '等待对方回复' }, /回复/);
  await b('/chats/' + owner, 'POST', { kind: 'TEXT', text: '收到' });
  await a('/chats/' + peer, 'POST', { kind: 'EMOJI', text: '🌙' });
  await a('/chats/' + peer, 'POST', { kind: 'POST', postId: id });
  assert.equal((await summary()).lastPostTitle, form.title);
  await a(post, 'DELETE');
  assert.equal('lastPostTitle' in (await summary()), false);
  await guest(page, 'GET', undefined, /不可见/);
  assert.ok((await a.api('/assets?size=50')).some((f) => f.assetId === files[0].assetId));
  console.log('通过 · 拉黑、清除互动、解除不恢复、发布删除保留原图');

  const x = await login(18),
    y = await login(4);
  const to = '/chats/31004',
    from = '/chats/31018';
  const receiver = new AbortController();
  const stream = await y.raw('/community/inbox/events', 'GET', undefined, receiver.signal);
  const reader = stream.body.getReader();
  assert.match(new TextDecoder().decode((await reader.read()).value), /ready/);
  const oldText = (await me('/chats/31001')).messages.find((m) => m.senderId === 20001);
  await me('/messages/' + oldText.id + '/recall', 'PUT', undefined, /超过/);
  const first = await x(to, 'POST', { kind: 'TEXT', text: '你好' });
  assert.match(new TextDecoder().decode((await reader.read()).value), /refresh/);
  receiver.abort();
  await x('/messages/' + first.id + '/recall', 'PUT');
  assert.equal((await y(from)).messages[0].text, undefined);
  assert.equal((await x(to)).messages[0].text, '你好');
  await x(to + '?action=HIDE_CLEAR', 'PUT');
  await x(to, 'POST', { kind: 'TEXT', text: '重发' }, /回复/);
  const reply = await y(from, 'POST', { kind: 'EMOJI', text: '👋' });
  await x(to + '?action=MUTE', 'PUT');
  await x(to + '?action=PIN', 'PUT');
  const muted = await x('/inbox');
  assert.equal(muted.conversations[0].muted, true);
  assert.equal(muted.unread, muted.reactions + muted.follows);
  await x(to + '/read?through=' + reply.id, 'PUT');
  const asset = (await x.api('/assets'))[0];
  const assetMsg = await x(to, 'POST', { kind: 'ASSET', assetId: asset.assetId });
  const url = '/community/messages/' + assetMsg.id + '/image';
  assert.equal((await third.raw(url)).status, 404);
  assert.equal((await y.raw(url)).status, 200);
  const fd = new FormData();
  fd.append(
    'file',
    new Blob(
      [fs.readFileSync(path.resolve(__dirname, '../html/ai-creation-credits/imgs/community/coffee.webp'))],
      { type: 'image/webp' }
    ),
    'coffee.webp'
  );
  const photo = await y(from + '/photos', 'POST', fd);
  await x('/messages/' + photo.id, 'DELETE');
  assert.ok(!(await x(to)).messages.some((m) => m.id === photo.id));
  assert.ok((await y(from)).messages.some((m) => m.id === photo.id));
  await x(to + '?action=HIDE', 'PUT');
  assert.ok(!(await x('/inbox')).conversations.some((c) => c.peerId === 31004));
  assert.ok((await x(to)).messages.length);
  await x(to + '?action=CLEAR', 'PUT');
  assert.equal((await x(to)).messages.length, 0);
  assert.ok((await y(from)).messages.length);
  console.log('通过 · SSE、陌生人限制、撤回、表情、免打扰、会话读写、两类图片、删除与清空');

  // 并发争用最后一个草稿位置，成功的写入不超过 100 条。
  const empty = await login(21);
  assert.equal((await empty('/drafts')).length, 0);
  for (let n = 0; n < 99; n++) await empty('/drafts', 'PUT', { title: '草稿' + n });
  const lastDraft = () => empty.raw('/community/drafts', 'PUT', { title: '第100篇' }).then((r) => r.json());
  const results = await Promise.all([lastDraft(), lastDraft()]);
  assert.equal(results.filter((x) => x.success).length, 1);
  assert.match(results.find((x) => !x.success).errorMsg, /已满/);
  const drafts = await empty('/drafts');
  assert.equal(drafts.length, 100);
  await empty(
    '/drafts',
    'DELETE',
    drafts.map((d) => d.id)
  );
  assert.equal((await empty('/drafts')).length, 0);
  const fresh = await generate(me, { prompt: '独立资产测试', imageCount: 1, modelCode: 'mini' });
  const originals = await me.api('/assets?size=50');
  assert.equal(originals[0].assetId, fresh.images[0].assetId);
  const ten = {
    ...form,
    title: '十张作品上限',
    images: originals.slice(0, 10).map((f) => ({ assetId: f.assetId, prompt: '原图练习' })),
  };
  const fullPost = await me('/posts', 'POST', ten);
  assert.equal((await me('/public/posts/' + fullPost)).images.length, 10);
  const linked = await me('/posts', 'POST', { ...ten, title: '复用同一张', images: ten.images.slice(0, 1) });
  const one = { assetIds: [ten.images[0].assetId], action: 'TRASH' };
  await me('/posts/' + fullPost, 'DELETE');
  await me.api('/assets/batch', 'POST', one, /发布/);
  await me('/posts/' + linked, 'DELETE');
  const draftOnly = await me('/drafts', 'PUT', ten);
  await me.api('/assets/batch', 'POST', one);
  const stillSaved = await me('/drafts', 'PUT', {
    ...ten,
    draftId: draftOnly.id,
    revision: draftOnly.revision,
  });
  await me('/posts', 'POST', { ...ten, draftId: draftOnly.id, revision: stillSaved.revision }, /失效/);
  assert.ok((await me('/drafts')).some((d) => d.id === draftOnly.id));
  await me.api('/assets/batch', 'POST', { ...one, action: 'RESTORE' });
  await me('/drafts', 'DELETE', [draftOnly.id]);
  console.log('通过 · 草稿并发上限、批量删除、10 张作品、多处引用保护、草稿失效与资产恢复');
  console.log('社区接口测试通过，共 ' + requests + ' 次 HTTP 请求，覆盖 ' + routes.size + ' 个社区路由');
  if (process.env.ZX_ROUTES) fs.writeFileSync(process.env.ZX_ROUTES, [...routes].sort().join('\n') + '\n');
}
run().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
