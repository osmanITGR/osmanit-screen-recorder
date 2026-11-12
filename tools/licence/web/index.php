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
?><!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Issue a code — Screen Recorder Premium</title>
<meta name="robots" content="noindex, nofollow">

<link rel="icon" href="/assets/favicon.ico" sizes="any">
<link rel="icon" type="image/png" sizes="32x32" href="/assets/favicon-32.png">
<link rel="icon" type="image/png" sizes="16x16" href="/assets/favicon-16.png">
<link rel="apple-touch-icon" sizes="180x180" href="/assets/apple-touch-icon.png">
<style>
  :root{--ink:#0a0604;--panel:#150e0a;--panel2:#1c1410;--text:#f5eee7;--dim:#85766a;
        --line:rgba(255,184,120,.16);--ember:#ff6a13;--amber:#ffb52e;--bad:#ff6b6b;--good:#3ddc97}
  *{box-sizing:border-box}
  body{margin:0;padding:24px 16px 64px;background:var(--ink);color:var(--text);
       font:17px/1.65 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}
  main{max-width:520px;margin:0 auto}
  h1{font-size:1.25rem;margin:0 0 2px}
  .sub{color:var(--dim);font-size:.9rem;margin:0}
  .head{display:flex;align-items:center;gap:11px;margin-bottom:22px;flex-wrap:wrap}
  .head img{width:32px;height:32px;border-radius:9px}
  .head a.link{margin-inline-start:auto;color:var(--amber);text-decoration:none;font-size:.9rem;
               border:1px solid var(--line);border-radius:9px;padding:7px 13px;white-space:nowrap}
  .head a.link:hover{border-color:var(--amber)}
  .card{background:var(--panel);border:1px solid var(--line);border-radius:14px;padding:18px;margin-bottom:16px}
  label{display:block;font-size:.85rem;color:var(--dim);margin:12px 0 5px}
  label:first-child{margin-top:0}
  input,select{width:100%;padding:12px 13px;border-radius:10px;border:1px solid var(--line);
        background:var(--panel2);color:var(--text);font:inherit}
  input:focus{outline:2px solid var(--amber);outline-offset:1px}
  button{width:100%;margin-top:18px;padding:14px;border:0;border-radius:11px;cursor:pointer;
         background:linear-gradient(135deg,var(--ember),var(--amber));color:#2a1300;font:inherit;font-weight:700}
  .code{font-family:ui-monospace,Menlo,Consolas,monospace;font-size:1.6rem;letter-spacing:.06em;
        text-align:center;color:var(--amber);margin:6px 0 2px;word-break:break-all}
  .meta{text-align:center;color:var(--dim);font-size:.82rem;margin:0}
  .warn{color:var(--amber);font-size:.9rem;margin:0 0 12px}
  .bad{color:var(--bad);font-size:.9rem;margin:0 0 12px}
  .good{color:var(--good);font-size:.9rem;margin:10px 0 0;text-align:center}
</style>
</head>
<body>
<main>
  <div class="head">
    <img src="/assets/apple-touch-icon.png" alt="" width="32" height="32">
    <div>
      <h1>Screen Recorder Premium</h1>
      <p class="sub">Issue an unlock code for one phone.</p>
    </div>
    <a class="link" href="customers.php">Customers &rarr;</a>
  </div>

  <?php if (!$healthy): ?>
    <p class="bad"><strong>Do not issue codes from this page.</strong> This server produces different codes
    from the app, so anything issued here will not unlock. Use Make-Code.ps1 on the computer instead.</p>
  <?php endif; ?>

  <?php if ($error): ?><p class="bad"><?= htmlspecialchars($error) ?></p><?php endif; ?>

  <?php if ($issued): ?>
    <div class="card">
      <p class="code"><?= htmlspecialchars($issued['code']) ?></p>
      <p class="meta">for device <?= htmlspecialchars($issued['deviceId']) ?> ·
        <?= $issued['until'] ? 'valid until ' . htmlspecialchars($issued['until']) : 'lifetime' ?></p>
      <?php if ($issued['saved']): ?>
        <p class="good">Saved to customers.csv</p>
      <?php endif; ?>
    </div>
  <?php endif; ?>

  <?php if ($repeat && !($issued['saved'] ?? false)): ?>
    <p class="warn">Already issued to <?= htmlspecialchars($repeat[1]) ?> on <?= htmlspecialchars($repeat[0]) ?>.</p>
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

    <label for="name">Customer name</label>
    <input id="name" name="name" autocomplete="off" value="<?= htmlspecialchars($_POST['name'] ?? '') ?>">

    <label for="phone">WhatsApp / phone</label>
    <input id="phone" name="phone" autocomplete="off" value="<?= htmlspecialchars($_POST['phone'] ?? '') ?>">

    <label for="paid">Amount paid</label>
    <input id="paid" name="paid" autocomplete="off" value="<?= htmlspecialchars($_POST['paid'] ?? '') ?>">

    <label for="note">Note</label>
    <input id="note" name="note" autocomplete="off" value="<?= htmlspecialchars($_POST['note'] ?? '') ?>">

    <button type="submit" name="action" value="save">Make code &amp; save customer</button>
    <button type="submit" name="action" value="preview"
            style="background:none;border:1px solid var(--line);color:var(--dim);font-weight:400;margin-top:10px">
      Just show the code
    </button>
  </form>
</main>
</body>
</html>
