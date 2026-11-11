<?php
// How many people use the premium app and how often it is downloaded, on one page.
//
// Users come from ping.php (each phone reports once a day, shared copies included); downloads come from
// download.php. Both write stats-data/stats.json, which this page only reads.
//
// The page shows nothing without its password. The first one comes from password.php beside it; once it is
// changed from the page, the new one is kept as a hash in stats-data/password.json (which no request can read)
// and password.php is no longer consulted. Delete password.json on the server to go back to password.php,
// e.g. if the new password is forgotten. Protecting the folder in cPanel -> Directory Privacy does no harm.

declare(strict_types=1);
require __DIR__ . '/../stats-lib.php';

header('X-Robots-Tag: noindex, nofollow');
header('Cache-Control: no-store');

// ---- password ----------------------------------------------------------------------------------------------
if (!is_file(__DIR__ . '/password.php')) {
    http_response_code(503);
    exit('password.php is missing. Copy password.example.php to password.php and set a password in it.');
}
require __DIR__ . '/password.php';   // defines STATS_PASSWORD

const PASSWORD_FILE = STATS_DIR . '/password.json';

/** The hash of a password set from this page, or null while password.php is still the one in use. */
function saved_hash(): ?string {
    if (!is_file(PASSWORD_FILE)) return null;
    $saved = json_decode((string) file_get_contents(PASSWORD_FILE), true);
    return is_array($saved) && !empty($saved['hash']) ? (string) $saved['hash'] : null;
}

function password_ok(string $password): bool {
    $hash = saved_hash();
    return $hash !== null ? password_verify($password, $hash) : hash_equals(STATS_PASSWORD, $password);
}

/** Changes whenever the password does, so a session signed in with an old password stops working. */
function password_stamp(): string {
    return substr(hash('sha256', saved_hash() ?? ('file:' . STATS_PASSWORD)), 0, 24);
}

session_start();
if (empty($_SESSION['csrf'])) $_SESSION['csrf'] = bin2hex(random_bytes(16));
$action = (string) ($_POST['action'] ?? '');

if ($action === 'login') {
    if (password_ok((string) ($_POST['password'] ?? ''))) {
        session_regenerate_id(true);
        $_SESSION['stats_ok'] = password_stamp();
    } else {
        sleep(1);   // slows down guessing
        $wrong = true;
    }
}
if (isset($_GET['logout'])) {
    $_SESSION = [];
    session_destroy();
    header('Location: ./');
    exit;
}
$signedIn = ($_SESSION['stats_ok'] ?? '') === password_stamp();

// ---- changing the password ----------------------------------------------------------------------------------
$pwMessage = null;
$pwError = null;
if ($signedIn && $action === 'change') {
    $current = (string) ($_POST['current'] ?? '');
    $new = (string) ($_POST['new'] ?? '');
    if (!hash_equals($_SESSION['csrf'], (string) ($_POST['csrf'] ?? ''))) {
        $pwError = 'পাতাটা পুরনো হয়ে গেছে। আবার চেষ্টা করুন।';
    } elseif (!password_ok($current)) {
        sleep(1);
        $pwError = 'বর্তমান পাসওয়ার্ড ভুল।';
    } elseif (strlen($new) < 8) {
        $pwError = 'নতুন পাসওয়ার্ড অন্তত ৮ অক্ষরের হতে হবে।';
    } elseif ($new !== (string) ($_POST['confirm'] ?? '')) {
        $pwError = 'নতুন পাসওয়ার্ড দুইবার একরকম হয়নি।';
    } else {
        stats_ensure_dir();
        $json = json_encode(['hash' => password_hash($new, PASSWORD_DEFAULT), 'changed' => date('c')]);
        if (@file_put_contents(PASSWORD_FILE, $json, LOCK_EX) === false) {
            $pwError = 'সার্ভারে সেভ করা গেল না। screenrecorder ফোল্ডারের permission দেখুন (755)।';
        } else {
            // This browser stays signed in; every other one is signed out by the new stamp
            session_regenerate_id(true);
            $_SESSION['stats_ok'] = password_stamp();
            $pwMessage = 'পাসওয়ার্ড বদলানো হয়েছে। অন্য সব ডিভাইস থেকে লগআউট হয়ে গেছে।';
        }
    }
}
$showPassword = $signedIn && (isset($_GET['password']) || $action === 'change');

function h($value): string {
    return htmlspecialchars((string) $value, ENT_QUOTES, 'UTF-8');
}

function n(int $value): string {
    return number_format($value);
}

