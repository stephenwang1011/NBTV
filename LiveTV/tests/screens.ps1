param([string]$Device='emulator-5586')
$ErrorActionPreference='Stop'
Set-Location (Split-Path $PSScriptRoot)
function Invoke-TestDevice {
    & "$env:ANDROID_HOME\platform-tools\adb.exe" -s $Device @args
    if($LASTEXITCODE){throw "ADB failed $args"}
}
if ($Device -notmatch '^emulator-\d+$') {throw 'Emulator required'}
$folder='build/screens'
New-Item -ItemType Directory -Path $folder -Force | Out-Null
foreach($flavor in 'phone','tv'){
    Invoke-TestDevice install -r "app/build/outputs/apk/$flavor/debug/app-$flavor-debug.apk"
    $id='cn.young.livetv'
    $sizes=@('1080x1920:440','1080x2400:440','1220x2712:480','1260x2800:480','1440x2560:560','1440x3200:560')
    if($flavor -eq 'tv'){
        $id+='.tv'
        $sizes=@('1080x1920:320','1080x2048:320','1440x2560:420','2160x3840:640')
    }
    foreach($config in $sizes){
        $size,$density=$config.Split(':')
        Invoke-TestDevice shell am force-stop $id
        Invoke-TestDevice shell wm size $size
        Invoke-TestDevice shell wm density $density
        Invoke-TestDevice shell am start -W -n "$id/cn.young.livetv.PreviewActivity" | Out-Null
        Start-Sleep -Milliseconds 1100
        if ($flavor -eq 'tv') {
            Invoke-TestDevice shell input keyevent 20 20
            Start-Sleep -Milliseconds 350
        }
        Invoke-TestDevice shell screencap -p /sdcard/liveui.png
        $path="$folder/$flavor-$size.png"
        Invoke-TestDevice pull /sdcard/liveui.png $path
        $im=[System.Drawing.Image]::FromFile((Resolve-Path $path).Path)
        Write-Host $flavor $im.Width $im.Height
        $ratio=[Math]::Min(680/$im.Width,600/$im.Height)
        $im.GetThumbnailImage([int]($im.Width*$ratio),[int]($im.Height*$ratio),$null,[IntPtr]::Zero).Save((Join-Path $PWD "$folder/$flavor-$size-small.png"),[Drawing.Imaging.ImageFormat]::Png)
        $im.Dispose()
    }
}
