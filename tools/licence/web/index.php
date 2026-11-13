<?php
// Issues an unlock code from a phone, when you are away from the computer.
//
// Upload this folder to cPanel as public_html/licence/ and put a password on it
// (cPanel → Directory Privacy). Without that password anyone who guesses the address can mint codes.
//
// The secret sits in secret.php beside this file. PHP files are executed, never served as text, and the
// .htaccess here blocks the record file as well — but the password is what really protects this page.

declare(strict_types=1);

require __DIR__ . '/secret.php';   // defines LICENCE_SECRET
require __DIR__ . '/layout.php';   // the shared head, top bar and footer

const ALPHABET    = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const LEDGER      = __DIR__ . '/customers.csv';
const DEVICE_LEN  = 8;
const CODE_LEN    = 10;

/** The same three steps as the app and Make-Code.ps1. */
function encode(string $bytes, int $length): string {
    $out = '';
    for ($i = 0; $i < $length; $i++) {
        $out .= ALPHABET[ord($bytes[$i]) % strlen(ALPHABET)];
    }
    return $out;
}

function group(string $text, int $size): string {
    return implode('-', str_split($text, $size));
}

/** Accepts what a customer actually types: lower case, spaces, missing or extra dashes. */
function clean(string $deviceId): string {
    $upper = strtoupper($deviceId);
    $kept = '';
    for ($i = 0, $n = strlen($upper); $i < $n; $i++) {
        if (strpos(ALPHABET, $upper[$i]) !== false) {
            $kept .= $upper[$i];
        }
    }
    return $kept;
}

function unlockCode(string $cleanDeviceId): string {
    $signature = hash_hmac('sha256', 'SRP1:' . $cleanDeviceId, LICENCE_SECRET, true);
    return group(encode($signature, CODE_LEN), 4);
}

/** Valid up to and including $lastDay (days since 1970-01-01 UTC). Same as Licence.timedCodeFor in the app. */
function timedCode(string $cleanDeviceId, int $lastDay, string $secret = LICENCE_SECRET): string {
    $day = ALPHABET[($lastDay >> 10) & 31] . ALPHABET[($lastDay >> 5) & 31] . ALPHABET[$lastDay & 31];
    $signature = hash_hmac('sha256', 'SRP2:' . $cleanDeviceId . ':' . $lastDay, $secret, true);
    return group($day . encode($signature, 9), 4);
}

function earlierSale(string $deviceId): ?array {
    if (!is_file(LEDGER)) return null;
    $found = null;
    if (($handle = fopen(LEDGER, 'r')) !== false) {
        while (($row = fgetcsv($handle)) !== false) {
            if (isset($row[3]) && $row[3] === $deviceId) $found = $row;
        }
        fclose($handle);
    }
    return $found;
}

/**
 * The app, Make-Code.ps1 and this page must produce the same code or a customer pays and still can't unlock.
 * This is the same vector the app's unit test pins (LicenceTest), checked here on every load, so a PHP version
 * that behaves differently is caught by you rather than by a customer.
 */
function selfCheckPasses(): bool {
    $signature = hash_hmac('sha256', 'SRP1:7K4M92XB', 'test-secret-do-not-use-in-a-build', true);
    return group(encode($signature, CODE_LEN), 4) === 'HJVG-MKVP-DG'
        && timedCode('7K4M92XB', 20800, 'test-secret-do-not-use-in-a-build') === 'MA0T-RX87-N1WA';
}

$healthy = selfCheckPasses();
$error = null;
$issued = null;
$repeat = null;

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    $cleanId = clean($_POST['device_id'] ?? '');
    if (strlen($cleanId) !== DEVICE_LEN) {
        $error = 'A device ID is 8 characters, like 7K4M-92XB.';
    } else {
        $deviceId = group($cleanId, 4);
        // 0 = lifetime; otherwise the code lasts this many days, counting today
        $days = max(0, min((int) ($_POST['days'] ?? 0), 3650));
        $until = null;
        if ($days > 0) {
            $lastDay = intdiv(time(), 86400) - 1 + $days;
            $code = timedCode($cleanId, $lastDay);
            $until = gmdate('d/m/Y', $lastDay * 86400);
        } else {
            $code = unlockCode($cleanId);
        }
        $repeat = earlierSale($deviceId);
        $note = trim((string)($_POST['note'] ?? ''));
        if ($until !== null) $note = ($note !== '' ? $note . ' · ' : '') . 'until ' . $until;

        if (($_POST['action'] ?? '') === 'save') {
            $row = [
                date('Y-m-d H:i'),
                trim((string)($_POST['name'] ?? '')),
                trim((string)($_POST['phone'] ?? '')),
                $deviceId,
                $code,
                trim((string)($_POST['paid'] ?? '')),
                $note,
            ];
            $new = !is_file(LEDGER);
            if (($handle = fopen(LEDGER, 'a')) !== false) {
                if ($new) fputcsv($handle, ['Date', 'Name', 'Phone', 'DeviceId', 'Code', 'Paid', 'Note']);
                fputcsv($handle, $row);
                fclose($handle);
            } else {
                $error = 'Could not write customers.csv — check the folder is writable.';
            }
        }
        $issued = ['deviceId' => $deviceId, 'code' => $code, 'until' => $until,
                   'saved' => ($_POST['action'] ?? '') === 'save'];
    }
}

