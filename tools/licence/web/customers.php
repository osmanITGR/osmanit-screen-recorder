<?php
// Everyone who has been given an unlock code, newest first, with a search box over the lot.
//
// It reads the same customers.csv the generator writes, so a code issued on the previous page is already
// here when this one loads. Nothing to press, nothing to sync.
//
// Lives behind the same password as index.php (cPanel -> Directory Privacy). Protect the folder, not the file.

declare(strict_types=1);

const LEDGER = __DIR__ . '/customers.csv';
const COLUMNS = ['Date', 'Name', 'Phone', 'DeviceId', 'Code', 'Paid', 'Note'];

// str_starts_with arrived in PHP 8. Plenty of shared hosts still run 7.4, and a missing function there is a
// blank white page rather than a warning, so the page carries its own.
if (!function_exists('str_starts_with')) {
    function str_starts_with(string $haystack, string $needle): bool {
        return strncmp($haystack, $needle, strlen($needle)) === 0;
    }
}

/** Every row in the ledger, newest first. Returns an empty list when nobody has bought yet. */
function readLedger(): array {
    if (!is_file(LEDGER)) return [];
    $rows = [];
    if (($handle = fopen(LEDGER, 'r')) !== false) {
        $header = fgetcsv($handle);
        while (($row = fgetcsv($handle)) !== false) {
            if (count(array_filter($row, 'strlen')) === 0) continue;   // skip blank lines
            $rows[] = array_combine(COLUMNS, array_pad(array_slice($row, 0, 7), 7, ''));
        }
        fclose($handle);
    }
    return array_reverse($rows);
}

/** Digits only, so a number saved as "+880 1700-000000" still opens the right WhatsApp chat. */
function waNumber(string $phone): string {
    $digits = preg_replace('/\D+/', '', $phone) ?? '';
    if ($digits === '') return '';
    if (str_starts_with($digits, '0')) $digits = '880' . substr($digits, 1);   // local 01... -> 8801...
    return $digits;
}

$message = null;
$warning = null;

/** Writes the whole list back, keeping a .bak of what was there first. */
function writeLedger(array $rows): bool {
    if (is_file(LEDGER)) @copy(LEDGER, LEDGER . '.bak');
    $handle = fopen(LEDGER, 'w');
    if ($handle === false) return false;
    fputcsv($handle, COLUMNS);
    // Back to oldest-first, the order the generators append in
    foreach (array_reverse($rows) as $row) {
        fputcsv($handle, [$row['Date'], $row['Name'], $row['Phone'], $row['DeviceId'], $row['Code'], $row['Paid'], $row['Note']]);
    }
    fclose($handle);
    return true;
}

// --- removing a record ----------------------------------------------------------------------------------------
// This takes the sale out of your list. It does NOT take the unlock away from the customer: the code is worked
// out from their device ID and the secret, never stored or checked anywhere, so a phone that is unlocked stays
// unlocked. The only way to invalidate codes is to change the secret, which invalidates everyone's at once.
if (($_POST['action'] ?? '') === 'delete') {
    $date = (string)($_POST['date'] ?? '');
    $device = (string)($_POST['device'] ?? '');
    $kept = [];
    $removed = null;
    foreach (readLedger() as $row) {
        if ($removed === null && $row['Date'] === $date && $row['DeviceId'] === $device) {
            $removed = $row;
            continue;
        }
        $kept[] = $row;
    }
    if ($removed === null) {
        $warning = 'That record was not found — it may already have been removed.';
    } elseif (writeLedger($kept)) {
        $who = $removed['Name'] !== '' ? $removed['Name'] : $removed['DeviceId'];
        $message = "Removed the record for $who. That phone stays unlocked.";
    } else {
        $warning = 'Could not write customers.csv — check the folder is writable.';
    }
}

