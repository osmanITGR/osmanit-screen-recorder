<?php
// Everything the automatic sale needs: the plans, the payment numbers, reading bKash and Nagad SMS, making the
// unlock code, and the one JSON file that remembers payments and what each phone has bought.
//
// Used by index.php (the page people buy from), claim.php (the same thing for the app) and sms.php (where the
// phone holding the SIMs forwards each incoming payment SMS). Never served on its own: see .htaccess.

declare(strict_types=1);

require __DIR__ . '/config.php';   // LICENCE_SECRET, SMS_KEY, and optionally LEDGER_FILE

date_default_timezone_set('Asia/Dhaka');

const BUY_DATA  = __DIR__ . '/data';
const BUY_STORE = BUY_DATA . '/store.json';
const BUY_LOCK  = BUY_DATA . '/store.lock';
const BUY_SMS_LOG = BUY_DATA . '/sms.log';

/**
 * Wrong answers (someone else's TrxID, the wrong sender number) one address may give in an hour before it is
 * asked to wait. "Not arrived yet" doesn't count: the app asks that every few seconds while the SMS is on its
 * way, and many phones in Bangladesh share one carrier address.
 */
const BUY_ATTEMPTS_PER_HOUR = 20;

/**
 * Days are whole 30-day blocks, so "1 month" means the same to everyone whatever the calendar month.
 *
 * A payment only buys a plan when it is that plan's price, or above it by no more than "extra": room for a
 * customer who adds the charge on top (50-55, 95-100, 140-150, 250-260, 499-510). Anything else - 300, 1000,
 * money sent for some other reason - unlocks nothing and waits on licence/payments.php for you to sort out.
 * Keep the ranges from overlapping.
 */
const PLANS = [
    ['id' => 'm1',   'label' => '১ মাস',    'price' => 50,  'extra' => 5,  'days' => 30],
    ['id' => 'm2',   'label' => '২ মাস',    'price' => 95,  'extra' => 5,  'days' => 60],
    ['id' => 'm3',   'label' => '৩ মাস',    'price' => 140, 'extra' => 10, 'days' => 90],
    ['id' => 'm6',   'label' => '৬ মাস',    'price' => 250, 'extra' => 10, 'days' => 180],
    ['id' => 'life', 'label' => 'লাইফটাইম', 'price' => 499, 'extra' => 11, 'days' => null],
];

/** Where people pay. "action" is the menu item they pick in the bKash or Nagad app. */
const METHODS = [
    ['id' => 'bkash',          'label' => 'bKash (পার্সোনাল)', 'number' => '01869368065', 'action' => 'Send Money'],
    ['id' => 'bkash_merchant', 'label' => 'bKash (মার্চেন্ট)',  'number' => '01625251930', 'action' => 'Payment'],
    ['id' => 'nagad',          'label' => 'Nagad (পার্সোনাল)', 'number' => '01625251930', 'action' => 'Send Money'],
];

// ---- codes: the same steps as Licence.kt, Make-Code.ps1 and licence/index.php ---------------------------------

const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';

function buy_encode(string $bytes, int $length): string {
    $out = '';
    for ($i = 0; $i < $length; $i++) $out .= ALPHABET[ord($bytes[$i]) % 32];
    return $out;
}

function buy_group(string $text): string {
    return implode('-', str_split($text, 4));
}

/** Upper case, and only characters a device ID or code can contain. */
function buy_clean(string $text): string {
    return preg_replace('/[^' . ALPHABET . ']/', '', strtoupper($text)) ?? '';
}

function buy_lifetime_code(string $cleanDeviceId, string $secret = LICENCE_SECRET): string {
    return buy_group(buy_encode(hash_hmac('sha256', 'SRP1:' . $cleanDeviceId, $secret, true), 10));
}

/** Valid up to and including $lastDay, counted in days since 1970-01-01 UTC. */
function buy_timed_code(string $cleanDeviceId, int $lastDay, string $secret = LICENCE_SECRET): string {
    $day = ALPHABET[($lastDay >> 10) & 31] . ALPHABET[($lastDay >> 5) & 31] . ALPHABET[$lastDay & 31];
    $signature = buy_encode(hash_hmac('sha256', 'SRP2:' . $cleanDeviceId . ':' . $lastDay, $secret, true), 9);
    return buy_group($day . $signature);
}

