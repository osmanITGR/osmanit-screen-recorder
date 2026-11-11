<?php
// Shared by ping.php, download.php and stats/index.php: where the numbers live and how they are changed.
//
// Everything is one JSON file, stats-data/stats.json, changed only under an exclusive lock and written to a
// temporary file first, so two phones reporting at the same moment can't lose each other's update and a
// crash mid-write can't leave half a file. No database is needed, which keeps this working on any cPanel host.
//
// stats-data/ is created on first use with its own .htaccess that refuses every request, so the raw data is
// never served even if that folder was never uploaded.

declare(strict_types=1);

const STATS_DIR  = __DIR__ . '/stats-data';
const STATS_FILE = STATS_DIR . '/stats.json';
const STATS_LOCK = STATS_DIR . '/stats.lock';

date_default_timezone_set('Asia/Dhaka');

function stats_ensure_dir(): void {
    if (!is_dir(STATS_DIR)) @mkdir(STATS_DIR, 0750, true);
    $guard = STATS_DIR . '/.htaccess';
    if (!is_file($guard)) @file_put_contents($guard, "Require all denied\nDeny from all\n");
}

function stats_empty(): array {
    return ['users' => [], 'days' => [], 'downloads' => ['web' => 0, 'update' => 0]];
}

/** Read-only view for the dashboard. */
function stats_read(): array {
    if (!is_file(STATS_FILE)) return stats_empty();
    $data = json_decode((string) file_get_contents(STATS_FILE), true);
    return is_array($data) ? $data + stats_empty() : stats_empty();
}

/**
 * Runs $change on the current numbers and saves what it leaves behind, all under one lock.
 * Returns false if the data folder can't be written (wrong permissions on the host).
 */
function stats_update(callable $change): bool {
    stats_ensure_dir();
    $lock = @fopen(STATS_LOCK, 'c');
    if ($lock === false) return false;
    try {
        if (!flock($lock, LOCK_EX)) return false;
        $data = stats_read();
        $change($data);
        $tmp = STATS_FILE . '.tmp';
        $json = json_encode($data, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
        if ($json === false || @file_put_contents($tmp, $json) === false) return false;
        return @rename($tmp, STATS_FILE);
    } finally {
        flock($lock, LOCK_UN);
        fclose($lock);
    }
}

/** Today's row in the per-day table, created on first touch. */
function &stats_day(array &$data, string $date): array {
    if (!isset($data['days'][$date])) {
        $data['days'][$date] = ['new' => 0, 'active' => 0, 'web' => 0, 'update' => 0];
    }
    return $data['days'][$date];
}

/** Printable ASCII only, cut to $max: what a phone model or package name needs, and nothing that could break a page. */
function stats_clean($value, int $max): string {
    $text = preg_replace('/[^\x20-\x7E]/', '', (string) $value) ?? '';
    return substr(trim($text), 0, $max);
}