// --- merging a ledger kept on the computer -------------------------------------------------------------------
// The desktop tool writes its own customers.csv. Uploading it here folds those sales in, skipping any row
// already present, so the two tools end up with one list instead of two halves.
if (($_POST['action'] ?? '') === 'merge' && isset($_FILES['csv']) && $_FILES['csv']['error'] === UPLOAD_ERR_OK) {
    $existing = [];
    foreach (readLedger() as $row) {
        $existing[$row['Date'] . '|' . $row['DeviceId']] = true;
    }
    $added = 0;
    if (($in = fopen($_FILES['csv']['tmp_name'], 'r')) !== false) {
        $header = fgetcsv($in);
        $new = is_file(LEDGER) ? false : true;
        if (($out = fopen(LEDGER, 'a')) !== false) {
            if ($new) fputcsv($out, COLUMNS);
            while (($row = fgetcsv($in)) !== false) {
                if (count($row) < 5) continue;
                $key = ($row[0] ?? '') . '|' . ($row[3] ?? '');
                if (isset($existing[$key])) continue;
                fputcsv($out, array_pad(array_slice($row, 0, 7), 7, ''));
                $existing[$key] = true;
                $added++;
            }
            fclose($out);
        }
        fclose($in);
    }
    $message = $added === 0 ? 'Nothing new in that file.' : "$added sale" . ($added === 1 ? '' : 's') . ' added.';
}

// --- the whole list as a download -----------------------------------------------------------------------------
if (($_GET['download'] ?? '') === '1' && is_file(LEDGER)) {
    header('Content-Type: text/csv; charset=utf-8');
    header('Content-Disposition: attachment; filename="customers-' . date('Y-m-d') . '.csv"');
    readfile(LEDGER);
    exit;
}

$rows = readLedger();
$total = count($rows);
$thisMonth = 0;
$earnings = 0.0;
foreach ($rows as $row) {
    if (str_starts_with($row['Date'], date('Y-m'))) $thisMonth++;
    $earnings += (float)preg_replace('/[^0-9.]/', '', $row['Paid']);
}
?><!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Customers — Screen Recorder Premium</title>
<meta name="robots" content="noindex, nofollow">

<link rel="icon" href="/assets/favicon.ico" sizes="any">
<link rel="icon" type="image/png" sizes="32x32" href="/assets/favicon-32.png">
<link rel="icon" type="image/png" sizes="16x16" href="/assets/favicon-16.png">
<link rel="apple-touch-icon" sizes="180x180" href="/assets/apple-touch-icon.png">

