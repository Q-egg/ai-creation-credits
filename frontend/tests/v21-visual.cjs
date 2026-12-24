// 在隔离的本地站点检查新页面的可达性和布局。ZX_VIEWS 可选保存截图。
const { chromium } = require('playwright');
const path = require('node:path');
const fs = require('node:fs');
const assert = require('node:assert/strict');
const host = 'http://127.0.0.1:18080/';
const sizes = [
  [1540, 962],
  [1024, 768],
  [1280, 720],
  [1366, 768],
  [1440, 900],
  [1710, 1060],
  [1920, 1080],
  [390, 844],
];
const failures = [];
const output = process.env.ZX_VIEWS;
const find = (p, s) => p.locator(s).first();

async function check(page, root, label, controls) {
  const width = page.viewportSize().width;
  await root.evaluate(() => document.fonts.ready);
  await root.waitForFunction(() => {
    const visible = document.querySelectorAll(
      '.tile-cover img, .shared-post img, #photo, .landscape img, .compose-preview img'
    );
    return [...visible].every((img) => {
      const r = img.getBoundingClientRect();
      if (
        !r.width ||
        !r.height ||
        r.top >= innerHeight ||
        r.bottom <= 0 ||
        r.right <= 0 ||
        r.left >= innerWidth
      )
        return true;
      return img.complete && img.naturalWidth > 0;
    });
  });
  await page.waitForTimeout(140);
  const result = await root.evaluate((controls) => {
    const problems = [];
    if (document.documentElement.scrollWidth > innerWidth + 1)
      problems.push('横向溢出 ' + document.documentElement.scrollWidth);
    const inside = (r) =>
      r.width > 0 &&
      r.height > 0 &&
      r.left >= -1 &&
      r.right <= innerWidth + 1 &&
      r.y >= -1 &&
      r.bottom <= innerHeight + 1;
    for (const selector of controls) {
      const el = document.querySelector(selector);
      if (!el) {
        problems.push('缺少 ' + selector);
        continue;
      }
      const r = el.getBoundingClientRect();
      if (!inside(r))
        problems.push(selector + ' 出界 ' + [r.left, r.top, r.right, r.bottom].map(Math.round).join(','));
      else if (!el.contains(document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2)))
        problems.push(selector + ' 被遮挡');
    }
    for (const img of document.querySelectorAll('img[src]')) {
      if (img.complete && !img.naturalWidth && inside(img.getBoundingClientRect()))
        problems.push('加载失败 ' + img.alt);
    }
    return problems;
  }, controls);
  if (result.length) failures.push([width, label, result]);
  if (output)
    await page.screenshot({
      path: path.join(output, width + '-' + label + '.jpg'),
      quality: 90,
      animations: 'disabled',
    });
}