// ---- where a copy came from ---------------------------------------------------------------------------------
// The app reports which app started its install. Browsers mean the website; chat and sharing apps mean a copy
// passed on by someone else.
const SOURCE_NAMES = [
    'com.android.chrome' => ['Chrome', 'web'],
    'com.sec.android.app.sbrowser' => ['Samsung Internet', 'web'],
    'org.mozilla.firefox' => ['Firefox', 'web'],
    'com.opera.browser' => ['Opera', 'web'],
    'com.opera.mini.native' => ['Opera Mini', 'web'],
    'com.UCMobile.intl' => ['UC Browser', 'web'],
    'com.microsoft.emmx' => ['Edge', 'web'],
    'com.brave.browser' => ['Brave', 'web'],
    'com.mi.globalbrowser' => ['Mi Browser', 'web'],
    'com.heytap.browser' => ['Realme/Oppo Browser', 'web'],
    'com.lenovo.anyshare.gps' => ['SHAREit', 'share'],
    'com.lenovo.anyshare' => ['SHAREit', 'share'],
    'cn.xender' => ['Xender', 'share'],
    'com.whatsapp' => ['WhatsApp', 'share'],
    'com.whatsapp.w4b' => ['WhatsApp Business', 'share'],
    'org.telegram.messenger' => ['Telegram', 'share'],
    'com.facebook.orca' => ['Messenger', 'share'],
    'com.facebook.katana' => ['Facebook', 'share'],
    'com.imo.android.imoim' => ['imo', 'share'],
    'com.android.bluetooth' => ['Bluetooth', 'share'],
    'com.google.android.apps.nbu.files' => ['Files by Google (Nearby Share)', 'share'],
    'com.google.android.gms' => ['Quick Share', 'share'],
    'com.coloros.oshare' => ['Realme/Oppo Share', 'share'],
    'com.oplus.filemanager' => ['File Manager', 'file'],
    'com.coloros.filemanager' => ['File Manager', 'file'],
    'com.mi.android.globalFileexplorer' => ['Mi File Manager', 'file'],
    'com.android.fileexplorer' => ['File Manager', 'file'],
    'com.sec.android.app.myfiles' => ['Samsung My Files', 'file'],
    'com.transsion.filemanagerx' => ['File Manager', 'file'],
    'com.android.documentsui' => ['Files', 'file'],
    'com.google.android.packageinstaller' => ['APK installer', 'file'],
    'com.android.packageinstaller' => ['APK installer', 'file'],
    'com.topjohnwu.magisk' => ['Magisk', 'other'],
    'com.android.shell' => ['ADB (computer)', 'other'],
    'com.osmanit.screenrecorder.premium' => ['App update (older version)', 'other'],
];
const GROUP_NAMES = [
    'web' => 'ওয়েবসাইট থেকে ডাউনলোড',
    'share' => 'অন্যের কাছ থেকে শেয়ার করে পাওয়া',
    'file' => 'ফাইল ম্যানেজার থেকে ইনস্টল',
    'other' => 'অন্যান্য',
    'unknown' => 'জানা যায়নি',
];

function source_of(string $package): array {
    if ($package === '') return ['জানা যায়নি', 'unknown'];
    return SOURCE_NAMES[$package] ?? [$package, 'other'];
}

const ANDROID_NAMES = [24 => '7.0', 25 => '7.1', 26 => '8.0', 27 => '8.1', 28 => '9', 29 => '10', 30 => '11',
    31 => '12', 32 => '12L', 33 => '13', 34 => '14', 35 => '15', 36 => '16', 37 => '17'];

/** Counts of $key across users, biggest first. */
function tally(array $users, callable $key, int $limit = 0): array {
    $counts = [];
    foreach ($users as $user) {
        $k = (string) $key($user);
        $counts[$k] = ($counts[$k] ?? 0) + 1;
    }
    arsort($counts);
    return $limit > 0 ? array_slice($counts, 0, $limit, true) : $counts;
}

