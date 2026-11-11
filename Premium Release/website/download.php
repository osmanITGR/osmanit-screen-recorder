<?php
// Counts every APK download, then hands over the file.
//
// Nobody links here directly. .htaccess quietly routes every request for ScreenRecorder-Premium-*.apk to this
// script, so the download button, a link pasted into WhatsApp and the in-app updater all keep using the plain
// APK address and all get counted. The bytes sent are the file's own, so the updater's SHA-256 check still
// passes.
//
// The in-app updater identifies itself as Android's own HTTP client ("Dalvik/..."), which is how an update is
// told apart from a download on the website. Link previews (WhatsApp, Facebook, Telegram) and search engine
// crawlers fetch the link too; they are not people, so they are not counted.

declare(strict_types=1);
require __DIR__ . '/stats-lib.php';

$name = (string) ($_GET['f'] ?? '');
$path = __DIR__ . '/' . $name;
if (!preg_match('/^ScreenRecorder-Premium-[0-9A-Za-z.\-]+\.apk$/', $name) || !is_file($path)) {
    http_response_code(404);
    header('Content-Type: text/plain; charset=utf-8');
    echo "Not found\n";
    exit;
}

$method = $_SERVER['REQUEST_METHOD'] ?? 'GET';
$agent = (string) ($_SERVER['HTTP_USER_AGENT'] ?? '');
$range = (string) ($_SERVER['HTTP_RANGE'] ?? '');
$isBot = $agent === '' || preg_match('/bot|crawl|spider|preview|WhatsApp|facebookexternalhit|Slack|Discord|Telegram/i', $agent);
// A resumed download asks for the rest of the file; only the request that starts at byte 0 is a new download
$isStart = $range === '' || preg_match('/^bytes=0-/', $range);

if ($method === 'GET' && !$isBot && $isStart) {
    $kind = stripos($agent, 'Dalvik') === 0 ? 'update' : 'web';
    stats_update(function (array &$data) use ($kind) {
        $data['downloads'][$kind] = ($data['downloads'][$kind] ?? 0) + 1;
        $day = &stats_day($data, date('Y-m-d'));
        $day[$kind]++;
    });
}

// The whole file, every time. Ranges are not offered, so a client never gets a partial body it didn't expect.
header('Content-Type: application/vnd.android.package-archive');
header('Content-Length: ' . filesize($path));
header('Content-Disposition: attachment; filename="' . $name . '"');
header('Accept-Ranges: none');
// Private: a shared cache in between would hand the file out without asking here, and those downloads would go uncounted
header('Cache-Control: private, max-age=0');
if ($method === 'HEAD') exit;

while (ob_get_level() > 0) ob_end_clean();
readfile($path);