licence_head('Issue a code', <<<'CSS'
  label{display:block;font-size:.82rem;font-weight:600;color:var(--dim);margin:14px 0 6px}
  label:first-child{margin-top:0}
  .row label:first-child{margin-top:14px}
  .row{display:grid;grid-template-columns:1fr 1fr;gap:0 12px}
  @media (max-width:480px){.row{grid-template-columns:1fr}}
  input,select{width:100%;padding:11px 13px;border-radius:10px;border:1px solid var(--line2);
        background:var(--panel2);color:var(--text);font:inherit}
  input:focus,select:focus{outline:2px solid var(--amber);outline-offset:1px;border-color:transparent}
  #device_id{font-family:var(--mono);letter-spacing:.08em;text-transform:uppercase}
  .actions{display:flex;gap:10px;margin-top:20px;flex-wrap:wrap}
  .actions .btn{flex:1;justify-content:center;padding:12px 16px;font-size:.95rem}
  .result{text-align:center;border-color:var(--line2)}
  .code{font-family:var(--mono);font-size:1.75rem;font-weight:700;letter-spacing:.08em;color:var(--amber);
        margin:4px 0 6px;word-break:break-all;cursor:pointer;background:none;border:0;padding:0}
  .code:hover{text-decoration:underline dotted}
  .meta{color:var(--dim);font-size:.85rem;margin:0}
  .saved{color:var(--good);font-size:.88rem;margin:10px 0 0;font-weight:600}
CSS);
licence_top('Issue a code', 'Make an unlock code for one phone, by hand.', '', true);
?>

  <?php if (!$healthy): ?>
    <p class="note bad"><strong>Do not issue codes from this page.</strong> This server produces different codes
    from the app, so anything issued here will not unlock. Use Make-Code.ps1 on the computer instead.</p>
  <?php endif; ?>

  <?php if ($error): ?><p class="note bad"><?= htmlspecialchars($error) ?></p><?php endif; ?>

  <?php if ($issued): ?>
    <div class="card result">
      <button type="button" class="code" id="code" title="Click to copy"><?= htmlspecialchars($issued['code']) ?></button>
      <p class="meta">for device <span class="mono"><?= htmlspecialchars($issued['deviceId']) ?></span> ·
        <?= $issued['until'] ? 'valid until ' . htmlspecialchars($issued['until']) : 'lifetime' ?></p>
      <?php if ($issued['saved']): ?>
        <p class="saved">✓ Saved to the customer list</p>
      <?php endif; ?>
    </div>
  <?php endif; ?>

  <?php if ($repeat && !($issued['saved'] ?? false)): ?>
    <p class="note warn">Already issued to <?= htmlspecialchars($repeat[1]) ?> on <?= htmlspecialchars($repeat[0]) ?>.</p>
  <?php endif; ?>

  <form method="post" class="card">
    <label for="device_id">Device ID</label>
    <input id="device_id" name="device_id" placeholder="7K4M-92XB" autocapitalize="characters"
           autocomplete="off" required value="<?= htmlspecialchars($_POST['device_id'] ?? '') ?>">

    <label for="days">Plan</label>
    <?php $daysNow = (int) ($_POST['days'] ?? 0); ?>
    <select id="days" name="days">
      <?php foreach ([0 => 'Lifetime', 30 => '1 month (30 days)', 60 => '2 months (60 days)',
                      90 => '3 months (90 days)', 180 => '6 months (180 days)'] as $d => $label): ?>
        <option value="<?= $d ?>" <?= $daysNow === $d ? 'selected' : '' ?>><?= $label ?></option>
      <?php endforeach; ?>
    </select>

    <div class="row">
      <div>
        <label for="name">Customer name</label>
        <input id="name" name="name" autocomplete="off" value="<?= htmlspecialchars($_POST['name'] ?? '') ?>">
      </div>
      <div>
        <label for="phone">WhatsApp / phone</label>
        <input id="phone" name="phone" autocomplete="off" inputmode="tel" value="<?= htmlspecialchars($_POST['phone'] ?? '') ?>">
      </div>
    </div>

    <div class="row">
      <div>
        <label for="paid">Amount paid</label>
        <input id="paid" name="paid" autocomplete="off" inputmode="decimal" value="<?= htmlspecialchars($_POST['paid'] ?? '') ?>">
      </div>
      <div>
        <label for="note">Note</label>
        <input id="note" name="note" autocomplete="off" value="<?= htmlspecialchars($_POST['note'] ?? '') ?>">
      </div>
    </div>

    <div class="actions">
      <button type="submit" name="action" value="save" class="btn primary">Make code &amp; save customer</button>
      <button type="submit" name="action" value="preview" class="btn">Just show the code</button>
    </div>
  </form>
<?php licence_foot(<<<'JS'
<script>
  // One click puts the code on the clipboard, ready for a WhatsApp reply
  const code = document.getElementById('code');
  if (code) code.addEventListener('click', () => {
    navigator.clipboard?.writeText(code.textContent.trim()).then(() => {
      const was = code.textContent;
      code.textContent = 'Copied';
      setTimeout(() => { code.textContent = was; }, 900);
    });
  });
</script>
JS);
