<?php
// The page people buy from: pick a plan, send the money by bKash or Nagad, enter the TrxID, get the code.
// The app does the same thing itself (claim.php); this page is for anyone who would rather pay from a browser.
// Opening it as buy/?d=7K4M-92XB fills the device ID in.

declare(strict_types=1);
require __DIR__ . '/lib.php';

header('Cache-Control: no-store');

$v = fn(string $name, string $fallback = '') => (string) ($_POST[$name] ?? $fallback);
$result = null;
$tries = 0;
if (($_SERVER['REQUEST_METHOD'] ?? '') === 'POST') {
    $tries = min((int) ($_POST['tries'] ?? 0), 99);
    try {
        $result = buy_claim([
            'device_id' => $v('device_id'), 'trx' => $v('trx'), 'sender' => $v('sender'),
            'name' => $v('name'), 'phone' => $v('phone'), 'method' => $v('method'),
        ], buy_client_ip());
    } catch (Throwable $e) {
        error_log('buy/index.php: ' . $e->getMessage());
        $result = buy_error('সার্ভারে একটি সমস্যা হয়েছে। একটু পরে আবার চেষ্টা করুন, বা WhatsApp-এ যোগাযোগ করুন।');
    }
}
// While the payment SMS is still on its way the page asks again by itself, for about three minutes
$retry = $result !== null && $result['status'] === 'pending' && $tries < 12;

$deviceDefault = $v('device_id', buy_group(buy_clean((string) ($_GET['d'] ?? ''))));
$planDefault = $v('plan', 'm1');
$methodDefault = $v('method', 'bkash');
$e = fn($s) => htmlspecialchars((string) $s, ENT_QUOTES);
$bn = fn($n) => strtr((string) $n, ['0' => '০', '1' => '১', '2' => '২', '3' => '৩', '4' => '৪', '5' => '৫', '6' => '৬', '7' => '৭', '8' => '৮', '9' => '৯']);
?><!doctype html>
<html lang="bn">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>প্রিমিয়াম কিনুন — স্ক্রিন রেকর্ডার</title>
<meta name="description" content="বিকাশ বা নগদে পেমেন্ট করে সাথে সাথে স্ক্রিন রেকর্ডার প্রিমিয়ামের আনলক কোড নিন।">
<meta name="theme-color" content="#0a0604">
<link rel="icon" href="/assets/favicon.ico" sizes="any">
<link rel="icon" type="image/png" sizes="32x32" href="/assets/favicon-32.png">
<link rel="apple-touch-icon" sizes="180x180" href="/assets/apple-touch-icon.png">
<link rel="preload" as="font" type="font/woff2" crossorigin href="/assets/fonts/kalpurush.woff2">
<style>
@font-face{font-family:"Kalpurush";font-style:normal;font-weight:400;font-display:swap;src:url(/assets/fonts/kalpurush.woff2) format("woff2")}
:root{
  --ink:#0a0604; --ink2:#100a07; --text:#f5eee7; --dim:#85766a;
  --panel:#150e0a; --panel2:#1c1410;
  --line:rgba(255,184,120,.14); --line2:rgba(255,184,120,.28);
  --ember:#ff6a13; --amber:#ffb52e; --good:#3ddc97; --bad:#ff7a7a;
  --font:"Kalpurush","Noto Sans Bengali","Nirmala UI",Vrinda,system-ui,sans-serif;
  --mono:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;
}
@media (prefers-color-scheme: light){
  :root{
    --ink:#faf6f1; --ink2:#f3ece4; --text:#21150d; --dim:#80736a;
    --panel:#fff; --panel2:#f6efe8;
    --line:rgba(110,60,10,.14); --line2:rgba(110,60,10,.28);
    --ember:#e5560a; --amber:#b86500; --good:#0f8a57; --bad:#c62828;
  }
}
*{box-sizing:border-box}
html{font-size:18px;-webkit-text-size-adjust:100%}
body{margin:0;padding:0 16px 64px;font:1rem/1.7 var(--font);color:var(--text);background:var(--ink);
  background-image:radial-gradient(60% 40% at 50% -5%, rgba(255,106,19,.18), transparent 70%);background-repeat:no-repeat}
