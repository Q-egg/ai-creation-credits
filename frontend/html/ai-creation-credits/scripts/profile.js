import { api, plans, user, pretty, profile } from './store.js';
import { avatar, photos } from './visuals.js';
import { status, perks, inspectOrder } from './wallet.js';
import { detail } from './history.js';
import {
  $,
  el,
  modal,
  I,
  esc,
  n,
  money,
  b,
  pic,
  loadImages,
  button,
  tabs,
  facts,
  empty,
  date,
  displayName,
  toast,
  popup,
  filter,
  filterMenu,
  dialog,
  close,
  draw,
} from './ui.js';
let profileTab = 0;
const currentTab = () => profileTab;
function enterProfile(i, restoring) {
  profileTab = i;
  if (!restoring) ledgerFilter = orderFilter = orderKind = 0;
}

let ledgerFilter = 0,
  orderFilter = 0,
  orderKind = 0,
  editPic = '';
const ledgerNames = ['全部明细', '收入', '支出'],
  orderNames = ['全部状态', ...status],
  kindNames = ['全部订单', '点数充值', '会员套餐'];
function accountPage() {
  const u = user,
    member = plans[u.member];
  return `<div class="profile-wrap account-wrap">
  <div class="account-intro">
    ${button('profile', pic(u.avatar, '头像') + '<strong>' + displayName(u.nick) + '</strong>' + I.forward)}
    ${button('privacy', I.lock + '隐私设置', 'line')}
  </div>
 <div class="profile-bar row">${tabs('profileTab', ['点数明细', '会员权益', '订单记录', '账号安全'], profileTab)}
 <div class="flex">${profileTab === 0 ? filter('ledgerFilter', ledgerNames[ledgerFilter]) : profileTab === 2 ? filter('orderKind', kindNames[orderKind]) + '<span class="divider"></span>' + filter('orderFilter', orderNames[orderFilter]) : ''}</div></div>
 ${
   profileTab === 0
     ? ledgerList()
     : profileTab === 1
       ? `<div class="rights">${pic('spring/mist-lake')}<div class="grow"><h3>${member ? esc(member.name) : '普通用户'}</h3><p class="dim">${member ? perks[u.member] + ' · 有效期至 ' + date(u.expiry) : '当前可以使用 Mini 和 Normal 模型，支持 1K 画质。'}</p></div>${button('membership', member ? '管理会员' : '查看套餐', 'solid')}</div>
 <div class="padded">${facts([
   ['可用点数', n(u.balance) + ' 点'],
   ['主页置顶', (member?.pinLimit || 3) + ' 篇'],
   ['每月赠点', member ? n(member.points) + ' 点' : '未开通会员'],
   ...u.orders
     .filter((o) => o.deferred && o.status === 1)
     .reverse()
     .map((o) => ['预约套餐', esc(o.title) + ' · ' + (o.start ? date(o.start) : '新周期') + ' 生效']),
 ])}</div>${button('compare', '查看权益对比' + I.forward, 'plain chev')}`
       : profileTab === 2
         ? orderList()
         : `<div class="activity-list">${accountRow('user', '绑定手机', esc(user.maskedPhone || '未绑定'), '', '')}${accountRow('lock', '登录密码', user.hasPassword ? '已设置，可通过手机号重置' : '设置后可使用手机号和密码登录', 'accountPass', user.hasPassword ? '重置密码' : '设置密码')}${accountRow('exit', '当前账号', esc(u.nick), 'login', '切换账号')}</div>`
 }</div>`;
}
function accountRow(ic, title, text, act, label) {
  return `<div class="transaction"><span class="tx-pic">${I[ic]}</span><div class="tx-label"><strong>${title}</strong><span class="dim clip">${text}</span></div>${act ? button(act, label, 'line') : ''}</div>`;
}
function ledgerList() {
  const items = user.ledger
    .map((l, i) => {
      const balance = l.after;
      if (ledgerFilter && (ledgerFilter === 1) !== l.points > 0) return '';
      return button(
        'ledgerItem',
        `<span class="tx-pic">${l.img ? pic(l.img) : I[l.ic]}</span><span class="tx-label"><strong class="clip">${esc(l.title)}${l.name ? ' · ' + esc(l.name) : ''}</strong><span class="dim">${pretty(l.time)}</span></span>
 <span class="tx-value">${b((l.points > 0 ? '+' : '−') + n(Math.abs(l.points)), l.points > 0 ? 'plus' : '')}<small>余额 ${n(balance)}</small></span><span class="tx-jump">${I.forward}</span>`,
        'transaction',
        i
      );
    })
    .join('');
  return `<div class="activity-list">${items || empty('receipt', '暂无相关明细')}</div>`;
}
function ledgerItem(i) {
  const item = user.ledger[i];
  if (item.order) return inspectOrder(item.order);
  if (item.task != null) return detail(item.task);
  const after = item.after;
  dialog(
    'flow',
    esc(item.title),
    facts([
      ['来源', esc(item.name || item.title)],
      ['变动时间', pretty(item.time)],
      ['点数变化', (item.points > 0 ? '+' : '') + n(item.points) + ' 点'],
      ['变动后余额', n(after) + ' 点'],
    ]),
    button('close', '完成', 'black')
  );
}
function orderList() {
  const rows = user.orders
    .map((o) => {
      if (
        (orderFilter && orderFilter !== o.status + 1) ||
        (orderKind && orderKind !== (o.plan == null ? 1 : 2))
      )
        return '';
      return button(
        'order',
        `<span class="tx-pic">${I[o.plan == null ? 'money' : 'order']}</span><span class="tx-label"><strong>${esc(o.title)} · ${n(o.points)} 点</strong><small>${pretty(o.time)}</small></span><span class="tx-value">${b(money(o.fee))}<small class="${o.status === 0 ? 'plus' : ''}">${o.deferred && o.status === 1 ? '已预约' : status[o.status]}</small></span><span class="tx-jump">${I.forward}</span>`,
        'transaction',
        o.id
      );
    })
    .join('');
  return `<div class="activity-list">${rows || empty('order', '暂无相关订单', button('wallet', '去充值', 'pill'))}</div>`;
}
const profilePics = [
  avatar,
  'spring/alpine-dawn',
  'spring/spring-meadow',
  'spring/canal-blossom',
  'spring/moonlit-ridge',
];
const coverPics = [
  'spring/alpine-dawn',
  'spring/mist-lake',
  'spring/canal-blossom',
  'spring/spring-meadow',
  'redesign/salt-arch',
  'spring/moonlit-ridge',
  'alpine',
];
function pictureChoices(list, act, active) {
  return list
    .map((p, i) => button(act, pic(p, '选项 ' + (i + 1)), '', p, `aria-pressed="${active === p}"`))
    .join('');
}
function cover() {
  dialog(
    'cover',
    '更换封面',
    `<div class="coverchoices">${pictureChoices(coverPics, 'useCover', user.cover)}</div>`
  );
}
function editProfile() {
  editPic = user.avatar;
  dialog(
    'edit',
    '编辑资料',
    `<div class="formrow">头像<div class="avatars">${pictureChoices(profilePics, 'pickAvatar', editPic)}</div></div>
 <label class="formrow">昵称<input id="nick" value="${esc(user.nick)}" maxlength="32" placeholder="输入昵称"></label>
 <label class="formrow">简介<textarea id="bio" maxlength="128" rows="3" placeholder="写几句介绍自己吧">${esc(user.bio)}</textarea></label>
 <label class="formrow">城市<input id="city" maxlength="64" value="${esc(user.city)}" placeholder="填写城市"></label>
 <label class="formrow">性别<select id="gender">${['', '女', '男'].map((v) => `<option value="${v}" ${user.gender === v ? 'selected' : ''}>${v || '不填写'}</option>`).join('')}</select></label>
 <label class="formrow">生日<input id="birthday" type="date" min="1000-01-01" max="9999-12-31" value="${esc(user.birthday)}"></label>
 <p id="formError" class="warn" role="alert"></p>`,
    button('close', '取消', 'pill') + button('save', '保存', 'solid'),
    'profile-dialog'
  );
}

