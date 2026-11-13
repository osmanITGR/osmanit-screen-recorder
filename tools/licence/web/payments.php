<?php
// Every bKash and Nagad payment the automatic sale has seen (screenrecorder/buy/), with the ones that need you
// on top: paid but never used, probably paid twice by mistake, or paid by a phone that already had lifetime.
// Read-only. Lives behind the same folder password as the other licence pages.

declare(strict_types=1);

require __DIR__ . '/layout.php';   // the shared head, top bar and footer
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
    'unused'    => ['Unused', 'Not used: nobody entered this TrxID, or the amount matched no plan'],
    'waiting'   => ['Waiting', 'Arrived in the last hour, not entered yet'],
    'used'      => ['Used', ''],
];
$attention = count(array_filter($rows, fn($r) => in_array($r['state'], ['refund', 'duplicate', 'unused'], true)));
$e = fn($s) => htmlspecialchars((string) $s, ENT_QUOTES);

$counts = array_count_values(array_column($rows, 'state'));
$received = array_sum(array_map(fn($r) => (float) ($r['amount'] ?? 0), $rows));

licence_head('Payments', <<<'CSS'
  table{min-width:760px}
  .tag{display:inline-block;border-radius:999px;padding:2px 10px;font-size:.75rem;font-weight:700;
       border:1px solid currentColor;white-space:nowrap}
  .refund,.unused{color:var(--bad)} .duplicate,.waiting{color:var(--warn)} .used{color:var(--good)}
  tr.hot td:first-child{box-shadow:inset 3px 0 0 var(--bad)}
  tr.check td:first-child{box-shadow:inset 3px 0 0 var(--warn)}
  .why{display:block;margin-top:4px;font-size:.82rem}
  .amount{font-variant-numeric:tabular-nums;font-weight:600}
CSS);
licence_top('Payments', 'Every bKash and Nagad payment the automatic sale has seen. The ones that need you are on top.');
?>

  <div class="stats">
    <div class="stat"><b><?= number_format(count($rows)) ?></b><span>Payments seen</span></div>
    <div class="stat<?= $attention ? ' hot' : '' ?>"><b><?= number_format($attention) ?></b><span>Need a look</span></div>
    <div class="stat"><b><?= number_format($counts['used'] ?? 0) ?></b><span>Used to unlock</span></div>
    <div class="stat"><b><?= $received > 0 ? '৳' . number_format($received) : '—' ?></b><span>Received in total</span></div>
  </div>

  <div class="wrap">
  <?php if (!$rows): ?>
    <p class="empty"><?= is_file(STORE) ? 'No payments yet.' : 'No payment data found at screenrecorder/buy/data/ yet.' ?></p>
  <?php else: ?>
    <table>
      <thead>
        <tr><th>Status</th><th>Received</th><th>TrxID</th><th>Amount</th><th>From</th><th>Used by</th></tr>
      </thead>
      <tbody>
      <?php foreach ($rows as $r): [$tag, $why] = $labels[$r['state']];
            $rowClass = in_array($r['state'], ['refund', 'unused'], true) ? 'hot' : ($r['state'] === 'duplicate' ? 'check' : ''); ?>
        <tr<?= $rowClass ? ' class="' . $rowClass . '"' : '' ?>>
          <td><span class="tag <?= $r['state'] ?>"><?= $tag ?></span>
            <?php if ($why): ?><span class="why dim"><?= $e(sprintf($why, implode(', ', $r['duplicateOf'] ?? []))) ?></span><?php endif; ?></td>
          <td class="mono dim"><?= $e($r['at'] ?? '') ?></td>
          <td class="mono"><?= $e($r['trx']) ?><br><span class="dim"><?= $e(ucfirst((string) ($r['source'] ?? ''))) ?></span></td>
          <td class="mono amount">৳<?= $e($r['amount'] ?? '') ?></td>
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
      </tbody>
    </table>
  <?php endif; ?>
  </div>
<?php licence_foot();
