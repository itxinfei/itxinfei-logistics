/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics.git
 * 描述：演示站公众号口令门禁（一期固定口令版，纯前端实现，仅挡普通访客；二期可替换为 hub/demo-gate 公共 SDK 的 B1 服务端校验）
 * 说明：统一访问码 itxinfei 写在前端 JS 中，F12 可见，不具备真正保密性，禁止存放任何敏感信息。
 *      各站可用 <script data-demo-code="xxx"> 覆盖默认码；公众号关键词自动回复统一回 itxinfei。
 *      维护：源文件为 itxinfei-logistics-admin-ui-vue3/scripts/demo-gate/demo-auth.js，改完执行 scripts/demo-gate/apply.ps1 同步到 docs/demo/admin。
 * 2026-12-08 新增 · 链接带码自动放行：?code=itxinfei（短写法 ?k=）点开即过门禁，参数自动从地址栏抹掉；
 *      仅本地固定码模式生效，码不匹配照常弹门禁；大小写不敏感。
 */
(function () {
  'use strict';

  // ===== 配置：优先读取 <script data-*>，缺省回退到 itxinfei-logistics / 统一码 itxinfei =====
  var current = document.currentScript || document.querySelector('script[data-demo-project]');
  var dataset = (current && current.dataset) || {};
  var PROJECT = String(dataset.demoProject || 'itxinfei-logistics').toLowerCase();
  var QR_SRC = dataset.demoQrcode || './images/qrcode/mp-account-qrcode.jpg';
   // 二维码内联（320×320 GIF，data URI）：门禁只依赖一个脚本请求，网络抖动也不会出现空白二维码
   var QR_DATA = 'data:image/gif;base64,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';
  var SITE_TITLE = dataset.demoTitle || '心飞系列演示';
  var MP_NAME = dataset.demoMpName || '心飞为你飞';
  var CODE = String(dataset.demoCode || 'itxinfei').trim(); // 全站统一演示口令，可被 data-demo-code 覆盖
  var TTL_MS = 12 * 60 * 60 * 1000; // 网页会话有效期 12 小时

  var STORAGE_KEY = 'xinfei:demo:gate:' + PROJECT;

  function readSession() {
    try {
      var raw = localStorage.getItem(STORAGE_KEY);
      if (!raw) return null;
      var s = JSON.parse(raw);
      if (!s || !s.exp || s.exp <= Date.now()) {
        localStorage.removeItem(STORAGE_KEY);
        return null;
      }
      return s;
    } catch (e) {
      return null;
    }
  }

  function verifyCode(input) {
    return String(input || '').trim().toLowerCase() === CODE.toLowerCase();
  }

  // ===== URL 带码自动放行（2026-12-08）=====
  // 公众号回复里的演示链接带 ?code=itxinfei（短写法 ?k=itxinfei），点开即自动通过门禁，
  // 不用再复制粘贴。命中后写 12h 会话、把参数从地址栏抹掉，然后直接放行（不 reload），
  // 隐私模式写不了 localStorage 时本次页面也能进；码不匹配按普通访问照常弹门禁。
  function urlCode() {
    try {
      var q = new URLSearchParams(location.search);
      var v = q.get('code') || q.get('k') || '';
      if (!v && location.hash) {
        var i = location.hash.indexOf('?');
        if (i > -1) {
          var hq = new URLSearchParams(location.hash.slice(i + 1));
          v = hq.get('code') || hq.get('k') || '';
        }
      }
      return v;
    } catch (e) { return ''; }
  }

  function stripUrlCode() {
    try {
      if (!window.history || !history.replaceState) return;
      var u = new URL(location.href);
      u.searchParams.delete('code');
      u.searchParams.delete('k');
      var i = u.hash.indexOf('?');
      if (i > -1) {
        var hq = new URLSearchParams(u.hash.slice(i + 1));
        hq.delete('code');
        hq.delete('k');
        var rest = hq.toString();
        u.hash = u.hash.slice(0, i) + (rest ? '?' + rest : '');
      }
      history.replaceState(history.state, '', u.pathname + u.search + u.hash);
    } catch (e) { /* 不支持时保留原地址，不影响放行 */ }
  }

  function unlockFromUrl() {
    var v = urlCode();
    if (!v) return false;
    stripUrlCode();
    if (!verifyCode(v)) return false;
    var now = Date.now();
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify({
        token: 'url-' + now.toString(36) + '-' + Math.random().toString(36).slice(2, 10),
        project: PROJECT,
        loginAt: now,
        exp: now + TTL_MS
      }));
    } catch (e) { /* 隐私模式等无法写存储时，本次页面仍放行 */ }
    return true;
  }

  // 会话有效，或链接自带正确访问码：不注入任何 UI，直接放行让宿主应用挂载
  var fromUrl = unlockFromUrl();
  if (readSession() || fromUrl) return;

  // 解析二维码为绝对地址（相对当前脚本，避免页面无尾斜杠时解析偏差）
  var qrSrc = QR_DATA || QR_SRC;
  try {
    if (!QR_DATA && current && current.src) qrSrc = new URL(QR_SRC, current.src).href;
  } catch (e) { /* 保留相对路径 */ }

  var root = document.documentElement;
  root.classList.add('da-locked');

  var style = document.createElement('style');
  style.textContent = [
    'html.da-locked,html.da-locked body{overflow:hidden;}',
    '.da-mask{position:fixed;inset:0;z-index:2147483647;overflow-y:auto;overflow-x:hidden;display:flex;justify-content:center;padding:24px 16px;box-sizing:border-box;background:rgba(15,23,42,.14);-webkit-backdrop-filter:blur(2px) saturate(104%);backdrop-filter:blur(2px) saturate(104%);font-family:"Noto Sans SC", -apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC", "Microsoft YaHei", system-ui, sans-serif;}',
    '.da-mask--boot{background:#f4f6fb;-webkit-backdrop-filter:none;backdrop-filter:none;}',
    '.da-card{width:100%;max-width:420px;min-width:0;flex:0 1 auto;margin:auto;background:#fff;border:1px solid rgba(255,255,255,.7);border-radius:14px;box-shadow:0 24px 60px rgba(8,14,24,.30),0 2px 6px rgba(8,14,24,.10);padding:28px 28px 24px;box-sizing:border-box;}',
    '.da-brand{display:flex;align-items:center;gap:10px;margin-bottom:18px;}',
    '.da-brand__logo{width:34px;height:34px;border-radius:8px;background:#1f4ed8;color:#fff;display:flex;align-items:center;justify-content:center;font-weight:700;font-size:17px;flex:0 0 auto;}',
    '.da-brand__name{font-size:14px;font-weight:600;color:#14181f;overflow-wrap:break-word;}',
    '.da-title{margin:0 0 6px;font-size:20px;font-weight:700;color:#14181f;text-align:center;overflow-wrap:break-word;}',
    '.da-sub{margin:0 0 18px;font-size:13px;line-height:1.6;color:#646d79;text-align:center;overflow-wrap:break-word;}',
    '.da-qr{display:flex;flex-direction:column;align-items:center;gap:8px;margin:0 0 18px;}',
    '.da-qr__img{width:188px;max-width:100%;height:auto;object-fit:contain;border:1px solid #e6e8eb;border-radius:10px;padding:8px;background:#fff;box-sizing:border-box;}',
    '.da-qr__name{font-size:13px;color:#3d4650;font-weight:600;}',
    '.da-qr__fallback{display:none;font-size:12px;color:#d93026;}',
    '.da-steps{margin:0 0 18px;padding:14px 16px;background:#f5f7fb;border-radius:10px;list-style:none;}',
    '.da-steps li{font-size:13px;line-height:1.9;color:#3d4650;}',
    '.da-steps b{color:#1f4ed8;font-weight:600;}',
    '.da-field{margin-bottom:12px;}',
    '.da-input{width:100%;height:44px;box-sizing:border-box;padding:0 14px;font-size:15px;color:#14181f;border:1px solid #cfd4db;border-radius:8px;outline:none;transition:border-color .15s,box-shadow .15s;}',
    '.da-input:focus{border-color:#1f4ed8;box-shadow:0 0 0 3px rgba(31,78,216,.12);}',
    '.da-input.is-error{border-color:#d93026;box-shadow:0 0 0 3px rgba(217,48,38,.10);}',
    '.da-error{display:none;margin:0 0 10px;font-size:12.5px;color:#d93026;}',
    '.da-error.is-show{display:block;}',
    '.da-btn{width:100%;height:46px;border:0;border-radius:8px;background:#1f4ed8;color:#fff;font-size:15px;font-weight:600;cursor:pointer;transition:background .15s;}',
    '.da-btn:hover{background:#1a42bd;}',
    '.da-btn:active{background:#173aa6;}',
    '.da-btn:disabled{opacity:.6;cursor:not-allowed;}',
    '.da-foot{margin:14px 0 0;font-size:12px;color:#9aa3af;text-align:center;line-height:1.6;}',
    '.da-shake{animation:da-shake .3s ease;}',
    '@keyframes da-shake{0%,100%{transform:translateX(0)}25%{transform:translateX(-6px)}75%{transform:translateX(6px)}}',
    '@media (max-width:480px){.da-mask{padding:12px 12px 0;align-items:flex-end;}.da-card{margin:0;padding:20px 16px 16px;border-radius:14px;max-height:calc(100vh - 24px);overflow-y:auto;}.da-brand{margin-bottom:12px;}.da-title{font-size:18px;}.da-sub{margin-bottom:12px;font-size:12.5px;}.da-qr{margin-bottom:12px;gap:6px;}.da-qr__img{width:140px;height:140px;padding:6px;}.da-qr__name{font-size:12.5px;}.da-steps{margin-bottom:12px;padding:10px 12px;}.da-steps li{font-size:12.5px;line-height:1.75;}.da-input{height:42px;font-size:14px;}.da-btn{height:44px;}.da-foot{margin-top:10px;font-size:11.5px;}}'
  ].join('\n');
  document.head.appendChild(style);

  var mask = document.createElement('div');
  mask.className = 'da-mask da-mask--boot';
  mask.id = 'demo-auth-mask';
  mask.setAttribute('role', 'dialog');
  mask.setAttribute('aria-modal', 'true');
  mask.setAttribute('aria-label', '演示访问验证');
  mask.innerHTML =
    '<div class="da-card">' +
      '<div class="da-brand"><span class="da-brand__logo">心</span><span class="da-brand__name">' + SITE_TITLE + ' · 演示访问</span></div>' +
      '<h1 class="da-title">演示环境访问验证</h1>' +
      '<p class="da-sub">为防止演示地址被随意传播，请扫码关注公众号获取访问口令</p>' +
      '<div class="da-qr">' +
        '<img class="da-qr__img" src="' + qrSrc + '" alt="公众号「' + MP_NAME + '」二维码" />' +
        '<span class="da-qr__name">微信扫码关注「' + MP_NAME + '」</span>' +
        '<span class="da-qr__fallback">二维码加载失败，请联系管理员</span>' +
      '</div>' +
      '<ol class="da-steps">' +
        '<li>1. 微信扫码关注公众号 <b>' + MP_NAME + '</b></li>' +
        '<li>2. 在公众号发送项目名 <b>' + PROJECT + '</b>（或「心飞物流」）获取口令</li>' +
        '<li>3. 复制公众号回复的口令，填入下方</li>' +
      '</ol>' +
      '<div class="da-field"><input class="da-input" id="da-code" type="text" maxlength="32" autocomplete="off" placeholder="请输入演示口令" aria-label="演示口令" /></div>' +
      '<p class="da-error" id="da-error">口令不正确，请确认公众号回复后重试</p>' +
      '<button class="da-btn" id="da-submit" type="button">进入演示</button>' +
      '<p class="da-foot">口令由公众号自动回复，仅用于演示访问控制<br/>演示数据为模拟数据，请勿录入真实业务信息</p>' +
    '</div>';
  // 挂到 <html> 下并全屏覆盖，避免宿主应用 body 渲染造成闪烁
  root.appendChild(mask);

  // 门禁浮在真实登录页之上：等登录页渲染完成再撤掉纯色底，露出模糊背景
  (function revealBackdrop() {
    var waited = 0;
    (function check() {
      waited += 60;
      if (document.querySelector('.login-page') || waited >= 4000) {
        mask.classList.remove('da-mask--boot');
        return;
      }
      setTimeout(check, 60);
    })();
  })();

  var qrImg = mask.querySelector('.da-qr__img');
  var qrFallback = mask.querySelector('.da-qr__fallback');
  var qrRetried = false;
  qrImg.addEventListener('error', function () {
    if (!qrRetried) { qrRetried = true; qrImg.src = QR_SRC; return; }
    qrImg.style.display = 'none';
    qrFallback.style.display = 'block';
  });

  var input = mask.querySelector('#da-code');
  var err = mask.querySelector('#da-error');
  var btn = mask.querySelector('#da-submit');
  var card = mask.querySelector('.da-card');

  function showError(msg) {
    err.textContent = msg || '口令不正确，请确认公众号回复后重试';
    err.classList.add('is-show');
    input.classList.add('is-error');
    card.classList.remove('da-shake');
    void card.offsetWidth; // 重启动画
    card.classList.add('da-shake');
    input.focus();
    input.select();
  }

  function submit() {
    var val = input.value;
    if (!val.trim()) { showError('请输入口令'); return; }
    btn.disabled = true;
    btn.textContent = '验证中…';
    // 本地校验瞬时完成，短暂延时让按钮态可见
    setTimeout(function () {
      if (verifyCode(val)) {
        var now = Date.now();
        try {
          localStorage.setItem(STORAGE_KEY, JSON.stringify({
            token: 'local-' + now.toString(36) + '-' + Math.random().toString(36).slice(2, 10),
            project: PROJECT,
            loginAt: now,
            exp: now + TTL_MS
          }));
        } catch (e) { /* 隐私模式等无法写存储时，仍放行本次会话 */ }
        root.classList.remove('da-locked');
        if (mask.parentNode) mask.parentNode.removeChild(mask);
        location.reload();
      } else {
        btn.disabled = false;
        btn.textContent = '进入演示';
        showError();
      }
    }, 120);
  }

  btn.addEventListener('click', submit);
  input.addEventListener('keydown', function (e) {
    if (e.key === 'Enter') { e.preventDefault(); submit(); }
  });
  input.addEventListener('input', function () {
    err.classList.remove('is-show');
    input.classList.remove('is-error');
  });

  setTimeout(function () { input.focus(); }, 60);

  // 焦点锁在弹层内：Tab / Shift+Tab 不会跑到背景登录页
  mask.addEventListener('keydown', function (e) {
    if (e.key !== 'Tab') return;
    var items = mask.querySelectorAll('input,button,a[href],[tabindex]:not([tabindex="-1"])');
    if (!items.length) return;
    var first = items[0];
    var last = items[items.length - 1];
    if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
    else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
  });

  // 调试/退出：浏览器控制台执行 DemoAuth.logout() 可清除会话并刷新
  window.DemoAuth = {
    project: PROJECT,
    mode: 'local',
    logout: function () {
      try { localStorage.removeItem(STORAGE_KEY); } catch (e) {}
      location.reload();
    }
  };
})();
