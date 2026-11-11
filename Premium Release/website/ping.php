<?php
// The premium app reports here at most once a day (see UsagePing.kt). Each phone has its own anonymous id, so a
// copy shared from one phone to another shows up as a second user, which a download count could never see.
//
// Public on purpose: the app has no password to send. All it can do is add or refresh one user row and bump
// today's counters, and every field is checked and cut to size before it is kept.

declare(strict_types=1);
require __DIR__ . '/stats-lib.php';

header('Content-Type: application/json');
header('Cache-Control: no-store');

function reply(int $status, string $body): void {
    http_response_code($status);
    echo $body;
    exit;
}

if (($_SERVER['REQUEST_METHOD'] ?? '') !== 'POST') reply(405, '{"error":"POST only"}');

$raw = (string) file_get_contents('php://input', false, null, 0, 4096);
$in = json_decode($raw, true);
if (!is_array($in)) reply(400, '{"error":"bad json"}');

$id = strtolower((string) ($in['id'] ?? ''));
if (!preg_match('/^[0-9a-f]{32}$/', $id)) reply(400, '{"error":"bad id"}');

$report = [
    'v'     => max(0, min((int) ($in['v'] ?? 0), 1000000)),
    'vn'    => stats_clean($in['vn'] ?? '', 32),
    'sdk'   => max(0, min((int) ($in['sdk'] ?? 0), 100)),
    'model' => stats_clean($in['model'] ?? '', 60),
    'src'   => stats_clean($in['src'] ?? '', 100),
    'cc'    => strtoupper(stats_clean($in['cc'] ?? '', 2)),
];
$today = date('Y-m-d');

$saved = stats_update(function (array &$data) use ($id, $report, $today) {
    $day = &stats_day($data, $today);
    $user = $data['users'][$id] ?? null;
    if ($user === null) {
        $user = ['first' => $today, 'last' => '', 'days' => 0];
        $day['new']++;
    }
    if ($user['last'] !== $today) {
        $day['active']++;
        $user['days']++;
    }
    $user['last'] = $today;
    // The source is where the app first came from, so keep the first one the phone ever reported
    if (($user['src'] ?? '') !== '') $report['src'] = $user['src'];
    $data['users'][$id] = array_merge($user, $report);
});

reply($saved ? 200 : 500, $saved ? '{"ok":true}' : '{"error":"storage"}');