/** The vectors the app's LicenceTest pins. If this server disagreed, a customer would pay and not unlock. */
function buy_self_check(): bool {
    $s = 'test-secret-do-not-use-in-a-build';
    return buy_lifetime_code('7K4M92XB', $s) === 'HJVG-MKVP-DG'
        && buy_timed_code('7K4M92XB', 20800, $s) === BUY_TIMED_VECTOR;
}
const BUY_TIMED_VECTOR = 'MA0T-RX87-N1WA';

function buy_today(): int {
    return intdiv(time(), 86400);
}

function buy_day_text(int $day): string {
    return gmdate('d/m/Y', $day * 86400);
}

// ---- storage: one JSON file, changed only under a lock (same approach as stats-lib.php) ------------------------

function buy_ensure_dir(): void {
    if (!is_dir(BUY_DATA)) @mkdir(BUY_DATA, 0750, true);
    $guard = BUY_DATA . '/.htaccess';
    if (!is_file($guard)) @file_put_contents($guard, "Require all denied\nDeny from all\n");
}

function buy_empty(): array {
    return ['payments' => [], 'devices' => [], 'attempts' => []];
}

function buy_read(): array {
    if (!is_file(BUY_STORE)) return buy_empty();
    $data = json_decode((string) file_get_contents(BUY_STORE), true);
    return is_array($data) ? $data + buy_empty() : buy_empty();
}

/** Runs $change on the stored data and saves the result, all under one lock. Returns what $change returned. */
function buy_update(callable $change) {
    buy_ensure_dir();
    $lock = @fopen(BUY_LOCK, 'c');
    if ($lock === false) throw new RuntimeException('buy/data is not writable');
    try {
        if (!flock($lock, LOCK_EX)) throw new RuntimeException('could not lock buy/data');
        $data = buy_read();
        $result = $change($data);
        $tmp = BUY_STORE . '.tmp';
        $json = json_encode($data, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES | JSON_PRETTY_PRINT);
        if ($json === false || @file_put_contents($tmp, $json) === false || !@rename($tmp, BUY_STORE)) {
            throw new RuntimeException('could not save buy/data/store.json');
        }
        return $result;
    } finally {
        flock($lock, LOCK_UN);
        fclose($lock);
    }
}

// ---- SMS --------------------------------------------------------------------------------------------------

/** 01XXXXXXXXX from whatever was typed or written: +880, 880, spaces, dashes. Empty if it isn't a BD mobile. */
function buy_phone(string $text): string {
    $digits = preg_replace('/\D/', '', $text) ?? '';
    if (str_starts_with($digits, '880')) $digits = substr($digits, 2);
    return preg_match('/^01[3-9]\d{8}$/', $digits) ? $digits : '';
}

function buy_trx(string $text): string {
    $trx = strtoupper(preg_replace('/[^A-Za-z0-9]/', '', $text) ?? '');
    return preg_match('/^[A-Z0-9]{6,14}$/', $trx) ? $trx : '';
}

/**
 * Reads a payment out of a bKash or Nagad SMS, or returns null for anything that isn't money coming in
 * (cash out, payments we made, recharge, OTPs, offers).
 *
 *   bKash:  "You have received Tk 50.00 from 01712345678. Fee Tk 0.00. Balance Tk 550.00. TrxID BKA1B2C3D4 at ..."
 *   bKash:  "You have received payment Tk 50.00 from 01712345678. ... TrxID ..."
 *   bKash:  "Cash In Tk 500.00 from 01712345678 successful. ... TrxID ..."
 *   Nagad:  "Money Received. Amount: Tk 50.00 Sender: 01712345678 Ref: N/A TxnID: 73ABCD12 Balance: Tk ..."
 */