// ---- the numbers ----------------------------------------------------------------------------------------------
$data = $signedIn ? stats_read() : stats_empty();
$users = $data['users'];
$days = $data['days'];
$today = date('Y-m-d');
$since = function (int $daysBack) use ($users): int {
    $from = date('Y-m-d', strtotime("-$daysBack days"));
    $count = 0;
    foreach ($users as $user) if (($user['last'] ?? '') > $from) $count++;
    return $count;
};
$totalUsers = count($users);
$activeToday = $days[$today]['active'] ?? 0;
$active7 = $since(7);
$active30 = $since(30);
$webDownloads = (int) ($data['downloads']['web'] ?? 0);
$updateDownloads = (int) ($data['downloads']['update'] ?? 0);
$byGroup = tally($users, function ($u) { return source_of($u['src'] ?? '')[1]; });
$bySource = tally($users, function ($u) { return source_of($u['src'] ?? '')[0]; }, 15);
$byVersion = tally($users, function ($u) { return $u['vn'] !== '' ? $u['vn'] : ('build ' . $u['v']); });
$byAndroid = tally($users, function ($u) { return 'Android ' . (ANDROID_NAMES[$u['sdk']] ?? ('API ' . $u['sdk'])); });
$byCountry = tally($users, function ($u) { return $u['cc'] !== '' ? $u['cc'] : '?'; }, 15);
$byModel = tally($users, function ($u) { return $u['model'] !== '' ? $u['model'] : '?'; }, 15);
$recent = $users;
uasort($recent, function ($a, $b) { return strcmp($b['first'], $a['first']); });
$recent = array_slice($recent, 0, 50, true);
$last30 = [];
for ($i = 0; $i < 30; $i++) {
    $date = date('Y-m-d', strtotime("-$i days"));
    $last30[$date] = $days[$date] ?? ['new' => 0, 'active' => 0, 'web' => 0, 'update' => 0];
}
$peak = max(1, max(array_map(function ($d) { return max((int) $d['active'], (int) $d['web']); }, $last30)));

// ---- view helpers ---------------------------------------------------------------------------------------------
const GROUP_COLORS = ['web' => 'var(--ember)', 'share' => 'var(--amber)', 'file' => 'var(--clay)', 'other' => 'var(--dim)', 'unknown' => 'var(--line2)'];

/** Horizontal bars for a breakdown, widest first. */
function bars(array $counts, int $total): string {
    if (!$counts) return '<p class="empty">এখনো কিছু নেই</p>';
    $top = max($counts);
    $out = '<ul class="bars">';
    foreach ($counts as $label => $count) {
        $pct = $total > 0 ? round($count * 100 / $total) : 0;
        $width = $top > 0 ? round($count * 100 / $top) : 0;
        $out .= '<li><div class="bar-head"><span>' . h($label) . '</span><b>' . n($count)
            . ' <small>' . $pct . '%</small></b></div><div class="track"><i style="width:' . $width . '%"></i></div></li>';
    }
    return $out . '</ul>';
}

/** The 30-day chart: daily active users as a glowing line over a soft area, website downloads as bars beneath. */
function chart(array $days, int $peak): string {
    $w = 600; $h = 160; $pad = 6; $base = $h - 2;
    $ordered = array_reverse($days, true);
    $dates = array_keys($ordered);
    $series = array_values($ordered);
    $step = ($w - 2 * $pad) / max(1, count($series) - 1);
    $y = function (int $v) use ($base, $h, $peak) { return round($base - ($v / $peak) * ($h - 34), 1); };
    $bars = ''; $points = []; $hits = '';
    foreach ($series as $i => $d) {
        $x = round($pad + $i * $step, 1);
        if ($d['web'] > 0) {
            $top = $y((int) $d['web']);
            $bars .= '<rect x="' . ($x - 5) . '" y="' . $top . '" width="10" height="' . round($base - $top, 1) . '" rx="3" class="dl"/>';
        }
        $points[] = $x . ',' . $y((int) $d['active']);
        $hits .= '<circle cx="' . $x . '" cy="' . $y((int) $d['active']) . '" r="9" class="hit"><title>' . h(date('d M', strtotime($dates[$i])))
            . ' — সক্রিয় ' . n((int) $d['active']) . ', নতুন ' . n((int) $d['new']) . ', ডাউনলোড ' . n((int) $d['web']) . '</title></circle>';
    }
    $line = implode(' ', $points);
    $area = $pad . ',' . $base . ' ' . $line . ' ' . ($w - $pad) . ',' . $base;
    $grid = '';
    foreach ([0.25, 0.5, 0.75, 1] as $f) {
        $gy = $y((int) round($peak * $f));
        $grid .= '<line x1="0" x2="' . $w . '" y1="' . $gy . '" y2="' . $gy . '" class="grid"/>';
    }
    return '<svg viewBox="0 0 ' . $w . ' ' . $h . '" class="chart" role="img" aria-label="গত ৩০ দিনের সক্রিয় ইউজার ও ডাউনলোড">'
        . '<defs><linearGradient id="fill" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffb52e" stop-opacity=".35"/>'
        . '<stop offset="1" stop-color="#ffb52e" stop-opacity="0"/></linearGradient>'
        . '<linearGradient id="stroke" x1="0" x2="1"><stop offset="0" stop-color="#ff6a13"/><stop offset="1" stop-color="#ffb52e"/></linearGradient></defs>'
        . $grid . $bars
        . '<polygon points="' . $area . '" fill="url(#fill)"/>'
        . '<polyline points="' . $line . '" fill="none" stroke="url(#stroke)" stroke-width="2.5" stroke-linejoin="round" stroke-linecap="round" class="glow"/>'
        . $hits
        . '</svg>'
        // Outside the SVG so they stay ordinary text size at any width, instead of growing and shrinking with the chart
        . '<div class="axis"><span>' . h(date('d M', strtotime($dates[0]))) . '</span><span>' . h(date('d M', strtotime(end($dates)))) . '</span></div>';
}

