import { api, user, content } from './store.js';
import { session, logout } from './api.js';
import { shortcut } from './visuals.js';
import {
  $,
  el,
  modal,
  I,
  esc,
  n,
  pic,
  button,
  round,
  openDialog,
  close,
  route,
  draw,
  loadImages,
  toast,
} from './ui.js';

let authMode = 0,
  phoneEntry = '',
  loginArt = 0;
const loginArts = ['redesign/summer-coast', 'spring/blossom-portrait', 'spring/mist-lake'];

const authorNames = [
  '夏日放映室',
  '柚子',
  '山水之间',
  '北纬 29 度',
  '小周同学',
  '晚风',
  '梦的房间',
  '栗子散步',
  '白昼',
  '晚樱',
];
function authHeader() {
  return (
    `<div class="search"><span class="dim grow">搜索作品、风格或提示词</span>${button('login', I.loupe, 'submit')}</div>` +
    button('login', '登录', 'solid public-button')
  );
}
function authBackdrop() {
  const assets = content
    .filter((c) => c.style.asset)
    .sort((a, b) => a.style.asset.position - b.style.asset.position)
    .map((c) => [c.style.asset.title || c.title, null, null, [c.key], null, c.style.asset.aspect]);
  const cols = [
    [1, 9, 14, 2],
    [10, 6, 3, 17],
    [23, 16, 19, 24],
    [4, 0, 22, 18],
    [5, 11, 7, 12],
  ];
  return `<div class="public-feed" inert><div class="public-nav">${['推荐', '人像', '插画', '摄影', '风景', '动漫', '建筑', '创意', '艺术'].map((x) => `<span>${x}</span>`).join('')}</div><div class="public-grid">${cols
    .map(
      (col) =>
        '<section>' +
        col
          .filter((i) => assets[i])
          .map(
            (i) =>
              `<article><img data-pic="${assets[i][3][0]}" alt="" style="aspect-ratio:1/${assets[i][5]}"><h4>${esc(assets[i][0])}</h4><p>${pic(assets[(i + 7) % Math.min(24, assets.length)][3][0])}${authorNames[i % 10]}${I.blankheart}${n(53 * i + 121)}</p></article>`
          )
          .join('') +
        '</section>'
    )
    .join('')}</div></div>`;
}
const maskedPassword = (id, title) =>
  `<label class="input-pill"><input id="${id}" aria-label="${title}" type="password" autocomplete="off" placeholder="${title}" maxlength="${authMode === 1 ? 128 : 20}">${round('showPwd', 'shut', '显示密码', id)}</label>`;
function startAuth(mode = 0, retain = false) {
  const restored = sessionStorage.getItem('zx.pendingLogin');
  if (restored) {
    mode = 1;
    sessionStorage.removeItem('zx.pendingLogin');
  }
  const setup = mode === 3,
    reset = mode === 2,
    password = mode === 1;
  phoneEntry = retain ? el('phone')?.value || phoneEntry : '';
  if (restored) phoneEntry = restored;
  authMode = mode;
  const phoneField = `<label class="input-pill"><span class="tel-code">+86</span><input id="phone" aria-label="手机号" maxlength="${password ? 32 : 11}" autocomplete="username" inputmode="${password ? 'text' : 'numeric'}" placeholder="输入演示手机号" value="${esc(phoneEntry)}"></label>`;
  const otp = `<div class="input-pill"><input id="sms" aria-label="验证码" maxlength="6" autocomplete="off" inputmode="numeric" placeholder="输入验证码">${button('getCode', '获取验证码', 'text-action')}</div>`;
  const authTitle = ['手机号登录', '密码登录', '重置密码', '设置密码'][mode];
  openDialog(
    'auth',
    `<div class="auth-body">
 <div class="login-image">${authImage()}</div>
 <div class="auth-content">${round('close', 'x', '关闭', '', 'float-close')}
 <h2 id="modalTitle">${authTitle}</h2>
 <div class="auth-form">${setup ? '' : phoneField}${setup || password ? '' : otp}${mode ? maskedPassword('pass', password ? '输入密码' : '新密码，6 至 20 位') : ''}${reset || setup ? maskedPassword('confirmPass', '再次输入新密码') : ''}</div>
 <div class="auth-hint" id="authHint" role="status">${restored ? '密码已重置，请重新登录' : password ? '体验账号 13800000000，密码 zaoxiang' : ''}</div>
 ${button('loginNow', reset || setup ? '确认保存' : '登录', 'solid')}
 ${!reset && !setup ? `<div class="switch">${button('authMode', password ? '验证码登录' : '密码登录', '', password ? 0 : 1)}${password ? '<i class="divider"></i>' + button('authMode', '忘记密码', '', 2) : ''}<i class="divider"></i>${button('demoLogin', '体验登录')}</div><p class="auto-register">${password ? '首次使用请通过验证码登录' : '未注册的手机号验证后自动注册，赠 100 点'}</p>` : reset && route.view === 'login' ? button('authMode', '返回登录', 'guest', 1) : ''}</div></div>`,
    'auth'
  );
}
function authImage() {
  return (
    pic(loginArts[loginArt], '造相示例作品') +
    `<div class="small-brand">${shortcut.replaceAll('brand', 'login-brand')}<span>造相</span></div><div class="dots">${loginArts.map((_, i) => button('authPic', '', '', i, `aria-label="封面 ${i + 1}" aria-pressed="${loginArt === i}"`)).join('')}</div>`
  );
}
function changePic(i) {
  loginArt = i;
  $('.login-image').innerHTML = authImage();
  loadImages(modal);
}
function authError(t) {
  if (!el('authHint')) return;
  el('authHint').innerHTML = `<span class="err">${esc(t)}</span>`;
}
const validPhone = (p) => /^1[3-9]\d{9}$/.test(p);

