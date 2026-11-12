# Turns a customer's device ID into the unlock code for that phone, and keeps a record of who it went to.
#
# Double-click "Make-Code.cmd" next to this file, or run:
#   powershell -ExecutionPolicy Bypass -File ".\tools\licence\Make-Code.ps1"
#
# The secret lives in secret.txt beside this script and never leaves your computer. Anyone holding it can mint
# codes for any phone, so do not put it in a chat, a screenshot or the website.
#
# Every code issued is appended to customers.csv, so when someone resets their phone or buys a new one you can
# look up what they already paid for instead of taking their word for it.
#
# Deliberately plain ASCII, start to finish. Windows PowerShell reads a .ps1 without a byte-order mark as ANSI,
# which turns any fancy dash or box-drawing character into bytes it cannot parse - and the window then closes
# before you can read the error. Keep it that way when editing.

param(
    # Given a device ID, print its code and stop - no questions. Handy for a quick check, and the only way to
    # run this where there is no console to type into.
    [string]$DeviceId,
    # How many days the code lasts, counting today (30 = one month). Leave out for a lifetime code.
    [int]$Days = 0,
    [string]$Name,
    [string]$Phone,
    [string]$Paid,
    [string]$Note,
    [switch]$SkipPause
)

$ErrorActionPreference = 'Stop'

function Show-Fatal($message) {
    Write-Host ""
    Write-Host "  $message" -ForegroundColor Red
    Write-Host ""
    if (-not $SkipPause) { Read-Host "  Press Enter to close" | Out-Null }
}

