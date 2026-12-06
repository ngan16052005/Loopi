param(
    [string]$SellerSerial = 'emulator-5554',
    [string]$BuyerSerial = 'emulator-5556',
    [switch]$BuyerUsesVerificationSession,
    [string]$AdbPath = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
)
$ErrorActionPreference = 'Stop'
$loopiRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
if ($SellerSerial -notmatch '^emulator-\d+$' -or $BuyerSerial -notmatch '^emulator-\d+$' -or $SellerSerial -eq $BuyerSerial) {
    throw 'Choose two different Android emulators for this staging test.'
}
$loopiConfig = Get-Content -LiteralPath (Join-Path $loopiRoot 'app/src/staging/google-services.json') -Raw | ConvertFrom-Json
if ($loopiConfig.project_info.project_id -ne 'loopi-staging') { throw 'Only loopi-staging is allowed.' }
$loopiOutput = Join-Path $loopiRoot ('.freebuff/staging-ui-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
New-Item -ItemType Directory -Path $loopiOutput | Out-Null
$loopiStarted = [System.Collections.Generic.List[string]]::new()
$loopiFailure = $null
$loopiPassed = [System.Collections.Generic.List[string]]::new()

function Invoke-LoopiPhase([string]$Serial, [string]$Phase, [string]$ListingId = '') {
    $arguments = @('-s', $Serial, 'shell', 'am', 'instrument', '-w', '-r',
        '-e', 'class', 'com.campus.share.data.MarketplaceStagingUiTest',
        '-e', 'loopiStagingUi', 'true', '-e', 'loopiUiPhase', $Phase)
    if ($ListingId) {
        if ($ListingId -notmatch '^listing_[a-f0-9]{32}$') { throw 'Unexpected test listing ID.' }
        $arguments += @('-e', 'loopiListingId', $ListingId)
    }
    if ($Phase -eq 'buyerOpen' -and $BuyerUsesVerificationSession) {
        $arguments += @('-e', 'loopiUseVerificationSession', 'true')
    }
    $arguments += 'com.campus.share.staging.test/androidx.test.runner.AndroidJUnitRunner'
    $output = & $AdbPath @arguments 2>&1
    $exitCode = $LASTEXITCODE
    $text = $output -join "`n"
    $text | Set-Content -LiteralPath (Join-Path $loopiOutput "$Serial-$Phase.log") -Encoding UTF8
    if ($exitCode -ne 0 -or $text -notmatch 'OK \(1 test\)' -or
        $text -match 'INSTRUMENTATION_STATUS_CODE: -[234]|FAILURES|INSTRUMENTATION_FAILED|Process crashed') {
        throw "$Serial / $Phase failed. Inspect $loopiOutput"
    }
    $loopiPassed.Add("$Serial/$Phase")
    Write-Host "PASS $Serial / $Phase"
    return $text
}

try {
    foreach ($serial in @($SellerSerial, $BuyerSerial)) {
        $state = & $AdbPath -s $serial get-state 2>&1
        if ($LASTEXITCODE -ne 0 -or ($state -join '').Trim() -ne 'device') { throw "$serial is not ready." }
        foreach ($apk in @('app/build/outputs/apk/staging/app-staging.apk',
                           'app/build/outputs/apk/androidTest/staging/app-staging-androidTest.apk')) {
            & $AdbPath -s $serial install -r (Join-Path $loopiRoot $apk) | Out-Null
            if ($LASTEXITCODE -ne 0) { throw "$serial could not install $apk" }
        }
    }
    $loopiStarted.Add($SellerSerial)
    $seller = Invoke-LoopiPhase $SellerSerial 'sellerCreate'
    if ($seller -notmatch 'INSTRUMENTATION_STATUS: loopiListingId=(listing_[a-f0-9]{32})') {
        throw 'Seller did not report the fixture ID.'
    }
    $listing = $Matches[1]
    $loopiStarted.Add($BuyerSerial)
    $null = Invoke-LoopiPhase $BuyerSerial 'buyerOpen' $listing
    $null = Invoke-LoopiPhase $SellerSerial 'sellerEdit'
    $null = Invoke-LoopiPhase $BuyerSerial 'buyerEdited'
    $null = Invoke-LoopiPhase $SellerSerial 'sellerOfflineEdit'
    $null = Invoke-LoopiPhase $SellerSerial 'sellerSold'
    $null = Invoke-LoopiPhase $BuyerSerial 'buyerSold'
    $null = Invoke-LoopiPhase $SellerSerial 'sellerDelete'
    $null = Invoke-LoopiPhase $BuyerSerial 'buyerDeleted'
} catch {
    $loopiFailure = $_
} finally {
    foreach ($serial in $loopiStarted) {
        try { $null = Invoke-LoopiPhase $serial 'cleanup' }
        catch {
            Write-Host "Cleanup failed on $serial; fixture markers have been preserved."
            if ($null -eq $loopiFailure) { $loopiFailure = $_ }
        }
    }
    [ordered]@{ passed = @($loopiPassed); success = ($null -eq $loopiFailure); logs = $loopiOutput } |
        ConvertTo-Json | Set-Content -LiteralPath (Join-Path $loopiOutput 'summary.json') -Encoding UTF8
}
if ($loopiFailure) { throw $loopiFailure }
Write-Host "Two-device staging UI: $($loopiPassed.Count) phases passed. Logs: $loopiOutput"
