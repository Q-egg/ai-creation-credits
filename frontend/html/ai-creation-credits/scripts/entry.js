// 双击文件或通过 IDEA 预览时使用项目 Nginx，确保模块与 /api 同源。
if (window.top === window) {
  const file = location.pathname.split('/').pop();
  const section = ['home.html', 'studio.html', 'assets.html', 'events.html'].includes(file)
    ? '#' + file.split('.')[0]
    : '';
  const local =
    location.protocol === 'file:' ||
    (['localhost', '127.0.0.1'].includes(location.hostname) && location.port === '63342');
  if (local) location.replace('http://127.0.0.1:8080/' + (section || location.hash));
  else if (section) location.replace('./' + section);
}
