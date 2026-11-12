<?php
// Every bKash and Nagad payment the automatic sale has seen (screenrecorder/buy/), with the ones that need you
// on top: paid but never used, probably paid twice by mistake, or paid by a phone that already had lifetime.
// Read-only. Lives behind the same folder password as the other licence pages.

declare(strict_types=1);
date_default_timezone_set('Asia/Dhaka');

// public_html/licence/ -> public_html/screenrecorder/buy/data/store.json
const STORE = __DIR__ . '/../screenrecorder/buy/data/store.json';

$data = is_file(STORE) ? json_decode((string) file_get_contents(STORE), true) : null;
$payments = is_array($data['payments'] ?? null) ? $data['payments'] : [];

$rows = [];
foreach ($payments as $trx => $p) {
    $state = 'used';
    if (isset($p['refund'])) $state = 'refund';
    elseif (isset($p['duplicateOf'])) $state = 'duplicate';
    elseif (!isset($p['claimed'])) $state = (strtotime($p['at'] ?? '') < time() - 3600) ? 'unused' : 'waiting';
    $rows[] = ['trx' => (string) $trx, 'state' => $state] + $p;
}
$order = ['refund' => 0, 'duplicate' => 1, 'unused' => 2, 'waiting' => 3, 'used' => 4];
usort($rows, fn($a, $b) => [$order[$a['state']], $b['at'] ?? ''] <=> [$order[$b['state']], $a['at'] ?? '']);

$labels = [
    'refund'    => ['Refund', 'Phone already had lifetime; payment not used'],
    'duplicate' => ['Check', 'Paid again within 24 h (also: %s)'],
    'unused'    => ['Unused', 'Money arrived but nobody entered this TrxID'],
    'waiting'   => ['Waiting', 'Arrived in the last hour, not entered yet'],
    'used'      => ['Used', ''],
];
$attention = count(array_filter($rows, fn($r) => in_array($r['state'], ['refund', 'duplicate', 'unused'], true)));
$e = fn($s) => htmlspecialchars((string) $s, ENT_QUOTES);
?><!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Payments — Screen Recorder Premium</title>
<meta name="robots" content="noindex, nofollow">
<style>
  :root{--ink:#0a0604;--panel:#150e0a;--panel2:#1c1410;--text:#f5eee7;--dim:#85766a;
        --line:rgba(255,184,120,.16);--amber:#ffb52e;--bad:#ff7a7a;--good:#3ddc97;--warn:#ffb52e}
  @media (prefers-color-scheme: light){
    :root{--ink:#faf6f1;--panel:#fff;--panel2:#f6efe8;--text:#21150d;--dim:#80736a;
          --line:rgba(110,60,10,.16);--amber:#b86500;--bad:#c62828;--good:#0f8a57;--warn:#b86500}
  }
  *{box-sizing:border-box}
  body{margin:0;padding:24px 16px 64px;background:var(--ink);color:var(--text);
       font:15px/1.55 system-ui,-apple-system,"Segoe UI",Roboto,"Noto Sans Bengali",sans-serif}
  main{max-width:980px;margin:0 auto}
  .head{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin-bottom:16px}
  h1{font-size:1.2rem;margin:0}
  .spacer{flex:1}
  a.link{color:var(--amber);text-decoration:none;border:1px solid var(--line);border-radius:9px;padding:6px 12px}
  .sum{color:var(--dim);margin:0 0 14px}
  .wrap{overflow-x:auto;background:var(--panel);border:1px solid var(--line);border-radius:14px}
  table{border-collapse:collapse;width:100%;min-width:720px}
  th,td{text-align:left;padding:10px 12px;border-bottom:1px solid var(--line);vertical-align:top}
  th{color:var(--dim);font-weight:600;font-size:.85rem}
  .mono{font-family:ui-monospace,Menlo,Consolas,monospace}
  .dim{color:var(--dim)}
  .tag{display:inline-block;border-radius:999px;padding:1px 9px;font-size:.8rem;font-weight:700;border:1px solid}
  .refund,.unused{color:var(--bad)} .duplicate,.waiting{color:var(--warn)} .used{color:var(--good)}
  .empty{padding:30px;text-align:center;color:var(--dim)}
</style>
</head>
<body>
<main>
  <div class="head">
    <h1>Payments</h1>
    <span class="spacer"></span>
    <a class="link" href="customers.php">Customers</a>
    <a class="link" href="index.php">Issue a code</a>
  </div>
  <p class="sum"><?= count($rows) ?> payments seen · <b><?= $attention ?></b> need a look
    (refund, possible double payment, or never used).</p>

  <div class="wrap">
  <?php if (!$rows): ?>
    <p class="empty"><?= is_file(STORE) ? 'No payments yet.' : 'No payment data found at screenrecorder/buy/data/ yet.' ?></p>
  <?php else: ?>
    <table>
      <tr><th>Status</th><th>Received</th><th>TrxID</th><th>Amount</th><th>From</th><th>Used by</th></tr>
      <?php foreach ($rows as $r): [$tag, $why] = $labels[$r['state']]; ?>
        <tr>
          <td><span class="tag <?= $r['state'] ?>"><?= $tag ?></span>
            <?php if ($why): ?><br><span class="dim"><?= $e(sprintf($why, implode(', ', $r['duplicateOf'] ?? []))) ?></span><?php endif; ?></td>
          <td class="mono dim"><?= $e($r['at'] ?? '') ?></td>
          <td class="mono"><?= $e($r['trx']) ?><br><span class="dim"><?= $e($r['source'] ?? '') ?></span></td>
          <td class="mono"><?= $e($r['amount'] ?? '') ?></td>
          <td class="mono"><?= $e($r['sender'] ?? '') ?></td>
          <td>
            <?php if (isset($r['claimed'])): ?>
              <span class="mono"><?= $e(implode('-', str_split($r['claimed']['device'], 4))) ?></span>
              <span class="dim">· <?= $e($r['claimed']['result']['plan'] ?? '') ?> · <?= $e($r['claimed']['at']) ?></span>
              <?php if (($r['claimed']['name'] ?? '') !== ''): ?><br><?= $e($r['claimed']['name']) ?><?php endif; ?>
            <?php elseif (isset($r['refund'])): ?>
              <span class="mono"><?= $e(implode('-', str_split($r['refund']['device'], 4))) ?></span>
            <?php else: ?>
              <span class="dim">—</span>
            <?php endif; ?>
          </td>
        </tr>
      <?php endforeach; ?>
    </table>
  <?php endif; ?>
  </div>
</main>
</body>
</html>
