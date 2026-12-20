// 生命周期切换只由隔离运行脚本在临时库中做。按用户接口的实际返回核对顺序。
const assert = require('node:assert/strict');
const host = 'http://127.0.0.1:18080/api';
const expected = Number(process.argv[2]);
const title = (n) => '置顶测试' + n;
let session;
async function call(path, method = 'GET', body) {
  const result = await fetch(host + path, {
    method,
    body: body && JSON.stringify(body),
    headers: { authorization: session || '', 'Content-Type': 'application/json' },
  });
  assert.equal(result.status, 200, path);
  const response = await result.json();
  assert.equal(response.success, true, path + ' ' + response.errorMsg);
  return response.data;
}

async function run() {
  session = await call('/user/login', 'POST', { phone: '13988000005', password: 'zaoxiang' });
  const marker = await fetch(host + '/v2-test', { headers: { authorization: session } });
  assert.equal((await marker.json()).mode, 'zx-v2-test');
  const me = await call('/community/public/users/31005');
  const feed = async (tab) => {
    const path = '/community/public/feed?authorId=31005&tab=' + tab + '&size=50&current=';
    return [...(await call(path + 1)), ...(await call(path + 2))];
  };
  if (process.argv[3] === 'prepare') {
    const [asset] = await call('/assets');
    const ids = [];
    for (let i = 1; i <= 80; i++) {
      ids.push(
        await call('/community/posts', 'POST', {
          title: title(i),
          category: '风景自然',
          visibility: 'SELF',
          images: [{ assetId: asset.assetId, prompt: '造相置顶排序测试' }],
        })
      );
    }
    // 置顶顺序刻意与正常倒序相反。
    await call('/community/pins', 'PUT', ids);
  }
  assert.equal(me.pinLimit, expected);
  const saved = await feed('PINS');
  assert.equal(saved.length, 80);
  assert.deepEqual(
    saved.map((p) => p.title),
    Array.from({ length: 80 }, (_, i) => title(i + 1))
  );
  const active = await feed('PROFILE');
  assert.deepEqual(
    active.filter((x) => x.pinned).map((x) => x.id),
    saved.slice(0, expected).map((x) => x.id)
  );
  assert.ok(active.slice(0, Math.min(expected, 80)).every((x) => x.pinned));
  if (expected < 80) assert.equal(active[expected].title, title(80));
  console.log(
    '通过 · 会员置顶已保存 80 篇，上限 ' + expected + '，实际生效 ' + Math.min(80, expected) + ' 篇'
  );
}
run().catch((err) => {
  console.error(err);
  process.exitCode = 1;
});