async function layout(browser, width, height) {
  const page = await browser.newPage({
    viewport: { width, height },
    locale: 'zh-CN',
    timezoneId: 'Asia/Shanghai',
  });
  page.setDefaultTimeout(9000);
  page.on('pageerror', (e) => failures.push([width, e.message]));
  page.on('response', (r) => {
    if (r.status() >= 400) failures.push([width, r.status(), r.url()]);
  });
  await page.goto(host + '#home');
  const home = page.frameLocator('iframe[src="home.html"]');
  await find(home, '[data-work^=p] img[data-src][src]').waitFor();
  const doc = page.frames().find((f) => f.url().endsWith('/home.html'));
  await check(page, doc, '发现', [
    '#search',
    '#refreshFeed',
    '[data-tab=DISCOVER]',
    '[data-tab=FOLLOWING]',
    '.work-tile .tile-like',
  ]);
  await doc.evaluate(() => scrollTo(0, document.documentElement.scrollHeight));
  await doc.waitForFunction(() => window.feedPosition().pages > 1);
  await doc.evaluate(() => scrollTo(0, innerHeight + 1));
  await home.locator('#backToTop').waitFor();
  await check(page, doc, '首页悬浮按钮', ['#backToTop', '#refreshFeed']);
  await home.locator('#backToTop').click();
  await doc.waitForFunction(() => scrollY === 0);
  await home.locator('#search').focus();
  await find(home, '#suggestions .trending').waitFor();
  await home.locator('#search').press('Escape');
  await home.locator('[data-tab=FOLLOWING]').click();
  await find(home, '#creators [data-creator]').waitFor();
  await check(page, doc, '关注', ['#creators [data-creator]']);
  await page.goto(host + '#post/22005');
  await find(home, '#work[open]').waitFor();
  await check(page, doc, '作品', ['#authorLink', '#create', '#shareWork', '.dismiss']);
  await home.locator('#authorLink').click();
  await find(page, '.member-page [data-work]').waitFor();
  await check(page, page, '作者', [
    '#top [aria-label="返回笔记"]',
    '#publicNo',
    '#sendDirect',
    '#profileMore',
    '.personal-actions [data-follow]',
  ]);
  await page.getByRole('button', { name: '返回笔记' }).click();
  await find(home, '#work[open]').waitFor();
  assert.equal(await home.locator('#worktitle').innerText(), '下雨的夜晚，适合拍一部电影');
  await home.locator('.dismiss').click();
  await page.goto(host + '#profile');
  await find(page, '.draft-entry').waitFor();
  assert.equal(await page.locator('[data-act=profileBack]').count(), 0);
  await check(page, page, '主页', ['#publicNo', '#pinManage', '[data-section=HISTORY]']);
  await page.locator('.draft-entry').click();
  await find(page, '[data-draft]:has(img)').click();
  await find(page, '.publisher').waitFor();
  const controls = ['#publishNow', '#saveDraft', '.publisher [data-dismiss]'];
  if (width >= 1024) controls.push('#postScope', '#allowDownload');
  await check(page, page, '发布', controls);
  const category = page.locator('#postCategory');
  await category.focus();
  assert.equal(await category.evaluate((el) => getComputedStyle(el).outlineStyle), 'none');
  await page.locator('#postScope').scrollIntoViewIfNeeded();
  const scopeY = async () => (await page.locator('#postScope').boundingBox()).y;
  const before = await scopeY();
  await page.locator('#postScope').click();
  await find(page, '[data-scope=PUBLIC]').waitFor();
  assert.ok(await page.locator('.publisher[open]').isVisible());
  assert.ok(await page.locator('.compose-preview').isVisible());
  assert.equal(await scopeY(), before);
  await check(page, page, '谁可以看', ['[data-scope=PUBLIC]', '[data-scope=EXCEPT]']);
  await page.keyboard.press('Escape');
  await page.locator('[data-scope=PUBLIC]').waitFor({ state: 'hidden' });
  assert.equal(await scopeY(), before);
  await page.locator('.publisher [data-dismiss]').click();
  const row = '[data-thread="31005"]';
  const list = ['#contactQuery', '[data-thread=PRIVATE]', '[data-thread=REACTION]', '[data-thread=FOLLOW]', row];
  await page.goto(host + '#messages');
  await find(page, row).waitFor();
  assert.equal(await page.locator('#chatPanel').isVisible(), false);
  assert.equal(await page.locator('#top .credit').count(), 0);
  await check(page, page, '消息列表', list);
  await page.locator(row).click();
  await find(page, '#writeMessage').waitFor();
  await page.waitForTimeout(250);
  assert.equal(await page.locator('#contacts').isVisible(), width > 760);
  const chat = ['#backToList', '#chatMenu', '#writeMessage', '#sendMessage'];
  await check(page, page, '消息', width > 760 ? [...list, ...chat] : chat);
  await page.locator('#backToList').click();
  assert.equal(await page.locator('#chatPanel').isVisible(), false);
  assert.equal(await page.locator(row).isVisible(), true);
  assert.equal(new URL(page.url()).hash, '#messages');
  await page.close();
}

async function run() {
  const session = await (await fetch(host + 'api/user/experience', { method: 'POST' })).json();
  const check = await fetch(host + 'api/v2-test', { headers: { authorization: session.data } });
  assert.equal((await check.json()).mode, 'zx-v2-test');
  if (output) fs.mkdirSync(output, { recursive: true });
  const browser = await chromium.launch({
    headless: true,
    executablePath: process.env.CHROME || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  });
  try {
    for (const [w, h] of sizes) {
      await layout(browser, w, h);
      console.log('已检查 ' + w + ' × ' + h);
    }
    assert.deepEqual(failures, []);
    console.log('通过 · 8 个视口，发现、首页悬浮按钮、关注、作品、作者、主页、发布、谁可以看、消息列表和对话共 80 组布局');
  } finally {
    await browser.close();
  }
}
run().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
