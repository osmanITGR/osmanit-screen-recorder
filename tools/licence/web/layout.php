<?php
// The frame every licence page shares: the <head> (site favicons, colours, base styles), the top bar with the
// brand and the tabs, and the footer. Each page adds only its own styles and content.
//
//   licence_head('Payments', $pageCss);
//   licence_top('Payments', 'What bKash and Nagad have sent', $actionsHtml);
//   ...page...
//   licence_foot();

const LICENCE_PAGES = [
    'index.php'     => 'Issue a code',
    'customers.php' => 'Customers',
    'payments.php'  => 'Payments',
];

function licence_head(string $title, string $css = ''): void {
    $t = htmlspecialchars($title . ' · Screen Recorder Premium', ENT_QUOTES);
    ?><!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title><?= $t ?></title>
<meta name="robots" content="noindex, nofollow">
<meta name="theme-color" content="#0a0604" media="(prefers-color-scheme: dark)">
<meta name="theme-color" content="#faf6f1" media="(prefers-color-scheme: light)">

<!-- The website's own icons, served from /assets/ outside this password-protected folder -->
<link rel="icon" href="/assets/favicon.ico" sizes="any">
<link rel="icon" type="image/png" sizes="32x32" href="/assets/favicon-32.png">
<link rel="icon" type="image/png" sizes="16x16" href="/assets/favicon-16.png">
<link rel="icon" type="image/png" sizes="192x192" href="/assets/favicon-192.png">
<link rel="apple-touch-icon" sizes="180x180" href="/assets/apple-touch-icon.png">

<style>
  /* Bengali names and notes use the site's font; it is only downloaded when a page has Bengali text on it */
  @font-face{font-family:"Kalpurush";font-display:swap;src:url(/assets/fonts/kalpurush.woff2) format("woff2");
             unicode-range:U+0980-09FF}

  :root{--ink:#0a0604;--ink2:#100a07;--panel:#150e0a;--panel2:#1c1410;--text:#f5eee7;--dim:#8d7d70;
        --line:rgba(255,184,120,.13);--line2:rgba(255,184,120,.28);--ember:#ff6a13;--amber:#ffb52e;
        --bad:#ff7a7a;--good:#3ddc97;--warn:#ffb52e;--on-accent:#2a1300;--shadow:0 1px 0 rgba(255,255,255,.03) inset,0 12px 32px -18px rgba(0,0,0,.9);
        --mono:ui-monospace,"Cascadia Mono",Menlo,Consolas,monospace;
        --font:system-ui,-apple-system,"Segoe UI",Roboto,"Kalpurush","Noto Sans Bengali","Nirmala UI",sans-serif}
  @media (prefers-color-scheme: light){
    :root{--ink:#faf6f1;--ink2:#f3ece4;--panel:#fff;--panel2:#f8f2ec;--text:#21150d;--dim:#7a6c62;
          --line:rgba(110,60,10,.12);--line2:rgba(110,60,10,.26);--ember:#e5560a;--amber:#b86500;
          --bad:#c62828;--good:#0f8a57;--warn:#b86500;--on-accent:#fff;--shadow:0 10px 28px -20px rgba(60,30,0,.45)}
  }

  *{box-sizing:border-box}
  html{font-size:16px;-webkit-text-size-adjust:100%}
  body{margin:0;background:var(--ink);color:var(--text);font:1rem/1.6 var(--font);min-height:100vh;
       display:flex;flex-direction:column}
  a{color:var(--amber)}
  code{font-family:var(--mono);font-size:.9em}

  /* ---- top bar: brand on the left, the three pages on the right ---------------------------------------- */
  .bar{position:sticky;top:0;z-index:10;background:var(--ink);background:color-mix(in srgb,var(--ink) 86%,transparent);
       backdrop-filter:blur(10px);-webkit-backdrop-filter:blur(10px);border-bottom:1px solid var(--line)}
  .bar-in{max-width:1080px;margin:0 auto;padding:10px 16px;display:flex;align-items:center;gap:14px;flex-wrap:wrap}
  .brand{display:flex;align-items:center;gap:10px;text-decoration:none;color:var(--text);margin-inline-end:auto}
  .brand img{width:30px;height:30px;border-radius:8px;display:block}
  .brand b{display:block;font-size:.95rem;line-height:1.2}
  .brand small{display:block;color:var(--dim);font-size:.72rem;letter-spacing:.08em;text-transform:uppercase}
  .tabs{display:flex;gap:2px;padding:3px;border:1px solid var(--line);border-radius:11px;background:var(--panel)}
  .tabs a{padding:6px 14px;border-radius:8px;color:var(--dim);text-decoration:none;font-size:.88rem;
          font-weight:600;white-space:nowrap;transition:color .15s,background .15s}
  .tabs a:hover{color:var(--text);background:var(--panel2)}
  .tabs a[aria-current="page"]{background:linear-gradient(135deg,var(--ember),var(--amber));color:var(--on-accent)}
  @media (max-width:560px){.tabs{width:100%}.tabs a{flex:1;text-align:center;padding:7px 6px}}

  /* ---- page --------------------------------------------------------------------------------------------- */
  main{width:100%;max-width:1080px;margin:0 auto;padding:26px 16px 56px;flex:1}
  main.narrow{max-width:560px}
  .page-head{display:flex;align-items:flex-end;gap:12px;flex-wrap:wrap;margin-bottom:22px}
  .page-head>div{margin-inline-end:auto}
  h1{font-size:1.45rem;line-height:1.25;margin:0;font-weight:750;letter-spacing:-.01em}
  .sub{color:var(--dim);font-size:.92rem;margin:3px 0 0}

  .card{background:var(--panel);border:1px solid var(--line);border-radius:14px;padding:20px;
        margin-bottom:16px;box-shadow:var(--shadow)}
  .wrap{background:var(--panel);border:1px solid var(--line);border-radius:14px;overflow:auto;box-shadow:var(--shadow)}

  .btn{display:inline-flex;align-items:center;gap:6px;padding:8px 14px;border-radius:10px;font:inherit;
       font-size:.88rem;font-weight:600;text-decoration:none;cursor:pointer;white-space:nowrap;
       color:var(--text);background:var(--panel);border:1px solid var(--line2)}
  .btn:hover{border-color:var(--amber);color:var(--amber)}
  .btn.primary{border:0;color:var(--on-accent);background:linear-gradient(135deg,var(--ember),var(--amber))}
  .btn.primary:hover{color:var(--on-accent);filter:brightness(1.06)}

  .stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:12px;margin-bottom:18px}
  .stat{background:var(--panel);border:1px solid var(--line);border-radius:13px;padding:14px 16px;box-shadow:var(--shadow)}
  .stat b{display:block;font-size:1.6rem;line-height:1.2;font-weight:750;font-variant-numeric:tabular-nums}
  .stat span{color:var(--dim);font-size:.8rem}
  .stat.hot b{color:var(--bad)}

  .note{border:1px solid var(--line2);border-inline-start:3px solid var(--good);background:var(--panel);
        border-radius:10px;padding:11px 14px;margin:0 0 16px;font-size:.92rem}
  .note.bad{border-inline-start-color:var(--bad)}
  .note.warn{border-inline-start-color:var(--warn)}

  table{width:100%;border-collapse:collapse;font-size:.92rem}
  th{position:sticky;top:0;background:var(--panel2);text-align:start;font-size:.72rem;letter-spacing:.08em;
     text-transform:uppercase;color:var(--dim);font-weight:650;padding:11px 14px;white-space:nowrap;
     border-bottom:1px solid var(--line)}
  td{padding:12px 14px;border-bottom:1px solid var(--line);vertical-align:top}
  tr:last-child td{border-bottom:0}
  tbody tr:hover td{background:var(--panel2)}
  .mono{font-family:var(--mono);font-size:.86rem;white-space:nowrap}
  .dim{color:var(--dim)}
  .empty{padding:48px 20px;text-align:center;color:var(--dim)}

  /* ---- footer ------------------------------------------------------------------------------------------- */
  .foot{border-top:1px solid var(--line);color:var(--dim);font-size:.8rem}
  .foot div{max-width:1080px;margin:0 auto;padding:14px 16px;display:flex;gap:10px;flex-wrap:wrap;
            justify-content:space-between}
  .foot a{color:inherit}
<?= $css ?>
</style>
</head>
<body>
<?php
}