/** Stroke icons drawn like the download page's. */
function icon(string $name): string {
    $paths = [
        'users' => '<circle cx="9" cy="8" r="3.5"/><path d="M2.5 20a6.5 6.5 0 0 1 13 0"/><path d="M16 4.5a3.5 3.5 0 0 1 0 7M21.5 20a6.5 6.5 0 0 0-4-6"/>',
        'new' => '<circle cx="10" cy="8" r="3.5"/><path d="M3.5 20a6.5 6.5 0 0 1 13 0"/><path d="M19 8v6M16 11h6"/>',
        'today' => '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
        'week' => '<rect x="3" y="5" width="18" height="16" rx="3"/><path d="M3 10h18M8 3v4M16 3v4"/>',
        'month' => '<path d="M4 19V9M10 19V5M16 19v-7M22 19H2"/>',
        'download' => '<path d="M12 3v12M7 10l5 5 5-5"/><path d="M4 21h16"/>',
        'update' => '<path d="M20 12a8 8 0 1 1-2.3-5.7"/><path d="M20 4v5h-5"/>',
        'key' => '<circle cx="8" cy="15" r="4"/><path d="M11 12l9-9M17 6l3 3M14 9l2 2"/>',
        'logout' => '<path d="M15 4h3a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-3M10 17l5-5-5-5M15 12H3"/>',
    ];
    return '<svg viewBox="0 0 24 24" class="ico" aria-hidden="true">' . ($paths[$name] ?? '') . '</svg>';
}

$sharePct = $totalUsers > 0 ? round(($byGroup['share'] ?? 0) * 100 / $totalUsers) : 0;
$newToday = (int) ($days[$today]['new'] ?? 0);
$slices = [];
$at = 0.0;
foreach ($byGroup as $group => $count) {
    $to = $at + ($totalUsers > 0 ? $count * 100 / $totalUsers : 0);
    $slices[] = (GROUP_COLORS[$group] ?? 'var(--dim)') . ' ' . round($at, 2) . '% ' . round($to, 2) . '%';
    $at = $to;
}
$donutCss = $slices ? 'conic-gradient(' . implode(', ', $slices) . ')' : 'conic-gradient(var(--line) 0 100%)';
?><!doctype html>
<html lang="bn">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex, nofollow">
<meta name="theme-color" content="#0a0604">
<title>ব্যবহারের হিসাব — Screen Recorder Premium</title>

<!-- The site's own icon set, the same one every osmanit.online page uses -->
<link rel="icon" href="/assets/favicon.ico" sizes="any">
<link rel="icon" type="image/png" sizes="32x32" href="/assets/favicon-32.png">
<link rel="icon" type="image/png" sizes="16x16" href="/assets/favicon-16.png">
<link rel="icon" type="image/png" sizes="192x192" href="/assets/favicon-192.png">
<link rel="apple-touch-icon" sizes="180x180" href="/assets/apple-touch-icon.png">
<link rel="preload" as="font" type="font/woff2" crossorigin href="/assets/fonts/kalpurush.woff2">
<style>
@font-face{font-family:"Kalpurush";font-style:normal;font-weight:400;font-display:swap;src:url(/assets/fonts/kalpurush.woff2) format("woff2")}

/* The download page's palette: warm ink, ember and amber */
:root{
  --ink:#0a0604; --ink2:#100a07; --text:#fffaf4; --dim:#cdbcad;
  --panel:#150e0a; --panel2:#1c1410;
  --line:rgba(255,184,120,.14); --line2:rgba(255,184,120,.28);
  --ember:#ff6a13; --amber:#ffb52e; --clay:#c98a5a; --shadow:rgba(0,0,0,.9);
  --font:"Kalpurush","Noto Sans Bengali","Nirmala UI",Vrinda,system-ui,sans-serif;
  --num:ui-rounded,"SF Pro Rounded",system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;
}
@media (prefers-color-scheme: light){
  :root{
    --ink:#faf6f1; --ink2:#f3ece4; --text:#170d06; --dim:#5a4c42;
    --panel:#fff; --panel2:#f6efe8;
    --line:rgba(110,60,10,.14); --line2:rgba(110,60,10,.28);
    --ember:#e5560a; --amber:#b86500; --clay:#a8693d; --shadow:rgba(60,30,0,.28);
  }
}

