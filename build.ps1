param(
    [ValidatePattern('^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$')]
    [string]$AppId = 'io.github.wiredroid.bottomswipenav',
    [string]$SdkRoot = $env:ANDROID_HOME,
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$SigningKey,
    [string]$SigningCertificate,
    [string]$OutputDirectory = (Join-Path $PSScriptRoot 'dist')
)
$ErrorActionPreference = 'Stop'
$localTools = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
if (!$SdkRoot -and $env:ANDROID_SDK_ROOT) { $SdkRoot = $env:ANDROID_SDK_ROOT }
if ($SdkRoot) {
    $sdk = Join-Path $SdkRoot 'platforms/android-36/android.jar'
    $tools = Join-Path $SdkRoot 'build-tools/36.0.0'
    $aapt = Join-Path $tools 'aapt2.exe'
} else {
    $sdk = Join-Path $localTools 'android-sdk/android-36/android.jar'
    $tools = Join-Path $localTools 'build-tools/android-16'
    $aapt = Join-Path $localTools 'tools/aapt2.exe'
}
if ($JavaHome) {
    $jdk = Join-Path $JavaHome 'bin'
} elseif (Get-Command javac.exe -ErrorAction SilentlyContinue) {
    $jdk = Split-Path (Get-Command javac.exe).Source
} else {
    $jdk = (Get-ChildItem (Join-Path $localTools 'java') -Recurse -Filter javac.exe | Select-Object -First 1).DirectoryName
}
$android = Join-Path $jdk 'java.exe'
$key = if ($SigningKey) { (Resolve-Path $SigningKey).Path } else { Join-Path $localTools 'overlay-signing-key.pk8' }
$cert = if ($SigningCertificate) { (Resolve-Path $SigningCertificate).Path } else { Join-Path $localTools 'overlay-cert.pem' }
$output = (New-Item -ItemType Directory -Path $OutputDirectory -Force).FullName
$build = Join-Path $PSScriptRoot 'build'
$swipeApk = Join-Path $output 'Bottom-Swipe-for-OnePlus.apk'

function Write-Source($path, $value) {
    $null = New-Item -Path (Split-Path -Parent $path) -ItemType Directory -Force
    [IO.File]::WriteAllText($path, $value.Replace("`r`n", "`n") + "`n", [Text.UTF8Encoding]::new($false))
}

function Invoke-Checked($command, $parameters) {
    & $command @parameters
    if ($LASTEXITCODE -ne 0) { throw "$command failed with exit code $LASTEXITCODE" }
}

function Sign-Apk($unsigned, $aligned, $signed) {
    Invoke-Checked (Join-Path $tools 'zipalign.exe') @('-f', '4', $unsigned, $aligned)
    $signer = Join-Path $tools 'lib/apksigner.jar'
    Invoke-Checked $android @('-jar', $signer, 'sign', '--key', $key, '--cert', $cert,
        '--v4-signing-enabled', 'false', '--out', $signed, $aligned)
    Invoke-Checked $android @('-jar', $signer, 'verify', $signed)
}

function Get-LibxposedClasses([string]$name, [string]$cacheName) {
    $localJar = Join-Path $localTools "$cacheName/classes.jar"
    if (Test-Path -LiteralPath $localJar) { return $localJar }

    $cache = (New-Item -ItemType Directory -Path (Join-Path $build "dependencies/$name") -Force).FullName
    $jar = Join-Path $cache 'classes.jar'
    if (!(Test-Path -LiteralPath $jar)) {
        $version = '102.0.0'
        $aar = Join-Path $cache "$name.aar"
        Invoke-WebRequest -Uri "https://repo.maven.apache.org/maven2/io/github/libxposed/$name/$version/$name-$version.aar" -OutFile $aar
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $zip = [IO.Compression.ZipFile]::OpenRead($aar)
        try { [IO.Compression.ZipFileExtensions]::ExtractToFile($zip.GetEntry('classes.jar'), $jar) }
        finally { $zip.Dispose() }
    }
    return $jar
}

foreach ($required in @($sdk, $aapt, $android, $key, $cert)) {
    if (!(Test-Path -LiteralPath $required)) { throw "Required build input missing: $required" }
}

$app = Join-Path $build 'lsposed'
$classes = Join-Path $app 'classes'
$payload = Join-Path $app 'payload'
$null = New-Item -Path $classes,$payload -ItemType Directory -Force
$androidManifest = Join-Path $app 'AndroidManifest.xml'
$manifestTemplate = @'
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="APPLICATION_ID" android:versionCode="24" android:versionName="2.1.10">
    <application android:label="Bottom Swipe for OnePlus" android:description="@string/module_description"
        android:name="dev.local.bottomswipenav.NavigationApp" android:theme="@android:style/Theme.Material.NoActionBar"
        android:icon="@drawable/app_icon"
        android:useEmbeddedDex="true">
        <activity android:name="dev.local.bottomswipenav.MarksActivity" android:exported="true" android:windowSoftInputMode="adjustResize">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.INFO" />
            </intent-filter>
        </activity>
        <provider android:name="io.github.libxposed.service.XposedProvider"
            android:authorities="APPLICATION_ID.XposedService" android:exported="true" />
    </application>