<style>
  :root{--ink:#0a0604;--ink2:#100a07;--panel:#150e0a;--panel2:#1c1410;--text:#f5eee7;--dim:#85766a;
        --line:rgba(255,184,120,.16);--line2:rgba(255,184,120,.3);--ember:#ff6a13;--amber:#ffb52e;--good:#3ddc97}
  @media (prefers-color-scheme: light){
    :root{--ink:#faf6f1;--ink2:#f3ece4;--panel:#fff;--panel2:#f6efe8;--text:#21150d;--dim:#80736a;
          --line:rgba(110,60,10,.14);--line2:rgba(110,60,10,.28);--ember:#e5560a;--amber:#b86500}
  }
  *{box-sizing:border-box}
  html{font-size:17px}
  body{margin:0;padding:22px 16px 70px;background:var(--ink);color:var(--text);
       font:1rem/1.6 system-ui,-apple-system,"Segoe UI",Roboto,"Noto Sans Bengali",sans-serif}
  main{max-width:1000px;margin:0 auto}

  header{display:flex;align-items:center;gap:11px;margin-bottom:20px;flex-wrap:wrap}
  header img{width:32px;height:32px;border-radius:9px}
  h1{font-size:1.15rem;margin:0;font-weight:700}
  header .spacer{flex:1}
  .link{color:var(--amber);text-decoration:none;font-size:.9rem;border:1px solid var(--line2);
        border-radius:9px;padding:7px 13px;white-space:nowrap}
  .link:hover{border-color:var(--amber)}

  .stats{display:grid;grid-template-columns:repeat(3,1fr);gap:12px;margin-bottom:18px}
  @media (max-width:520px){.stats{grid-template-columns:1fr 1fr}}
  .stat{background:var(--panel);border:1px solid var(--line);border-radius:13px;padding:14px 16px}
  .stat b{display:block;font-size:1.5rem;line-height:1.25;color:var(--amber)}
  .stat span{color:var(--dim);font-size:.82rem}

  .note{background:var(--panel2);border:1px solid var(--line2);border-radius:11px;
        padding:11px 14px;margin-bottom:16px;color:var(--good);font-size:.92rem}

  #q{width:100%;padding:13px 15px;border-radius:12px;border:1px solid var(--line);
     background:var(--panel);color:var(--text);font:inherit;margin-bottom:6px}
  #q:focus{outline:2px solid var(--amber);outline-offset:1px}
  .count{color:var(--dim);font-size:.82rem;margin:0 0 14px;min-height:1.2em}

  .wrap{background:var(--panel);border:1px solid var(--line);border-radius:14px;overflow:auto}
  table{width:100%;border-collapse:collapse;font-size:.92rem}
  th{position:sticky;top:0;background:var(--panel2);text-align:start;font-size:.74rem;letter-spacing:.07em;
     text-transform:uppercase;color:var(--dim);padding:11px 13px;white-space:nowrap;border-bottom:1px solid var(--line)}
  td{padding:12px 13px;border-bottom:1px solid var(--line);vertical-align:top}
  tr:last-child td{border-bottom:0}
  tr:hover td{background:var(--panel2)}
  .mono{font-family:ui-monospace,Menlo,Consolas,monospace;font-size:.86rem;white-space:nowrap}
  .code{color:var(--amber);cursor:pointer}
  .code:hover{text-decoration:underline}
  .name{font-weight:600}
  td a{color:inherit;text-decoration:none;border-bottom:1px dotted var(--line2)}
  td a:hover{color:var(--amber)}
  .dim{color:var(--dim)}
  .empty{padding:44px 20px;text-align:center;color:var(--dim)}
  .note.bad{color:var(--ember)}
  /* A record is removed rarely and never by accident, so the control stays quiet until the row is hovered */
  .del{margin:0}
  .del button{background:none;border:0;color:var(--dim);cursor:pointer;font-size:1.15rem;line-height:1;
              padding:2px 7px;border-radius:7px;opacity:.35}
  tr:hover .del button{opacity:1}
  .del button:hover{color:var(--ember);background:var(--ink2)}

  details{margin-top:18px}
  summary{cursor:pointer;color:var(--dim);font-size:.88rem;padding:6px 0}
  summary:hover{color:var(--amber)}
  .merge{background:var(--panel);border:1px solid var(--line);border-radius:12px;padding:16px;margin-top:8px}
  .merge p{margin:0 0 12px;color:var(--dim);font-size:.9rem}
  input[type=file]{color:var(--dim);font:inherit;font-size:.9rem;width:100%}
  button{margin-top:12px;padding:11px 18px;border:0;border-radius:10px;cursor:pointer;font:inherit;font-weight:700;
         background:linear-gradient(135deg,var(--ember),var(--amber));color:#2a1300}
</style>
</head>
<body>
<main>

  <header>
    <img src="/assets/apple-touch-icon.png" alt="" width="32" height="32">
    <h1>Premium customers</h1>
    <span class="spacer"></span>
    <a class="link" href="index.php">Issue a code</a>
    <a class="link" href="payments.php">Payments</a>
    <?php if ($total): ?><a class="link" href="?download=1">Download CSV</a><?php endif; ?>
  </header>

  <?php if ($message): ?><p class="note"><?= htmlspecialchars($message) ?></p><?php endif; ?>
  <?php if ($warning): ?><p class="note bad"><?= htmlspecialchars($warning) ?></p><?php endif; ?>

  <div class="stats">
    <div class="stat"><b><?= $total ?></b><span>customers</span></div>
    <div class="stat"><b><?= $thisMonth ?></b><span>this month</span></div>
    <div class="stat"><b><?= $earnings > 0 ? number_format($earnings) : '—' ?></b><span>total paid</span></div>
  </div>

  <input id="q" type="search" placeholder="Search name, phone, device ID, code, note…" autocomplete="off"
         <?= $total ? '' : 'disabled' ?>>
  <p class="count" id="count"></p>

  <div class="wrap">
    <?php if (!$total): ?>
      <p class="empty">No codes issued yet.<br>They appear here the moment you issue one.</p>
    <?php else: ?>
      <table id="t">
        <thead>
          <tr><th>Date</th><th>Customer</th><th>Device ID</th><th>Unlock code</th><th>Paid</th><th>Note</th><th></th></tr>
        </thead>
        <tbody>
        <?php foreach ($rows as $row): ?>
          <tr>
            <td class="mono dim"><?= htmlspecialchars($row['Date']) ?></td>
            <td>
              <span class="name"><?= htmlspecialchars($row['Name'] !== '' ? $row['Name'] : '—') ?></span><br>
              <?php $wa = waNumber($row['Phone']); ?>
              <?php if ($wa !== ''): ?>
                <a class="mono dim" href="https://wa.me/<?= $wa ?>" target="_blank" rel="noopener"
                   title="Message on WhatsApp"><?= htmlspecialchars($row['Phone']) ?></a>
              <?php else: ?>
                <span class="mono dim"><?= htmlspecialchars($row['Phone']) ?></span>
              <?php endif; ?>
            </td>
            <td class="mono"><?= htmlspecialchars($row['DeviceId']) ?></td>
            <td class="mono code" title="Click to copy"><?= htmlspecialchars($row['Code']) ?></td>
            <td class="mono"><?= htmlspecialchars($row['Paid']) ?></td>
            <td class="dim"><?= htmlspecialchars($row['Note']) ?></td>
            <td>
              <form method="post" class="del" onsubmit="return confirm('Remove this record from the list?\n\nThe phone stays unlocked — a code cannot be taken back.');">
                <input type="hidden" name="date" value="<?= htmlspecialchars($row['Date']) ?>">
                <input type="hidden" name="device" value="<?= htmlspecialchars($row['DeviceId']) ?>">
                <button type="submit" name="action" value="delete" title="Remove this record">&times;</button>
              </form>
            </td>
          </tr>
        <?php endforeach; ?>
        </tbody>
      </table>
    <?php endif; ?>
  </div>

  <details>
    <summary>Merge the list from the computer</summary>
    <form class="merge" method="post" enctype="multipart/form-data">
      <p>The desktop tool keeps its own <code>customers.csv</code>. Upload it here and the sales it holds are
         added to this list; anything already here is skipped, so uploading twice does no harm.</p>
      <input type="file" name="csv" accept=".csv,text/csv" required>
      <button type="submit" name="action" value="merge">Merge</button>
    </form>
  </details>

</main>

<script>
  // Filtering happens in the browser: the whole list is already on the page, so searching is instant and
  // never asks the server for anything.
  const q = document.getElementById('q');
  const count = document.getElementById('count');
  const rows = Array.from(document.querySelectorAll('#t tbody tr'));

  function filter() {
    const needle = q.value.trim().toLowerCase();
    let shown = 0;
    for (const row of rows) {
      const hit = !needle || row.textContent.toLowerCase().includes(needle);
      row.hidden = !hit;
      if (hit) shown++;
    }
    count.textContent = needle ? `${shown} of ${rows.length} shown` : '';
  }
  if (q) q.addEventListener('input', filter);

  // One tap puts a code on the clipboard, which is how it gets into a WhatsApp reply
  for (const cell of document.querySelectorAll('.code')) {
    cell.addEventListener('click', () => {
      navigator.clipboard?.writeText(cell.textContent.trim()).then(() => {
        const was = cell.textContent;
        cell.textContent = 'copied';
        setTimeout(() => { cell.textContent = was; }, 900);
      });
    });
  }
</script>
</body>
</html>
