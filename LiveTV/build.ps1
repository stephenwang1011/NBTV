param([string]$task = 'assembleRelease')
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$gradle = Get-ChildItem "$env:USERPROFILE\.gradle\wrapper\dists\gradle-8.11.1-bin\*\gradle-8.11.1\bin\gradle.bat" | Select-Object -First 1
if (!(Test-Path signing/live.p12)) {
    if (!(Test-Path signing)) {New-Item -ItemType Directory signing | Out-Null}
    if (!(Test-Path signing/password.txt)) {
        [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)) | Set-Content signing/password.txt -Encoding ascii
    }
    & "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -alias live -keystore signing/live.p12 -storetype PKCS12 -storepass:file signing/password.txt -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Young LiveTV"
    if ($LASTEXITCODE) {throw 'Signing key generation failed'}
}
& $gradle.FullName $task --console=plain --max-workers=4
exit $LASTEXITCODE