const sent = new Map();
function updateOtp() {
  if (!el('sms')) return;
  const remaining = Math.ceil(((sent.get(el('phone').value) || 0) - Date.now()) / 1000);
  const b = $('[data-act="getCode"]');
  b.disabled = remaining > 0;
  b.textContent = b.disabled ? remaining + 's 后重发' : '获取验证码';
}
async function sms() {
  const phone = el('phone').value;
  if (!validPhone(phone)) return authError('请输入 11 位手机号');
  try {
    await api('/user/code?phone=' + phone, 'POST');
    sent.set(phone, Date.now() + 60000);
    if (el('authHint')) el('authHint').textContent = '验证码有效期 2 分钟，本地调试码见后端控制台';
    updateOtp();
  } catch (e) {
    authError(e.message);
  }
}
function enter(token, page) {
  session(token);
  location.replace('#' + page);
  location.reload();
}
async function submitAuth() {
  const phone = el('phone')?.value || '',
    code = el('sms')?.value,
    password = el('pass')?.value;
  if (authMode === 1 && phone.trim() === 'admin') {
    try {
      const ticket = await api('/auth/console/tickets', 'POST', { account: 'admin', password });
      const target = new URL('/', location.origin);
      target.port = '8082';
      target.hash = new URLSearchParams({ ticket }).toString();
      location.replace(target);
    } catch (err) {
      authError(err.message);
    }
    return;
  }
  if (authMode !== 3 && !validPhone(phone)) return authError('请输入正确的手机号');
  if (code !== undefined && !/^\d{6}$/.test(code)) return authError('请输入 6 位验证码');
  if (authMode >= 2) {
    if (password.trim().length < 6 || password.length > 20) return authError('密码长度应为 6 至 20 位');
    if (password !== el('confirmPass').value) return authError('两次输入的密码不一致');
  }
  try {
    if (authMode <= 1) {
      const token = await api('/user/login', 'POST', authMode ? { phone, password } : { phone, code });
      return enter(token, 'profile');
    }
    if (authMode === 3) {
      await api('/user/password', 'POST', { password });
      user.hasPassword = true;
      close();
      draw();
      toast('已设置登录密码');
      return;
    }
    await api('/user/password/reset', 'POST', { phone, code, password });
    session(null);
    sessionStorage.setItem('zx.pendingLogin', phone);
    location.replace('#login');
    location.reload();
  } catch (e) {
    authError(e.message);
  }
}
const authActions = {
  accountPass: () => startAuth(user.hasPassword ? 2 : 3),
  authMode: (v) => startAuth(+v, true),
  authPic: (v) => changePic(+v),
  getCode: sms,
  loginNow: submitAuth,
  async demoLogin() {
    try {
      enter(await api('/user/experience', 'POST'), 'profile');
    } catch (e) {
      authError(e.message);
    }
  },
  showPwd(v, node) {
    const input = el(v),
      visible = input.type === 'password';
    input.type = visible ? 'text' : 'password';
    node.innerHTML = visible ? I.eye : I.shut;
    node.title = visible ? '隐藏密码' : '显示密码';
    node.setAttribute('aria-label', node.title);
  },
  async logout() {
    await logout();
    location.replace('#login');
    location.reload();
  },
};
setInterval(updateOtp, 1000);

export { authActions, authHeader, authBackdrop, startAuth, updateOtp };