function buy_parse_sms(string $from, string $text): ?array {
    $flat = preg_replace('/\s+/u', ' ', $text) ?? $text;
    if (!preg_match('/received|cash ?in/i', $flat)) return null;
    if (preg_match('/cash ?out|send money to|payment to|recharge|you have sent|transferred to/i', $flat)) return null;

    if (!preg_match('/(?:TrxID|TxnID|Trx\.? ?ID|Txn\.? ?ID|Transaction ID)\s*[:\-]?\s*([A-Z0-9]{6,14})/i', $flat, $t)) return null;
    if (!preg_match('/(?:Tk\.?|BDT|৳)\s*:?\s*([\d,]+(?:\.\d+)?)/iu', $flat, $a)) return null;
    preg_match('/(?:from|Sender\s*:?)\s*(\+?(?:88)?01[3-9]\d{8})/i', $flat, $s);

    $source = stripos($from . ' ' . $flat, 'nagad') !== false ? 'nagad' : 'bkash';
    return [
        'trx'    => strtoupper($t[1]),
        'amount' => (float) str_replace(',', '', $a[1]),
        'sender' => buy_phone($s[1] ?? ''),
        'source' => $source,
    ];
}

// ---- the sale -----------------------------------------------------------------------------------------------

/** The plan this amount is the price of (allowing that plan's "extra" on top), or null if it matches none. */
function buy_plan_for(float $amount): ?array {
    foreach (PLANS as $plan) {
        if ($amount + 0.001 >= $plan['price'] && $amount - 0.001 <= $plan['price'] + $plan['extra']) return $plan;
    }
    return null;
}

function buy_method(string $id): ?array {
    foreach (METHODS as $m) if ($m['id'] === $id) return $m;
    return null;
}

/** The plans and payment numbers, as the app and the page show them. */
function buy_offer(): array {
    return ['plans' => PLANS, 'methods' => METHODS];
}

/**
 * The whole sale: checks the payment arrived and wasn't used, works out the plan from what was paid, extends
 * whatever this phone already has, and returns the code.
 *
 * Asking again with the same transaction from the same phone returns the same code, so a dropped connection or
 * a second tap never costs the customer anything.
 *
 * Result: ['status' => 'ok'|'pending'|'error', 'message' => Bengali text, and on ok: code, plan, until]
 */
