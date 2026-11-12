<?php
// The app's way in (LicencePurchase.kt):
//   GET   → the plans and payment numbers, so prices can change without a new app version
//           (?device=7K4M-92XB adds "owned": what that phone already has, for the double-payment warning)
//   POST  → {device_id, method, sender, trx}  → {status: ok|pending|error, message, code?, plan?, until?}

declare(strict_types=1);
require __DIR__ . '/lib.php';

header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');

$method = $_SERVER['REQUEST_METHOD'] ?? 'GET';
if ($method === 'GET') {
    $offer = buy_offer();
    // With ?device=, also what that phone already owns, so a second payment can be warned about before it happens
    if (isset($_GET['device'])) $offer['owned'] = buy_status((string) $_GET['device']);
    echo json_encode($offer, JSON_UNESCAPED_UNICODE);
    exit;
}
if ($method !== 'POST') {
    http_response_code(405);
    echo '{"status":"error","message":"POST only"}';
    exit;
}

$in = json_decode((string) file_get_contents('php://input', false, null, 0, 4096), true);
if (!is_array($in)) {
    http_response_code(400);
    echo json_encode(buy_error('অনুরোধটি বোঝা যায়নি।'), JSON_UNESCAPED_UNICODE);
    exit;
}

try {
    $result = buy_claim($in, buy_client_ip());
} catch (Throwable $e) {
    error_log('buy/claim.php: ' . $e->getMessage());
    $result = buy_error('সার্ভারে একটি সমস্যা হয়েছে। একটু পরে আবার চেষ্টা করুন, বা WhatsApp-এ যোগাযোগ করুন।');
}
echo json_encode($result, JSON_UNESCAPED_UNICODE);