*{box-sizing:border-box}
html{font-size:18px;-webkit-text-size-adjust:100%}
body{
  margin:0; padding:0 16px 64px; font:1rem/1.6 var(--font); color:var(--text); background:var(--ink); min-height:100vh;
  background-image:
    radial-gradient(60% 38% at 50% -6%, rgba(255,106,19,.22), transparent 70%),
    radial-gradient(40% 28% at 100% 0%, rgba(255,181,46,.12), transparent 70%);
  background-repeat:no-repeat;
}
main{max-width:1080px;margin:0 auto}
.ico{width:20px;height:20px;stroke:currentColor;fill:none;stroke-width:1.7;stroke-linecap:round;stroke-linejoin:round;flex:none}
.num{font-family:var(--num);font-variant-numeric:tabular-nums;letter-spacing:-.01em}

/* ---- header ---- */
.top{display:flex;align-items:center;gap:14px;padding:22px 0 26px}
.top img{width:52px;height:52px;border-radius:14px;box-shadow:0 10px 30px rgba(255,106,19,.28),0 0 0 1px var(--line2)}
.top .title{min-width:0}
.pill{display:inline-block;font-size:.74rem;font-weight:700;letter-spacing:.16em;color:var(--amber);border:1px solid var(--line2);border-radius:999px;padding:1px 11px;margin-bottom:4px;font-family:var(--num)}
.top h1{font-size:1.6rem;line-height:1.3;margin:0}
.top .when{color:var(--dim);font-size:.92rem}
.actions{margin-inline-start:auto;display:flex;gap:8px;flex-wrap:wrap}
.out{display:flex;align-items:center;gap:6px;color:var(--dim);text-decoration:none;font-size:.95rem;border:1px solid var(--line);border-radius:999px;padding:7px 14px;white-space:nowrap}
.out .ico{width:16px;height:16px}
.out:hover,.out.on{color:var(--amber);border-color:var(--line2)}
@media (max-width:520px){.top{flex-wrap:wrap}.actions{margin-inline-start:0}}