try {
    $here = Split-Path -Parent $MyInvocation.MyCommand.Path
    $secretFile = Join-Path $here 'secret.txt'
    $ledger = Join-Path $here 'customers.csv'

    # --- the secret ------------------------------------------------------------------------------------------
    if (-not (Test-Path $secretFile)) {
        Show-Fatal "No secret.txt here. Copy premium.licenceSecret from social.properties into:`n  $secretFile"
        exit 1
    }
    $secret = (Get-Content $secretFile -Raw).Trim()
    if (-not $secret) {
        Show-Fatal "secret.txt is empty. Paste the value of premium.licenceSecret into it."
        exit 1
    }

    # --- the same three steps as the app and the web page ----------------------------------------------------
    $ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ'

    function Convert-ToCode([byte[]]$bytes, [int]$length) {
        $out = ''
        for ($i = 0; $i -lt $length; $i++) { $out += $ALPHABET[$bytes[$i] % $ALPHABET.Length] }
        $out
    }

    function Group-Text([string]$text, [int]$size) {
        $parts = @()
        for ($i = 0; $i -lt $text.Length; $i += $size) {
            $parts += $text.Substring($i, [Math]::Min($size, $text.Length - $i))
        }
        $parts -join '-'
    }

    # A timed code: the last valid day (days since 1970-01-01 UTC) in three base-32 characters, then a
    # signature over the device and that day, so the day cannot be edited.
    function Get-TimedCode([string]$clean, [int]$lastDay, [string]$key) {
        $day = '' + $ALPHABET[($lastDay -shr 10) -band 31] + $ALPHABET[($lastDay -shr 5) -band 31] + $ALPHABET[$lastDay -band 31]
        $h = New-Object System.Security.Cryptography.HMACSHA256
        $h.Key = [Text.Encoding]::UTF8.GetBytes($key)
        $sig = $h.ComputeHash([Text.Encoding]::UTF8.GetBytes("SRP2:${clean}:$lastDay"))
        Group-Text ($day + (Convert-ToCode $sig 9)) 4
    }

    function Get-UnlockCode([string]$deviceId, [int]$days = 0) {
        # Accept whatever the customer typed: lower case, spaces, missing dashes
        $clean = ($deviceId.ToUpper().ToCharArray() | Where-Object { $ALPHABET.Contains($_) }) -join ''
        if ($clean.Length -ne 8) { throw "A device ID is 8 characters, like 7K4M-92XB. Got '$deviceId'." }
        if ($days -gt 0) {
            $today = [int][Math]::Floor([DateTimeOffset]::UtcNow.ToUnixTimeSeconds() / 86400)
            $lastDay = $today - 1 + $days
            return [pscustomobject]@{
                DeviceId = Group-Text $clean 4
                Code     = Get-TimedCode $clean $lastDay $secret
                Until    = [DateTimeOffset]::FromUnixTimeSeconds([int64]$lastDay * 86400).UtcDateTime.ToString('dd/MM/yyyy')
            }
        }
        $hmac = New-Object System.Security.Cryptography.HMACSHA256
        $hmac.Key = [Text.Encoding]::UTF8.GetBytes($secret)
        $signature = $hmac.ComputeHash([Text.Encoding]::UTF8.GetBytes("SRP1:$clean"))
        [pscustomobject]@{
            DeviceId = Group-Text $clean 4
            Code     = Group-Text (Convert-ToCode $signature 10) 4
            Until    = ''
        }
    }

    # --- does this machine agree with the app? ---------------------------------------------------------------
    # The same vector the app's unit test pins. If this ever fails, codes made here will not unlock anything.
    $checkHmac = New-Object System.Security.Cryptography.HMACSHA256
    $checkHmac.Key = [Text.Encoding]::UTF8.GetBytes('test-secret-do-not-use-in-a-build')
    $checkSig = $checkHmac.ComputeHash([Text.Encoding]::UTF8.GetBytes('SRP1:7K4M92XB'))
    if ((Group-Text (Convert-ToCode $checkSig 10) 4) -ne 'HJVG-MKVP-DG' -or
        (Get-TimedCode '7K4M92XB' 20800 'test-secret-do-not-use-in-a-build') -ne 'MA0T-RX87-N1WA') {
        Show-Fatal "Self-check failed: this machine would produce codes the app rejects. Do not issue any."
        exit 1
    }

    function Save-Sale($issued, $name, $phone, $paid, $note) {
        [pscustomobject]@{
            Date     = (Get-Date).ToString('yyyy-MM-dd HH:mm')
            Name     = $name
            Phone    = $phone
            DeviceId = $issued.DeviceId
            Code     = $issued.Code
            Paid     = $paid
            Note     = $note
        } | Export-Csv -Path $ledger -Append -NoTypeInformation -Encoding UTF8
    }

    # The ledger has no column for it, so a timed code's last day goes into the note
    function Add-Until([string]$note, $issued) {
        if (-not $issued.Until) { return $note }
        $until = "until $($issued.Until)"
        if ($note) { "$note - $until" } else { $until }
    }

    # --- one shot, no questions ------------------------------------------------------------------------------
    if ($DeviceId) {
        $issued = Get-UnlockCode $DeviceId $Days
        if (Test-Path $ledger) {
            $earlier = @(Import-Csv $ledger | Where-Object { $_.DeviceId -eq $issued.DeviceId })
            if ($earlier.Count -gt 0) {
                Write-Host ""
                Write-Host "  Already issued to $($earlier[-1].Name) on $($earlier[-1].Date)." -ForegroundColor Yellow
            }
        }
        if ($Name) { Save-Sale $issued $Name $Phone $Paid (Add-Until $Note $issued) }
        Write-Host ""
        Write-Host "  Unlock code:  $($issued.Code)" -ForegroundColor Green
        Write-Host "  for device    $($issued.DeviceId)" -ForegroundColor DarkGray
        if ($issued.Until) { Write-Host "  valid until   $($issued.Until)" -ForegroundColor DarkGray } else { Write-Host "  lifetime" -ForegroundColor DarkGray }
        if ($Name) { Write-Host "  saved to customers.csv" -ForegroundColor DarkGray }
        Write-Host ""
        exit 0
    }

    # --- ask, issue, record ----------------------------------------------------------------------------------
    Write-Host ""
    Write-Host "  Screen Recorder Premium - unlock code" -ForegroundColor Cyan
    Write-Host "  -------------------------------------" -ForegroundColor DarkGray
    Write-Host ""

    while ($true) {
        $deviceId = Read-Host "  Device ID (blank to quit)"
        if (-not $deviceId -or -not $deviceId.Trim()) { break }

        $daysText = Read-Host "  Days (30 = 1 month, blank = lifetime)"
        $days = 0
        if ($daysText -and $daysText.Trim()) {
            if (-not [int]::TryParse($daysText.Trim(), [ref]$days) -or $days -lt 1) {
                Write-Host "  Days must be a whole number, like 30." -ForegroundColor Red
                Write-Host ""
                continue
            }
        }

        try {
            $issued = Get-UnlockCode $deviceId $days
        } catch {
            Write-Host "  $($_.Exception.Message)" -ForegroundColor Red
            Write-Host ""
            continue
        }

        # Already sold to this phone? Then this is a re-issue, not a new sale - say so before asking again.
        if (Test-Path $ledger) {
            $earlier = @(Import-Csv $ledger | Where-Object { $_.DeviceId -eq $issued.DeviceId })
            if ($earlier.Count -gt 0) {
                $last = $earlier[-1]
                Write-Host "  Already issued to $($last.Name) on $($last.Date)." -ForegroundColor Yellow
            }
        }

        $name = Read-Host "  Customer name"
        $phone = Read-Host "  WhatsApp / phone"
        $paid = Read-Host "  Amount paid"
        $note = Read-Host "  Note (optional)"

        Save-Sale $issued $name $phone $paid (Add-Until $note $issued)

        Write-Host ""
        Write-Host "  Unlock code:  $($issued.Code)" -ForegroundColor Green
        Write-Host "  for device    $($issued.DeviceId)" -ForegroundColor DarkGray
        if ($issued.Until) { Write-Host "  valid until   $($issued.Until)" -ForegroundColor DarkGray } else { Write-Host "  lifetime" -ForegroundColor DarkGray }
        Write-Host "  saved to customers.csv" -ForegroundColor DarkGray

        try {
            Set-Clipboard -Value $issued.Code
            Write-Host "  (copied to the clipboard - paste it into WhatsApp)" -ForegroundColor DarkGray
        } catch {
            # Clipboard is not available in every console; the code is on screen either way
        }
        Write-Host ""
    }
} catch {
    # Without this the window would close on any unexpected error and you would never see why
    Show-Fatal "Something went wrong: $($_.Exception.Message)"
    exit 1
}