async function setProfile(changes) {
  await api('/user/me', 'PATCH', changes);
  await profile();
  close();
  draw();
  window.app.refreshIdentity();
  toast('资料已保存');
}
async function save() {
  if (!el('nick').value.trim()) {
    el('formError').textContent = '请填写昵称';
    el('nick').focus();
    return;
  }
  if (!el('birthday').checkValidity()) {
    el('formError').textContent = '请填写正确的日期';
    return;
  }
  const value = (k) => el(k).value.trim();
  try {
    await setProfile({
      nickName: value('nick'),
      ...(editPic === user.avatar ? {} : { icon: photos[editPic] }),
      city: value('city'),
      introduce: value('bio'),
      gender: value('gender') ? value('gender') === '女' : null,
      birthday: value('birthday') || null,
    });
  } catch (e) {
    if (el('formError')) el('formError').textContent = e.message;
  }
}
const profileActions = {
  profileTab(v) {
    profileTab = +v;
    draw();
  },
  profileMenu(v, node) {
    popup(
      node,
      button('edit', I.edit + '编辑资料') +
        button('account', I.order + '账户中心') +
        button('privacy', I.lock + '隐私设置') +
        button('login', I.user + '切换账号') +
        '<hr>' +
        button('logout', I.exit + '退出登录')
    );
  },
  edit: editProfile,
  cover,
  useCover: (v) => setProfile({ cover: photos[v] }),
  pickAvatar(v) {
    editPic = v;
    $('.avatars').innerHTML = pictureChoices(profilePics, 'pickAvatar', v);
    loadImages(modal);
  },
  save,
  ledgerFilter: (v, node) => filterMenu(node, 'setLedger', ledgerNames, ledgerFilter),
  setLedger(v) {
    ledgerFilter = +v;
    draw();
  },
  ledgerItem,
  orderFilter: (v, node) => filterMenu(node, 'setOrder', orderNames, orderFilter),
  orderKind: (v, node) => filterMenu(node, 'setKind', kindNames, orderKind),
  setOrder(v) {
    orderFilter = +v;
    draw();
  },
  setKind(v) {
    orderKind = +v;
    draw();
  },
};

export { accountPage, profileActions, enterProfile, currentTab, editProfile };