/** The top bar, then the page's title, a line under it, and any buttons for that page on the right. */
function licence_top(string $title, string $subtitle = '', string $actions = '', bool $narrow = false): void {
    $here = basename($_SERVER['SCRIPT_NAME'] ?? '');
    ?>
<header class="bar">
  <div class="bar-in">
    <a class="brand" href="index.php">
      <img src="/assets/apple-touch-icon.png" alt="" width="30" height="30">
      <span><b>Screen Recorder Premium</b><small>Licence admin</small></span>
    </a>
    <nav class="tabs" aria-label="Licence pages">
      <?php foreach (LICENCE_PAGES as $file => $label): ?>
        <a href="<?= $file ?>"<?= $file === $here ? ' aria-current="page"' : '' ?>><?= $label ?></a>
      <?php endforeach; ?>
    </nav>
  </div>
</header>
<main<?= $narrow ? ' class="narrow"' : '' ?>>
  <div class="page-head">
    <div>
      <h1><?= htmlspecialchars($title) ?></h1>
      <?php if ($subtitle !== ''): ?><p class="sub"><?= htmlspecialchars($subtitle) ?></p><?php endif; ?>
    </div>
    <?= $actions ?>
  </div>
<?php
}

function licence_foot(string $scripts = ''): void {
    ?>
</main>
<footer class="foot">
  <div>
    <span>&copy; <?= date('Y') ?> Osman IT · Screen Recorder Premium</span>
    <span><a href="/screenrecorder/buy/" target="_blank" rel="noopener">Buy page</a> ·
          <a href="/screenrecorder/" target="_blank" rel="noopener">Website</a></span>
  </div>
</footer>
<?= $scripts ?>
</body>
</html>
<?php
}
