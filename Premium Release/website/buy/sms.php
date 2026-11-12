<?php
// The phone that holds the bKash and Nagad SIMs forwards every incoming SMS here (an "SMS to URL" forwarder
// app does that). Payments are pulled out and kept; everything else is ignored.
//
//   https://www.osmanit.online/screenrecorder/buy/sms.php?key=<SMS_KEY from config.php>
//
// Accepts JSON or an ordinary form post, with the sender in "from" (or "sender") and the message in "text"
// (or "message", "body", "msg"), which covers what the common forwarder apps send.
//
// The key is what keeps strangers from posting a made-up "You have received Tk 499" here. Only messages whose
// sender is bKash or Nagad themselves are believed, so an SMS someone types up and sends to the phone from an
// ordinary number is ignored too.

declare(strict_types=1);
require __DIR__ . '/lib.php';

header('Content-Type: application/json');
header('Cache-Control: no-store');

function sms_reply(int $status, array $body): void {
    http_response_code($status);
    echo json_encode($body, JSON_UNESCAPED_UNICODE);
    exit;
}

$key = (string) ($_GET['key'] ?? $_SERVER['HTTP_X_SMS_KEY'] ?? '');
if (SMS_KEY === '' || !hash_equals(SMS_KEY, $key)) sms_reply(403, ['error' => 'forbidden']);

$raw = (string) file_get_contents('php://input', false, null, 0, 16384);
$in = json_decode($raw, true);
if (!is_array($in)) $in = $_POST ?: $_GET;

$pick = function (array $names) use ($in): string {
    foreach ($names as $n) if (isset($in[$n]) && is_scalar($in[$n])) return trim((string) $in[$n]);
    return '';
};
$from = $pick(['from', 'sender', 'phone', 'number', 'address']);
$text = $pick(['text', 'message', 'body', 'msg', 'content', 'sms']);
if ($text === '') sms_reply(400, ['error' => 'no text']);

// Everything that arrives is logged, so a payment whose wording we didn't expect can be found and fixed
buy_ensure_dir();
@file_put_contents(BUY_SMS_LOG, date('Y-m-d H:i:s') . "\t" . $from . "\t" . str_replace(["\r", "\n"], ' ', $text) . "\n",
    FILE_APPEND | LOCK_EX);

if (!preg_match('/^(bkash|nagad)$/i', preg_replace('/[^A-Za-z]/', '', $from) ?? '')) {
    sms_reply(200, ['ok' => true, 'ignored' => 'not from bKash or Nagad']);
}

$payment = buy_parse_sms($from, $text);
if ($payment === null) sms_reply(200, ['ok' => true, 'ignored' => 'not an incoming payment']);

$isNew = buy_update(function (array &$data) use ($payment) {
    if (isset($data['payments'][$payment['trx']])) return false;
    $data['payments'][$payment['trx']] = $payment + ['at' => date('Y-m-d H:i:s')];
    return true;
});

sms_reply(200, ['ok' => true, 'trx' => $payment['trx'], 'amount' => $payment['amount'], 'new' => $isNew]);