function buy_claim(array $in, string $ip): array {
    $device = buy_clean((string) ($in['device_id'] ?? ''));
    $trx    = buy_trx((string) ($in['trx'] ?? ''));
    $sender = buy_phone((string) ($in['sender'] ?? ''));
    $name   = mb_substr(trim((string) ($in['name'] ?? '')), 0, 60);
    $phone  = mb_substr(trim((string) ($in['phone'] ?? '')), 0, 30);
    $method = buy_method((string) ($in['method'] ?? ''));

    if (strlen($device) !== 8) return buy_error('ডিভাইস আইডি ৮ অক্ষরের হয়, যেমন 7K4M-92XB। অ্যাপের সেটিংস থেকে কপি করে দিন।');
    if ($trx === '') return buy_error('ট্রানজেকশন আইডি (TrxID) ঠিক নেই। টাকা পাঠানোর পর আসা মেসেজ থেকে মিলিয়ে দিন।');
    if ($sender === '') return buy_error('যে নম্বর থেকে টাকা পাঠিয়েছেন সেটি ১১ সংখ্যায় দিন, যেমন 017XXXXXXXX।');
    if (!buy_self_check()) return buy_error('সার্ভারে একটি সমস্যা হয়েছে। WhatsApp-এ যোগাযোগ করুন, আমরা হাতে কোড দিয়ে দেব।');

    $now = time();
    $sale = buy_update(function (array &$data) use ($device, $trx, $sender, $ip, $now, $method, $name, $phone) {
        // Old attempts fall away so the file doesn't grow forever
        foreach ($data['attempts'] as $who => $times) {
            $data['attempts'][$who] = array_values(array_filter($times, fn($t) => $t > $now - 3600));
            if (!$data['attempts'][$who]) unset($data['attempts'][$who]);
        }
        $fail = function (array $result) use (&$data, $ip, $now) {
            $data['attempts'][$ip][] = $now;
            return $result;
        };
        if (count($data['attempts'][$ip] ?? []) >= BUY_ATTEMPTS_PER_HOUR) {
            return buy_error('অনেকবার চেষ্টা হয়েছে। এক ঘণ্টা পরে আবার চেষ্টা করুন, বা WhatsApp-এ যোগাযোগ করুন।');
        }

        $payment = $data['payments'][$trx] ?? null;
        if ($payment === null) {
            return ['status' => 'pending', 'message' =>
                'এই ট্রানজেকশনের টাকা এখনো আমাদের কাছে পৌঁছায়নি। সাধারণত ১-২ মিনিট লাগে — আমরা নিজে থেকেই আবার দেখছি। '
                . 'দয়া করে আবার টাকা পাঠাবেন না; এই একই TrxID দিয়েই আনলক হবে।'];
        }

        if (isset($payment['claimed'])) {
            if ($payment['claimed']['device'] === $device) {
                return ['status' => 'ok', 'repeat' => true] + $payment['claimed']['result'];
            }
            return $fail(buy_error('এই ট্রানজেকশন আইডি দিয়ে আগেই অন্য একটি ফোন আনলক করা হয়েছে।'));
        }

        if ($payment['sender'] !== '' && $payment['sender'] !== $sender) {
            return $fail(buy_error('যে নম্বর থেকে টাকা পাঠিয়েছেন সেটি মিলছে না। যে বিকাশ/নগদ নম্বর থেকে পাঠিয়েছেন, ঠিক সেটিই দিন।'));
        }

        $plan = buy_plan_for((float) $payment['amount']);
        if ($plan === null) {
            return $fail(buy_error('পাঠানো টাকা (' . $payment['amount'] . ' টাকা) কোনো প্ল্যানের দামের সাথে মিলছে না, '
                . 'তাই নিজে থেকে আনলক হয়নি। TrxID ' . $trx . ' দিয়ে WhatsApp-এ যোগাযোগ করুন, আমরা দেখে দেব।'));
        }

        // A phone that already has lifetime has nothing left to buy. The payment is left unused and flagged for a
        // refund, and the lifetime code is handed back, since that is usually what they were really after
        $today = buy_today();
        $owned = $data['devices'][$device] ?? ['lifetime' => false, 'until' => 0];
        if ($owned['lifetime']) {
            $data['payments'][$trx]['refund'] = ['reason' => 'already lifetime', 'device' => $device, 'at' => date('Y-m-d H:i')];
            return [
                'status'  => 'ok',
                'code'    => buy_lifetime_code($device),
                'plan'    => 'লাইফটাইম',
                'until'   => null,
                'message' => 'এই ফোনে আগেই লাইফটাইম আনলক করা আছে, তাই এই পেমেন্ট ব্যবহার করা হয়নি। '
                    . 'টাকা ফেরত পেতে WhatsApp-এ TrxID ' . $trx . ' পাঠান।',
            ];
        }

        // Paid more than once in a short time? Usually a mistake: it still counts (nothing is lost), but they are
        // told, and the sale is marked so a refund is easy to find
        $duplicates = buy_recent_payments($data, $device, $sender, $trx, $now);

        // Extend, never shorten: a renewal starts where the current plan ends, and lifetime stays lifetime
        if ($plan['days'] === null) {
            $owned = ['lifetime' => true, 'until' => 0];
            $code = buy_lifetime_code($device);
            $until = null;
        } else {
            $until = max($today - 1, (int) $owned['until']) + $plan['days'];
            $owned = ['lifetime' => false, 'until' => $until];
            $code = buy_timed_code($device, $until);
        }
        $data['devices'][$device] = $owned;

        $result = [
            'code'  => $code,
            'plan'  => $plan['label'],
            'until' => $until === null ? null : buy_day_text($until),
            'message' => ($until === null
                ? 'ধন্যবাদ! লাইফটাইম আনলক হয়েছে।'
                : 'ধন্যবাদ! ' . buy_day_text($until) . ' পর্যন্ত আনলক থাকবে।')
                . ($duplicates
                    ? ' খেয়াল করুন: গত ২৪ ঘণ্টায় আরও পেমেন্ট পেয়েছি (TrxID ' . implode(', ', $duplicates) . ')। '
                      . 'ভুল করে একাধিকবার পাঠিয়ে থাকলে WhatsApp-এ জানান, বাড়তি টাকা ফেরত দেওয়া হবে।'
                    : ''),
        ];
        $data['payments'][$trx]['claimed'] = [
            'device' => $device, 'at' => date('Y-m-d H:i:s'), 'result' => $result,
            'name' => $name, 'phone' => $phone, 'method' => $method['id'] ?? $payment['source'],
        ];
        if ($duplicates) $data['payments'][$trx]['duplicateOf'] = $duplicates;
        return ['status' => 'ok', 'new' => true, 'paid' => $payment['amount'], 'source' => $payment['source'],
                'duplicates' => $duplicates] + $result;
    });

    if (($sale['new'] ?? false) === true) {
        buy_record($device, $sale, $trx, $sender, $name, $phone);
        unset($sale['new'], $sale['paid'], $sale['source'], $sale['duplicates']);
    }
    return $sale;
}