/* ---- password change ---- */
.pw{border-color:var(--line2)}
.pw form{display:grid;gap:12px;grid-template-columns:repeat(auto-fit,minmax(min(100%,220px),1fr));align-items:end}
.pw label{display:block;color:var(--dim);font-size:.95rem}
.pw input{display:block;width:100%;margin-top:6px;font:inherit;font-family:var(--num);padding:11px 14px;border-radius:12px;border:1px solid var(--line2);background:var(--ink2);color:var(--text);outline:none}
.pw input:focus{border-color:var(--amber);box-shadow:0 0 0 3px rgba(255,181,46,.18)}
.pw button{font:inherit;font-weight:700;padding:11px 18px;border:0;border-radius:12px;cursor:pointer;color:#2a1300;background:linear-gradient(135deg,var(--ember),var(--amber))}
.pw .note{color:var(--dim);font-size:.92rem;margin:12px 0 0}
.ok{color:#5fd38a;font-size:1rem;margin:0 0 12px}

/* ---- KPI tiles ---- */
.kpis{display:grid;gap:14px;grid-template-columns:1.4fr repeat(3,1fr)}
.kpi{position:relative;background:var(--panel);border:1px solid var(--line);border-radius:18px;padding:18px;overflow:hidden;box-shadow:0 12px 34px -24px var(--shadow)}
.kpi .label{display:flex;align-items:center;gap:8px;color:var(--dim);font-size:1rem;line-height:1.35}
.kpi .label .ico{color:var(--amber);width:18px;height:18px}
.kpi b{display:block;font-size:2.3rem;line-height:1.1;margin-top:10px}
.kpi.hero{grid-row:span 2;border-color:var(--line2);background:
  radial-gradient(120% 90% at 0% 0%, rgba(255,106,19,.22), transparent 60%),
  radial-gradient(90% 80% at 100% 100%, rgba(255,181,46,.14), transparent 60%), var(--panel);}
.kpi.hero b{font-size:4rem;margin-top:16px;background:linear-gradient(135deg,var(--ember),var(--amber));-webkit-background-clip:text;background-clip:text;color:transparent}
.kpi.hero p{color:var(--dim);font-size:1rem;margin:8px 0 0}
.kpi.hero .share{display:inline-block;margin-top:14px;font-size:.95rem;color:var(--amber);background:rgba(255,181,46,.1);border:1px solid var(--line2);border-radius:999px;padding:3px 12px}
@media (max-width:860px){.kpis{grid-template-columns:repeat(2,1fr)}.kpi.hero{grid-column:span 2;grid-row:auto}.kpi b{font-size:1.8rem}}

/* ---- cards ---- */
.card{background:var(--panel);border:1px solid var(--line);border-radius:18px;padding:20px 22px;margin-top:14px;box-shadow:0 12px 34px -24px var(--shadow);min-width:0}
.card h2{font-size:1.08rem;font-weight:700;color:var(--amber);margin:0 0 14px}
.row{display:grid;gap:0 14px;grid-template-columns:repeat(auto-fit,minmax(min(100%,320px),1fr))}
.empty{color:var(--dim);margin:0}

/* ---- chart ---- */
.legend{display:flex;gap:18px;flex-wrap:wrap;color:var(--dim);font-size:.95rem;margin:-4px 0 10px}
.legend i{display:inline-block;width:10px;height:10px;border-radius:3px;margin-inline-end:7px;vertical-align:middle}
.chart{width:100%;height:auto;display:block;overflow:visible}
.chart .grid{stroke:var(--line);stroke-dasharray:3 5}
.chart .dl{fill:var(--ember);opacity:.5}
.chart .glow{filter:drop-shadow(0 0 6px rgba(255,140,40,.55))}
.chart .hit{fill:transparent;cursor:default}
.chart .hit:hover{fill:var(--amber);fill-opacity:.3}
.axis{display:flex;justify-content:space-between;color:var(--dim);font:.88rem var(--num);margin-top:6px}

/* ---- donut ---- */
.how{display:flex;gap:22px;align-items:center;flex-wrap:wrap}
.donut{width:150px;height:150px;border-radius:50%;flex:none;display:grid;place-items:center;box-shadow:0 0 44px -12px rgba(255,106,19,.5)}
.donut::after{content:"";width:106px;height:106px;border-radius:50%;background:var(--panel);grid-area:1/1}
.donut span{grid-area:1/1;z-index:1;text-align:center;line-height:1.2}
.donut span b{display:block;font-size:1.6rem}
.donut span small{color:var(--dim);font-size:.92rem}
.keys{list-style:none;margin:0;padding:0;flex:1;min-width:200px}
.keys li{display:flex;align-items:center;gap:10px;padding:7px 0;border-bottom:1px solid var(--line);font-size:1.02rem}
.keys li:last-child{border-bottom:0}
.keys i{width:11px;height:11px;border-radius:3px;flex:none}
.keys b{margin-inline-start:auto}
.hint{color:var(--dim);font-size:.95rem;margin:14px 0 0}

/* ---- breakdown bars ---- */
.bars{list-style:none;margin:0;padding:0}
.bars li{margin-bottom:12px}
.bars li:last-child{margin-bottom:0}
.bar-head{display:flex;justify-content:space-between;gap:10px;font-size:1.02rem;margin-bottom:5px}
.bar-head span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.bar-head b{font-family:var(--num);font-weight:600;white-space:nowrap}
.bar-head small{color:var(--dim);font-weight:400;margin-inline-start:4px}
.track{height:7px;border-radius:99px;background:var(--panel2);overflow:hidden}
.track i{display:block;height:100%;border-radius:99px;background:linear-gradient(90deg,var(--ember),var(--amber))}

/* ---- tables ---- */
.scroll{overflow-x:auto;margin:0 -6px}
table{width:100%;border-collapse:collapse;font-size:1rem}
th,td{text-align:start;padding:9px 8px;border-bottom:1px solid var(--line);white-space:nowrap}
th{color:var(--dim);font-weight:400;font-size:.92rem}
tbody tr:last-child td{border-bottom:0}
tbody tr:hover td{background:var(--panel2)}
td.n,th.n{text-align:end;font-family:var(--num);font-variant-numeric:tabular-nums}
.tag{display:inline-block;font-size:.86rem;padding:1px 9px;border-radius:999px;border:1px solid var(--line2);color:var(--amber);font-family:var(--num)}
.zero{color:var(--dim)}

/* ---- login ---- */
.login{min-height:100vh;display:grid;place-items:center;padding:24px 0}
.login form{width:100%;max-width:360px;text-align:center;background:var(--panel);border:1px solid var(--line2);border-radius:22px;padding:30px 26px;
  box-shadow:0 30px 80px -40px rgba(255,106,19,.55)}
.login img{width:84px;height:84px;border-radius:20px;box-shadow:0 14px 44px rgba(255,106,19,.3),0 0 0 1px var(--line2)}
.login h1{font-size:1.35rem;margin:16px 0 2px}
.login p{color:var(--dim);margin:0 0 18px;font-size:1.02rem}
.login input{width:100%;font:inherit;font-family:var(--num);padding:13px 15px;border-radius:13px;border:1px solid var(--line2);background:var(--ink2);color:var(--text);outline:none}
.login input:focus{border-color:var(--amber);box-shadow:0 0 0 3px rgba(255,181,46,.18)}
.login button{width:100%;margin-top:12px;font:inherit;font-weight:700;font-size:1.05rem;padding:13px;border:0;border-radius:13px;cursor:pointer;color:#2a1300;
  background:linear-gradient(135deg,var(--ember),var(--amber));box-shadow:0 10px 26px -10px rgba(255,106,19,.7)}
.login button:active{transform:translateY(1px)}
.err{color:#ff6b5a;font-size:1rem;margin:0 0 12px}
footer{color:var(--dim);font-size:.95rem;text-align:center;margin-top:30px}
</style>
</head>
<body>
<?php if (!$signedIn): ?>
<div class="login">
  <form method="post">
    <img src="../app-icon.jpg" alt="">
    <h1>ব্যবহারের হিসাব</h1>
    <p>Screen Recorder Premium</p>
    <?php if (!empty($wrong)): ?><p class="err">পাসওয়ার্ড ভুল হয়েছে</p><?php endif; ?>
    <input type="hidden" name="action" value="login">
    <input type="password" name="password" placeholder="পাসওয়ার্ড" autofocus required autocomplete="current-password">
    <button type="submit">দেখুন</button>
  </form>
</div>
<?php else: ?>
<main>
  <header class="top">
    <img src="../app-icon.jpg" alt="">
    <div class="title">
      <span class="pill">PREMIUM</span>
      <h1>ব্যবহারের হিসাব</h1>
      <div class="when">হালনাগাদ <?= h(date('d M Y, h:i A')) ?> · বাংলাদেশ সময়</div>
    </div>
    <div class="actions">
      <a class="out<?= $showPassword ? ' on' : '' ?>" href="<?= $showPassword ? './' : '?password=1' ?>"><?= icon('key') ?>পাসওয়ার্ড</a>
      <a class="out" href="?logout=1"><?= icon('logout') ?>বের হন</a>
    </div>
  </header>

  <?php if ($showPassword): ?>
  <section class="card pw">
    <h2>পাসওয়ার্ড বদলান</h2>
    <?php if ($pwMessage): ?><p class="ok"><?= h($pwMessage) ?></p><?php endif; ?>
    <?php if ($pwError): ?><p class="err"><?= h($pwError) ?></p><?php endif; ?>
    <form method="post" action="?password=1">
      <input type="hidden" name="action" value="change">
      <input type="hidden" name="csrf" value="<?= h($_SESSION['csrf']) ?>">
      <label>বর্তমান পাসওয়ার্ড<input type="password" name="current" required autocomplete="current-password"></label>
      <label>নতুন পাসওয়ার্ড<input type="password" name="new" required minlength="8" autocomplete="new-password"></label>
      <label>নতুন পাসওয়ার্ড আবার<input type="password" name="confirm" required minlength="8" autocomplete="new-password"></label>
      <button type="submit">বদলান</button>
    </form>
    <p class="note">অন্তত ৮ অক্ষর। বদলালে অন্য সব ফোন ও কম্পিউটার থেকে লগআউট হয়ে যাবে। ভুলে গেলে cPanel-এ <code>screenrecorder/stats-data/password.json</code> মুছে দিন, তখন আগের মূল পাসওয়ার্ড (password.php) আবার কাজ করবে।</p>
  </section>
  <?php endif; ?>

  <section class="kpis">
    <div class="kpi hero">
      <div class="label"><?= icon('users') ?>মোট ইউজার</div>
      <b class="num"><?= n($totalUsers) ?></b>
      <p>যত ফোনে অ্যাপটা চালু হয়েছে, শেয়ার করে পাওয়াগুলো সহ</p>
      <?php if ($totalUsers > 0): ?><span class="share"><?= $sharePct ?>% পেয়েছে শেয়ার করে</span><?php endif; ?>
    </div>
    <div class="kpi"><div class="label"><?= icon('today') ?>আজ সক্রিয়</div><b class="num"><?= n($activeToday) ?></b></div>
    <div class="kpi"><div class="label"><?= icon('week') ?>৭ দিনে সক্রিয়</div><b class="num"><?= n($active7) ?></b></div>
    <div class="kpi"><div class="label"><?= icon('month') ?>৩০ দিনে সক্রিয়</div><b class="num"><?= n($active30) ?></b></div>
    <div class="kpi"><div class="label"><?= icon('new') ?>আজ নতুন</div><b class="num"><?= n($newToday) ?></b></div>
    <div class="kpi"><div class="label"><?= icon('download') ?>ওয়েবসাইট ডাউনলোড</div><b class="num"><?= n($webDownloads) ?></b></div>
    <div class="kpi"><div class="label"><?= icon('update') ?>অ্যাপের ভেতর আপডেট</div><b class="num"><?= n($updateDownloads) ?></b></div>
  </section>

  <section class="card">
    <h2>গত ৩০ দিন</h2>
    <div class="legend"><span><i style="background:linear-gradient(90deg,var(--ember),var(--amber))"></i>সক্রিয় ইউজার</span><span><i style="background:var(--ember);opacity:.5"></i>ওয়েবসাইট ডাউনলোড</span></div>
    <?= chart($last30, $peak) ?>
  </section>

  <div class="row">
    <section class="card">
      <h2>অ্যাপটা কীভাবে পেয়েছে</h2>
      <div class="how">
        <div class="donut" style="background:<?= $donutCss ?>"><span><b class="num"><?= n($totalUsers) ?></b><small>ইউজার</small></span></div>
        <ul class="keys">
          <?php foreach ($byGroup as $group => $count): ?>
            <li><i style="background:<?= GROUP_COLORS[$group] ?? 'var(--dim)' ?>"></i><?= h(GROUP_NAMES[$group] ?? $group) ?><b class="num"><?= n($count) ?></b></li>
          <?php endforeach; ?>
          <?php if (!$byGroup): ?><li class="empty">এখনো কিছু নেই</li><?php endif; ?>
        </ul>
      </div>
      <p class="hint">ওয়েবসাইট ডাউনলোডের চেয়ে ইউজার বেশি হলে বাকিরা অন্যের কাছ থেকে শেয়ার করে পেয়েছে।</p>
    </section>
    <section class="card"><h2>কোন অ্যাপ দিয়ে ইনস্টল</h2><?= bars($bySource, $totalUsers) ?></section>
  </div>

  <div class="row">
    <section class="card"><h2>সংস্করণ</h2><?= bars($byVersion, $totalUsers) ?></section>
    <section class="card"><h2>দেশ</h2><?= bars($byCountry, $totalUsers) ?></section>
  </div>
  <div class="row">
    <section class="card"><h2>Android সংস্করণ</h2><?= bars($byAndroid, $totalUsers) ?></section>
    <section class="card"><h2>ফোনের মডেল · সেরা ১৫</h2><?= bars($byModel, $totalUsers) ?></section>
  </div>

  <section class="card">
    <h2>দিনভিত্তিক হিসাব</h2>
    <div class="scroll"><table>
      <thead><tr><th>তারিখ</th><th class="n">নতুন ইউজার</th><th class="n">সক্রিয়</th><th class="n">ওয়েব ডাউনলোড</th><th class="n">আপডেট</th></tr></thead>
      <tbody>
      <?php $anyDay = false; foreach ($last30 as $date => $d): if (!array_sum($d)) continue; $anyDay = true; ?>
        <tr><td><?= h(date('d M, D', strtotime($date))) ?></td><?php foreach (['new', 'active', 'web', 'update'] as $k): ?><td class="n<?= $d[$k] ? '' : ' zero' ?>"><?= n((int) $d[$k]) ?></td><?php endforeach; ?></tr>
      <?php endforeach; ?>
      <?php if (!$anyDay): ?><tr><td colspan="5" class="empty">গত ৩০ দিনে এখনো কিছু নেই</td></tr><?php endif; ?>
      </tbody>
    </table></div>
  </section>

  <section class="card">
    <h2>সর্বশেষ নতুন ইউজার · ৫০ জন</h2>
    <div class="scroll"><table>
      <thead><tr><th>প্রথম দিন</th><th>শেষ দিন</th><th class="n">মোট দিন</th><th>ফোন</th><th>সংস্করণ</th><th>কোথা থেকে</th><th>দেশ</th></tr></thead>
      <tbody>
      <?php foreach ($recent as $user): ?>
        <tr>
          <td><?= h(date('d M Y', strtotime($user['first']))) ?></td><td><?= h(date('d M Y', strtotime($user['last']))) ?></td>
          <td class="n"><?= n((int) $user['days']) ?></td><td><?= h($user['model']) ?></td>
          <td><span class="tag"><?= h($user['vn']) ?></span></td><td><?= h(source_of($user['src'] ?? '')[0]) ?></td><td><?= h($user['cc']) ?></td>
        </tr>
      <?php endforeach; ?>
      <?php if (!$recent): ?><tr><td colspan="7" class="empty">এখনো কেউ নেই। 1.2.1 চালু হলে ইউজাররা এখানে আসতে শুরু করবে।</td></tr><?php endif; ?>
      </tbody>
    </table></div>
  </section>

  <footer>OsmanIT · Screen Recorder Premium</footer>
</main>
<?php endif; ?>
</body>
</html>
