<?php
// Copy to config.php on the server (buy/config.php). config.php itself is never committed.

// The same secret as premium.licenceSecret in social.properties. The licence pages already keep a copy in
// public_html/licence/secret.php, so the simplest is to reuse that one file:
require dirname(__DIR__, 2) . '/licence/secret.php';     // defines LICENCE_SECRET
// ...or, if the licence folder isn't on this server, delete the line above and use:
// const LICENCE_SECRET = 'paste-the-secret-here';

// A long random password only the SMS forwarder app knows. It goes at the end of the forwarder's URL:
//   https://www.osmanit.online/screenrecorder/buy/sms.php?key=<this>
// Make one with: powershell -c "[guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')"
const SMS_KEY = '';

// Where sales are listed. Defaults to public_html/licence/customers.csv, the list customers.php shows.
// const LEDGER_FILE = '/home/<user>/public_html/licence/customers.csv';
