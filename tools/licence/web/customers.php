<?php
// Everyone who has been given an unlock code, newest first, with a search box over the lot.
//
// It reads the same customers.csv the generator writes, so a code issued on the previous page is already
// here when this one loads. Nothing to press, nothing to sync.
//
// Lives behind the same password as index.php (cPanel -> Directory Privacy). Protect the folder, not the file.

declare(strict_types=1);

require __DIR__ . '/layout.php';   // the shared head, top bar and footer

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

licence_head('Customers', <<<'CSS'
  .search{position:relative;margin-bottom:6px}
  .search svg{position:absolute;inset-inline-start:14px;top:50%;transform:translateY(-50%);color:var(--dim)}
  #q{width:100%;padding:12px 15px 12px 42px;border-radius:12px;border:1px solid var(--line2);
     background:var(--panel);color:var(--text);font:inherit}
  #q:focus{outline:2px solid var(--amber);outline-offset:1px;border-color:transparent}
  .count{color:var(--dim);font-size:.82rem;margin:0 0 12px;min-height:1.2em}
  .code{color:var(--amber);cursor:pointer}
  .code:hover{text-decoration:underline dotted}
  .name{font-weight:600}
  td a{color:inherit;text-decoration:none;border-bottom:1px dotted var(--line2)}
  td a:hover{color:var(--amber)}
  .paid{font-variant-numeric:tabular-nums}
  /* A record is removed rarely and never by accident, so the control stays quiet until the row is hovered */
  .del{margin:0}
  .del button{background:none;border:0;color:var(--dim);cursor:pointer;font-size:1.15rem;line-height:1;
              padding:2px 7px;border-radius:7px;opacity:.35}
  tr:hover .del button,.del button:focus{opacity:1}
  .del button:hover{color:var(--bad);background:var(--ink2)}
  details{margin-top:18px}
  summary{cursor:pointer;color:var(--dim);font-size:.88rem;padding:6px 0}
  summary:hover{color:var(--amber)}
  .merge p{margin:0 0 12px;color:var(--dim);font-size:.9rem}
  input[type=file]{color:var(--dim);font:inherit;font-size:.9rem;width:100%;margin-bottom:12px}
CSS);
licence_top('Customers', 'Everyone who has been given an unlock code, newest first.',
    $total ? '<a class="btn" href="?download=1">&#8595; Download CSV</a>' : '');
?>

  <?php if ($message): ?><p class="note"><?= htmlspecialchars($message) ?></p><?php endif; ?>
  <?php if ($warning): ?><p class="note bad"><?= htmlspecialchars($warning) ?></p><?php endif; ?>

  <div class="stats">
    <div class="stat"><b><?= number_format($total) ?></b><span>Customers</span></div>
    <div class="stat"><b><?= number_format($thisMonth) ?></b><span>This month</span></div>
    <div class="stat"><b><?= $earnings > 0 ? '৳' . number_format($earnings) : '—' ?></b><span>Total paid</span></div>
  </div>

  <div class="search">
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"
         stroke-linecap="round" aria-hidden="true"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
    <input id="q" type="search" placeholder="Search name, phone, device ID, code, note…" autocomplete="off"
           aria-label="Search customers" <?= $total ? '' : 'disabled' ?>>
  </div>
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
            <td class="mono paid"><?= htmlspecialchars($row['Paid']) ?></td>
            <td class="dim"><?= htmlspecialchars($row['Note']) ?></td>
            <td>
              <form method="post" class="del" onsubmit="return confirm('Remove this record from the list?\n\nThe phone stays unlocked — a code cannot be taken back.');">
                <input type="hidden" name="date" value="<?= htmlspecialchars($row['Date']) ?>">
                <input type="hidden" name="device" value="<?= htmlspecialchars($row['DeviceId']) ?>">
                <button type="submit" name="action" value="delete" title="Remove this record" aria-label="Remove this record">&times;</button>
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
    <form class="card merge" method="post" enctype="multipart/form-data" style="margin-top:8px">
      <p>The desktop tool keeps its own <code>customers.csv</code>. Upload it here and the sales it holds are
         added to this list; anything already here is skipped, so uploading twice does no harm.</p>
      <input type="file" name="csv" accept=".csv,text/csv" required>
      <button type="submit" name="action" value="merge" class="btn primary">Merge</button>
    </form>
  </details>
<?php licence_foot(<<<'JS'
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
JS);
