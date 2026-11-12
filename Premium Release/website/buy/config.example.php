<?php
// Copy to config.php on the server (buy/config.php). config.php itself is never committed.

// The same secret as premium.licenceSecret in social.properties. Written out here rather than read from
// licence/secret.php, so buying keeps working even when the licence pages aren't on the server (a missing
// file there would stop every page in buy/ with an error 500).
const LICENCE_SECRET = 'paste-the-secret-here';

// A long random password only the SMS forwarder app knows. It goes at the end of the forwarder's URL:
//   https://www.osmanit.online/screenrecorder/buy/sms.php?key=<this>
// Make one with: powershell -c "[guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')"
const SMS_KEY = '';

// Where sales are listed. Defaults to public_html/licence/customers.csv, the list customers.php shows.
// const LEDGER_FILE = '/home/<user>/public_html/licence/customers.csv';