main{max-width:620px;margin:0 auto}
.top{display:flex;align-items:center;gap:10px;padding:18px 2px 8px}
.top img{width:30px;height:30px;border-radius:9px}
.top a{margin-inline-start:auto;color:var(--dim);text-decoration:none;font-size:.95rem}
h1{font-size:1.6rem;line-height:1.4;margin:18px 0 4px;text-align:center}
.lede{color:var(--dim);text-align:center;margin:0 0 8px}
.card{background:var(--panel);border:1px solid var(--line);border-radius:18px;padding:20px;margin:16px 0}
.card h2{font-size:1.02rem;margin:0 0 12px;display:flex;gap:10px;align-items:center}
.step{display:inline-grid;place-items:center;width:28px;height:28px;border-radius:50%;flex:none;
  background:linear-gradient(135deg,var(--ember),var(--amber));color:#2a1300;font-size:.9rem;font-weight:700}
.choices{display:grid;gap:10px;grid-template-columns:repeat(auto-fill,minmax(150px,1fr))}
.choice{position:relative}
.choice input{position:absolute;opacity:0;inset:0}
.choice span{display:block;background:var(--panel2);border:1.5px solid var(--line2);border-radius:13px;
  padding:12px 14px;cursor:pointer;height:100%}
.choice input:checked + span{border-color:var(--amber);box-shadow:0 0 0 3px rgba(255,181,46,.18)}
.choice input:focus-visible + span{outline:2px solid var(--amber);outline-offset:2px}
.choice b{display:block;font-size:1.05rem}
.choice small{color:var(--dim);font-size:.88rem}
.price{color:var(--amber);font-weight:700;font-size:1.15rem}
.pay{background:var(--ink2);border:1px dashed var(--line2);border-radius:13px;padding:14px;margin-top:14px}
.pay p{margin:0 0 4px}
.number{font-family:var(--mono);font-size:1.3rem;letter-spacing:.04em;color:var(--amber)}
.copy{font:inherit;font-size:.85rem;margin-inline-start:8px;padding:3px 10px;border-radius:8px;cursor:pointer;
  background:none;color:var(--dim);border:1px solid var(--line2)}
label{display:block;font-size:.92rem;color:var(--dim);margin:12px 0 4px}
label:first-of-type{margin-top:0}
input[type=text],input[type=tel]{width:100%;padding:12px 13px;border-radius:11px;border:1px solid var(--line2);
  background:var(--panel2);color:var(--text);font:1rem var(--font)}
input.mono{font-family:var(--mono);text-transform:uppercase;letter-spacing:.04em}
input:focus{outline:2px solid var(--amber);outline-offset:1px}
.hint{color:var(--dim);font-size:.85rem;margin:4px 0 0}
button.go{width:100%;margin-top:18px;padding:16px;border:0;border-radius:13px;cursor:pointer;font:700 1.08rem var(--font);
  background:linear-gradient(135deg,var(--ember),var(--amber));color:#2a1300}
.result{border-width:1.5px;text-align:center}
.result.ok{border-color:var(--good)}
.result.error{border-color:var(--bad)}
.result p{margin:0}
.code{font-family:var(--mono);font-size:1.8rem;letter-spacing:.06em;color:var(--amber);margin:8px 0;word-break:break-all;cursor:pointer}
.msg-ok{color:var(--good);font-weight:700}
.msg-error{color:var(--bad)}
.spinner{display:inline-block;width:18px;height:18px;border:2px solid var(--line2);border-top-color:var(--amber);
  border-radius:50%;animation:spin 1s linear infinite;vertical-align:-3px;margin-inline-end:8px}
@keyframes spin{to{transform:rotate(360deg)}}
.warn{margin:12px 0 0;padding:10px 12px;border-radius:11px;font-size:.92rem;
  background:rgba(255,181,46,.10);border:1px solid var(--line2)}
.owned{border-color:var(--amber);border-width:1.5px}
.owned p{margin:0}
ol{margin:6px 0 0;padding-inline-start:1.3em}
li{margin-bottom:6px}
footer{color:var(--dim);font-size:.9rem;text-align:center;margin-top:26px}
footer a{color:var(--dim)}
</style>
</head>
<body>
<main>
  <div class="top">
    <img src="/assets/apple-touch-icon.png" alt="" width="30" height="30">
    <b>OsmanIT</b>
    <a href="../">← অ্যাপের পেজ</a>
  </div>

  <h1>স্ক্রিন রেকর্ডার প্রিমিয়াম কিনুন</h1>
  <p class="lede">বিকাশ বা নগদে টাকা পাঠান, ট্রানজেকশন আইডি দিন — কোড সাথে সাথে পেয়ে যাবেন।</p>
  <p class="lede"><a href="guide.html" style="color:var(--amber)">ছবিসহ কেনার নিয়ম দেখুন →</a></p>

  <?php if ($result !== null): ?>
    <div class="card result <?= $e($result['status']) ?>" id="result">
      <?php if ($result['status'] === 'ok'): ?>
        <p class="msg-ok"><?= $e($result['message']) ?></p>
        <p class="code" title="কপি করতে চাপ দিন" data-copy="<?= $e($result['code']) ?>"><?= $e($result['code']) ?></p>
        <p class="hint">অ্যাপে <b>সেটিংস → অডিও → কলের অডিও আনলক → কোড আছে?</b>-তে এই কোডটি বসান।
          কোডটি শুধু এই ডিভাইস আইডির ফোনেই কাজ করবে।</p>
      <?php elseif ($result['status'] === 'pending'): ?>
        <p><span class="spinner"></span><?= $e($result['message']) ?></p>
        <p class="warn"><b>আবার টাকা পাঠাবেন না।</b> এই পেজ নিজে থেকেই কয়েক সেকেন্ড পরপর আবার মিলিয়ে দেখছে।</p>
        <?php if (!$retry): ?>
          <p class="hint" style="margin-top:8px">অনেকক্ষণ হয়ে গেলেও না এলে TrxID আর নম্বর মিলিয়ে দেখুন, অথবা
            <a href="https://wa.me/8801625251930" style="color:var(--amber)">WhatsApp-এ</a> TrxID পাঠান।</p>
        <?php endif; ?>
      <?php else: ?>
        <p class="msg-error"><?= $e($result['message']) ?></p>
      <?php endif; ?>
    </div>
  <?php endif; ?>

  <form method="post" action="#result" id="buy">
    <input type="hidden" name="tries" value="<?= $retry ? $tries + 1 : 0 ?>">

    <!-- Filled in by the script below once a device ID is known: what that phone already has -->
    <div class="card owned" id="owned" hidden></div>

    <div class="card">
      <h2><span class="step">১</span>প্ল্যান বাছুন</h2>
      <div class="choices">
        <?php foreach (PLANS as $plan): ?>
          <label class="choice">
            <input type="radio" name="plan" value="<?= $e($plan['id']) ?>" data-price="<?= (int) $plan['price'] ?>"
                   <?= $planDefault === $plan['id'] ? 'checked' : '' ?>>
            <span><b><?= $e($plan['label']) ?></b><span class="price"><?= $bn($plan['price']) ?> টাকা</span></span>
          </label>
        <?php endforeach; ?>
      </div>
      <p class="hint" style="margin-top:10px">মেয়াদ শেষ হলে আবার কিনলে আগের মেয়াদের শেষ থেকে যোগ হবে। প্রিমিয়াম সংস্করণ প্ল্যান ছাড়া
        চলে না; ফ্রি চাইলে প্লে স্টোরের সংস্করণ ব্যবহার করুন।</p>
    </div>

    <div class="card">
      <h2><span class="step">২</span>টাকা পাঠান</h2>
      <div class="choices">
        <?php foreach (METHODS as $m): ?>
          <label class="choice">
            <input type="radio" name="method" value="<?= $e($m['id']) ?>" data-number="<?= $e($m['number']) ?>"
                   data-action="<?= $e($m['action']) ?>" data-label="<?= $e($m['label']) ?>"
                   <?= $methodDefault === $m['id'] ? 'checked' : '' ?>>
            <span><b><?= $e($m['label']) ?></b><small><?= $e($m['action']) ?></small></span>
          </label>
        <?php endforeach; ?>
      </div>
      <div class="pay" id="pay">
        <?php $m0 = buy_method($methodDefault) ?? METHODS[0]; ?>
        <p><span id="pay-label"><?= $e($m0['label']) ?></span> অ্যাপ থেকে <b id="pay-action"><?= $e($m0['action']) ?></b> করুন এই নম্বরে:</p>
        <p><span class="number" id="pay-number"><?= $e($m0['number']) ?></span>
           <button type="button" class="copy" data-copy-from="pay-number">কপি</button></p>
        <p>পরিমাণ: <b class="price" id="pay-amount"></b> — ঠিক এই পরিমাণই পাঠান। অন্য পরিমাণ পাঠালে নিজে থেকে আনলক হবে না।</p>
        <p class="hint">টাকা পাঠানোর পর যে মেসেজ আসে, তাতে <b>TrxID</b> থাকে — সেটি নিচে লাগবে।</p>
      </div>
      <p class="warn">টাকা <b>একবারই</b> পাঠান। কোড আসতে দেরি হলে আবার টাকা পাঠাবেন না — একই TrxID দিয়ে আবার
        “যাচাই” চাপলেই হবে।</p>
    </div>

    <div class="card">
      <h2><span class="step">৩</span>তথ্য দিন</h2>
      <label for="device_id">ডিভাইস আইডি</label>
      <input type="text" class="mono" id="device_id" name="device_id" required placeholder="7K4M-92XB"
             autocomplete="off" autocapitalize="characters" value="<?= $e($deviceDefault) ?>">
      <p class="hint">অ্যাপে সেটিংস → অডিও → কলের অডিও আনলক-এ দেখাবে। যে ফোনে আনলক করবেন, সেই ফোনের আইডি দিন।</p>

      <label for="sender">যে নম্বর থেকে টাকা পাঠিয়েছেন</label>
      <input type="tel" id="sender" name="sender" required placeholder="01XXXXXXXXX" inputmode="numeric"
             autocomplete="tel" value="<?= $e($v('sender')) ?>">

      <label for="trx">ট্রানজেকশন আইডি (TrxID)</label>
      <input type="text" class="mono" id="trx" name="trx" required placeholder="BKA1B2C3D4"
             autocomplete="off" autocapitalize="characters" value="<?= $e($v('trx')) ?>">

      <label for="name">আপনার নাম (ঐচ্ছিক)</label>
      <input type="text" id="name" name="name" autocomplete="name" value="<?= $e($v('name')) ?>">

      <label for="phone">WhatsApp নম্বর (ঐচ্ছিক — সমস্যা হলে যোগাযোগের জন্য)</label>
      <input type="tel" id="phone" name="phone" inputmode="tel" value="<?= $e($v('phone')) ?>">

      <button class="go" type="submit">যাচাই করে কোড নিন</button>
    </div>
  </form>

  <div class="card">
    <h2>প্রশ্ন</h2>
    <ol>
      <li>কোড শুধু এক ফোনে কাজ করে। ফোন রিসেট করলে বা নতুন ফোনে নিলে WhatsApp-এ TrxID পাঠান, নতুন কোড দিয়ে দেব।</li>
      <li>একটি TrxID দিয়ে একবারই আনলক করা যায়।</li>
      <li>যেকোনো সমস্যায়: <a href="https://wa.me/8801625251930" style="color:var(--amber)">WhatsApp +880 1625-251930</a></li>
    </ol>
  </div>

  <footer>© OsmanIT · <a href="/">www.osmanit.online</a></footer>
</main>
<script>
(function () {
  var form = document.getElementById('buy');
  var bn = function (n) { return String(n).replace(/\d/g, function (d) { return '০১২৩৪৫৬৭৮৯'[d]; }); };
  function refresh() {
    var plan = form.querySelector('input[name=plan]:checked');
    var method = form.querySelector('input[name=method]:checked');
    if (plan) document.getElementById('pay-amount').textContent = bn(plan.dataset.price) + ' টাকা';
    if (method) {
      document.getElementById('pay-number').textContent = method.dataset.number;
      document.getElementById('pay-action').textContent = method.dataset.action;
      document.getElementById('pay-label').textContent = method.dataset.label;
    }
  }
  form.addEventListener('change', refresh);
  refresh();

  // Before anyone pays: does this phone already have lifetime, a running plan, or a purchase today?
  var deviceInput = document.getElementById('device_id');
  var owned = document.getElementById('owned');
  var lastChecked = '', timer = null;
  function checkOwned() {
    var id = deviceInput.value.toUpperCase().replace(/[^0-9A-HJKMNP-TV-Z]/g, '');
    if (id.length !== 8) { owned.hidden = true; lastChecked = ''; return; }
    if (id === lastChecked) return;
    lastChecked = id;
    fetch('claim.php?device=' + encodeURIComponent(id), { cache: 'no-store' })
      .then(function (r) { return r.json(); })
      .then(function (j) {
        var o = j.owned || {}, text = '';
        if (o.lifetime) text = 'এই ফোনে আগেই <b>লাইফটাইম</b> আনলক করা আছে — আর কিছু কিনতে হবে না। কোড হারিয়ে গেলে WhatsApp-এ জানান।';
        else if (o.until) text = 'এই ফোনে <b>' + o.until + '</b> পর্যন্ত প্ল্যান চালু আছে। এখন কিনলে মেয়াদ তার পর থেকে যোগ হবে।';
        else if (o.recent) text = 'গত ২৪ ঘণ্টায় এই ফোনের জন্য একবার কেনা হয়েছে। আবার কিনতে চাইলে নিশ্চিত হয়ে নিন।';
        owned.innerHTML = text ? '<p>' + text + '</p>' : '';
        owned.hidden = !text;
      })
      .catch(function () { owned.hidden = true; });
  }
  deviceInput.addEventListener('input', function () { clearTimeout(timer); timer = setTimeout(checkOwned, 400); });
  checkOwned();

  function copy(text, el) {
    if (!navigator.clipboard) return;
    navigator.clipboard.writeText(text).then(function () {
      var old = el.textContent; el.textContent = 'কপি হয়েছে';
      setTimeout(function () { el.textContent = old; }, 1500);
    });
  }
  document.querySelectorAll('[data-copy-from]').forEach(function (b) {
    b.addEventListener('click', function () { copy(document.getElementById(b.dataset.copyFrom).textContent, b); });
  });
  document.querySelectorAll('[data-copy]').forEach(function (c) {
    c.addEventListener('click', function () { copy(c.dataset.copy, c); });
  });

  <?php if ($retry): ?>
  // The payment SMS is on its way: ask again by ourselves instead of making them press the button
  setTimeout(function () { form.submit(); }, 15000);
  <?php endif; ?>
})();
</script>
</body>
</html>
