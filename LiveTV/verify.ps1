$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$javaBin = Join-Path $env:JAVA_HOME 'bin'
$windowsHost = $env:OS -eq 'Windows_NT' -or [Environment]::OSVersion.Platform -eq 'Win32NT'
$javaSuffix = if ($windowsHost) { '.exe' } else { '' }
$javac = Join-Path $javaBin "javac$javaSuffix"
$java = Join-Path $javaBin "java$javaSuffix"
$tools = Join-Path (Join-Path $env:ANDROID_HOME 'build-tools') '35.0.0'
$aaptName = if ($windowsHost) { 'aapt.exe' } else { 'aapt' }
$apksignerName = if ($windowsHost) { 'apksigner.bat' } else { 'apksigner' }
$aapt = Join-Path $tools $aaptName
$apksigner = Join-Path $tools $apksignerName
& $javac -encoding UTF-8 -d build/test -sourcepath app/src/main/java tests/PlaylistCheck.java
if ($LASTEXITCODE) {throw 'Test compilation failed'}
& $java -cp build/test cn.young.livetv.PlaylistCheck
if ($LASTEXITCODE) {throw 'Test failed'}
New-Item -ItemType Directory -Force -Path dist | Out-Null
function Get-VerifiedSigner($file) {
    $report = & $apksigner verify --print-certs $file
    if ($LASTEXITCODE) {throw "Signature invalid for $file"}
    $digest = $report | Where-Object { $_ -match '^Signer #1 certificate SHA-256 digest:' }
    if (!$digest) {throw 'Missing signer'}
    return $digest
}
foreach ($flavor in 'phone','tv'){
    $apk="app/build/outputs/apk/$flavor/release/app-$flavor-release.apk"
    $signer = Get-VerifiedSigner $apk
    $baseline = "dist/LiveTV-$flavor-2.1.0.apk"
    if ((Test-Path $baseline) -and $signer -ne (Get-VerifiedSigner $baseline)) {throw 'Signer changed'}
    $meta = & $aapt dump badging $apk
    if ($LASTEXITCODE) {throw 'Metadata missing'}
    $meta | Where-Object {$_ -match '^(package:|native-code:|sdkVersion:|leanback-launchable-activity:)'}
    if ($meta[0] -notmatch "versionName='([0-9.]+)'") {throw 'Version missing'}
    $version=$Matches[1]
    $archive = [IO.Compression.ZipFile]::OpenRead((Resolve-Path $apk).Path)
    try {
        if ($archive.Entries.FullName -match '\.so$') {throw 'Unexpected native library'}
    } finally { $archive.Dispose() }
    if ($flavor -eq 'tv' -and !($meta -match '^leanback-launchable-activity:')) {throw 'Missing TV launcher'}
    $path="dist/LiveTV-$flavor-$version.apk"
    Copy-Item -LiteralPath $apk -Destination $path
    Get-Item $path | Select-Object Name,Length
}