</manifest>
'@
Write-Source $androidManifest $manifestTemplate.Replace('APPLICATION_ID', $AppId)
$resources = Join-Path $app 'res'
$brandDestination = (New-Item -ItemType Directory -Path (Join-Path $resources 'drawable-nodpi') -Force).FullName
foreach ($asset in @('oneplus_mark.png','coloros_mark.png')) {
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot "branding/$asset") -Destination (Join-Path $brandDestination $asset)
}
Write-Source (Join-Path $resources 'drawable/app_icon.xml') @'
<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:pathData="M24,0H84Q108,0 108,24V84Q108,108 84,108H24Q0,108 0,84V24Q0,0 24,0Z">
        <aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="15" android:startY="8"
            android:endX="100" android:endY="102" android:startColor="#28467A" android:centerColor="#172D50" android:endColor="#0B142A" /></aapt:attr>
    </path>
    <path android:fillColor="#2D5181" android:fillAlpha="0.65" android:pathData="M0,68C21,43 49,41 74,52C89,59 99,57 108,50V63C96,72 85,72 67,66C45,58 21,60 0,87Z" />
    <path android:strokeColor="#6297CB" android:strokeAlpha="0.46" android:strokeWidth="1" android:fillColor="#00000000"
        android:pathData="M32,12H76Q96,12 96,32V76Q96,96 76,96H32Q12,96 12,76V32Q12,12 32,12Z" />
    <path android:strokeColor="#7DEBE1" android:strokeWidth="5" android:strokeLineCap="round" android:strokeLineJoin="round"
        android:pathData="M44,47L54,37L64,47M54,38V58" />
    <path android:strokeColor="#E0EEFF" android:strokeWidth="5" android:strokeLineCap="round"
        android:pathData="M21,69H36M46.5,69H61.5M72,69H87" />
</vector>
'@
Write-Source (Join-Path $resources 'drawable-anydpi-v26/app_icon.xml') @'
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/app_icon_background" />
    <foreground android:drawable="@drawable/app_icon_foreground" />
    <monochrome android:drawable="@drawable/app_icon_monochrome" />
</adaptive-icon>
'@
Write-Source (Join-Path $resources 'drawable/app_icon_background.xml') @'
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <gradient android:angle="315" android:startColor="#34588F" android:centerColor="#18375C" android:endColor="#0C1A33" />
</shape>
'@
Write-Source (Join-Path $resources 'drawable/app_icon_foreground.xml') @'
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#8CB9FB" android:fillAlpha="0.28"
        android:pathData="M0,77C23,50 49,50 76,61C89,66 100,65 108,55V66C96,78 83,77 65,69C39,58 17,70 0,89Z" />
    <path android:strokeColor="#6EEBDD" android:strokeWidth="5.5" android:strokeLineCap="round" android:strokeLineJoin="round"
        android:pathData="M44,47L54,37L64,47M54,38V57" />
    <path android:strokeColor="#F1F7FF" android:strokeWidth="5.5" android:strokeLineCap="round"
        android:pathData="M26,67H39M47.5,67H60.5M69,67H82" />
</vector>
'@
Write-Source (Join-Path $resources 'drawable/app_icon_monochrome.xml') @'
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:strokeColor="#FFFFFFFF" android:strokeWidth="5.5" android:strokeLineCap="round" android:strokeLineJoin="round"
        android:pathData="M44,47L54,37L64,47M54,38V57M26,67H39M47.5,67H60.5M69,67H82" />
</vector>
'@
Write-Source (Join-Path $resources 'values/strings.xml') @'
<resources>
    <string name="module_description">Three separate bottom swipe actions for the OnePlus 16.</string>
</resources>
'@
$api = Get-LibxposedClasses 'api' 'libxposed'
$service = Get-LibxposedClasses 'service' 'libxposed-service'
$interfaces = Get-LibxposedClasses 'interface' 'libxposed-interface'
$sources = @(Get-ChildItem (Join-Path $PSScriptRoot 'src') -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName)
Invoke-Checked (Join-Path $jdk 'javac.exe') (@('--release', '17', '-classpath', "$sdk;$api;$service;$interfaces", '-d', $classes) + $sources)
$classJar = Join-Path $app 'java-classes.jar'
Invoke-Checked (Join-Path $jdk 'jar.exe') @('--create', '--file', $classJar, '-C', $classes, '.')
$d8 = Join-Path $tools 'lib/d8.jar'
Invoke-Checked $android @('-cp', $d8, 'com.android.tools.r8.D8', '--release', '--min-api', '30',
    '--lib', $sdk, '--classpath', $api, '--output', $payload, $classJar, $service, $interfaces)
Write-Source (Join-Path $payload 'META-INF/xposed/java_init.list') 'dev.local.bottomswipenav.BottomSwipeModule'
Write-Source (Join-Path $payload 'META-INF/xposed/scope.list') 'com.android.systemui'
Write-Source (Join-Path $payload 'META-INF/xposed/module.prop') @'
minApiVersion=102
targetApiVersion=102
staticScope=true
'@
$notice = Join-Path $PSScriptRoot 'third-party/libxposed-LICENSE.txt'
if (Test-Path -LiteralPath $notice) {
    Copy-Item -LiteralPath $notice -Destination (Join-Path $payload 'META-INF/LICENSE-libxposed.txt')
}
$compiled = Join-Path $app 'resources.zip'
$unsigned = Join-Path $app 'unsigned.apk'
Invoke-Checked $aapt @('compile', '--dir', $resources, '-o', $compiled)
Invoke-Checked $aapt @('link', '-I', $sdk, '--manifest', $androidManifest,
    '--min-sdk-version', '30', '--target-sdk-version', '36', '-o', $unsigned, $compiled)
Invoke-Checked (Join-Path $jdk 'jar.exe') @('--update', '--no-compress', '--file', $unsigned,
    '-C', $payload, 'classes.dex', '-C', $payload, 'META-INF')
Sign-Apk $unsigned (Join-Path $app 'aligned.apk') $swipeApk
Get-Item -LiteralPath $swipeApk | Select-Object Name,Length