/**
 * Other payments in the last 24 hours that look like the same person paying again: ones already used for this
 * phone, and ones from the same number not used yet. Returns their TrxIDs.
 */
function buy_recent_payments(array $data, string $device, string $sender, string $trx, int $now): array {
    $found = [];
    foreach ($data['payments'] as $id => $p) {
        if ($id === $trx) continue;
        $claimedHere = isset($p['claimed']) && $p['claimed']['device'] === $device
            && strtotime($p['claimed']['at']) > $now - 86400;
        $unusedFromSender = !isset($p['claimed']) && $sender !== '' && ($p['sender'] ?? '') === $sender
            && strtotime($p['at'] ?? '') > $now - 86400;
        if ($claimedHere || $unusedFromSender) $found[] = (string) $id;
    }
    return $found;
}

/**
 * What a phone already has, so the page and the app can warn before anyone pays: lifetime, a plan still
 * running, or a purchase in the last 24 hours.
 */
function buy_status(string $deviceId): array {
    $device = buy_clean($deviceId);
    if (strlen($device) !== 8) return ['known' => false];
    $data = buy_read();
    $owned = $data['devices'][$device] ?? null;
    $recent = false;
    foreach ($data['payments'] as $p) {
        if (isset($p['claimed']) && $p['claimed']['device'] === $device && strtotime($p['claimed']['at']) > time() - 86400) {
            $recent = true;
            break;
        }
    }
    $active = $owned !== null && !$owned['lifetime'] && (int) $owned['until'] >= buy_today();
    return [
        'known'    => true,
        'lifetime' => $owned['lifetime'] ?? false,
        'until'    => $active ? buy_day_text((int) $owned['until']) : null,
        'recent'   => $recent,
    ];
}

function buy_error(string $message): array {
    return ['status' => 'error', 'message' => $message];
}

/** Adds the sale to the same customers.csv the licence pages show, so automatic and manual sales sit together. */
function buy_record(string $device, array $sale, string $trx, string $sender, string $name, string $phone): void {
    $ledger = defined('LEDGER_FILE') ? LEDGER_FILE : dirname(__DIR__, 2) . '/licence/customers.csv';
    $note = 'অটো · ' . ($sale['source'] === 'nagad' ? 'Nagad' : 'bKash') . ' · TrxID ' . $trx . ' · ' . $sale['plan']
        . ($sale['until'] ? ' · ' . $sale['until'] . ' পর্যন্ত' : '')
        . ($sale['duplicates'] ? ' · ⚠ সম্ভাব্য ডুপ্লিকেট (' . implode(', ', $sale['duplicates']) . ')' : '');
    $row = [date('Y-m-d H:i'), $name, $phone !== '' ? $phone : $sender, buy_group($device), $sale['code'],
            (string) $sale['paid'], $note];
    $new = !is_file($ledger);
    $handle = @fopen($ledger, 'a');
    if ($handle === false) return; // the sale itself is safe in store.json; the list is a convenience
    if (flock($handle, LOCK_EX)) {
        if ($new) fputcsv($handle, ['Date', 'Name', 'Phone', 'DeviceId', 'Code', 'Paid', 'Note']);
        fputcsv($handle, $row);
        flock($handle, LOCK_UN);
    }
    fclose($handle);
}

function buy_client_ip(): string {
    return substr((string) ($_SERVER['REMOTE_ADDR'] ?? 'unknown'), 0, 45);
}
