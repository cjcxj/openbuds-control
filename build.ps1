[CmdletBinding()]
param(
    # Toolchain paths are discovered from the environment/PATH by default.
    # Pass any of these parameters to override the discovered location.
    [string]$SdkRoot = '',
    [string]$BuildToolsVersion = '36.1.0',
    [string]$AndroidPlatform = 'android-35',
    [string]$JdkHome = '',
    [string]$PythonPath = '',

    # Manifest/package values.
    [int]$MinSdk = 26,
    [int]$TargetSdk = 35,
    [int]$VersionCode = 6,
    [string]$VersionName = '2.1.3'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$ProjectDir = $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($ProjectDir)) {
    throw 'Could not determine the project directory from $PSScriptRoot.'
}

function Invoke-Native {
    param(
        [Parameter(Mandatory = $true)][string]$FilePath,
        [Parameter(Mandatory = $true)][string[]]$ArgumentList
    )

    Write-Host ("==> {0} {1}" -f (Split-Path -Leaf $FilePath), ($ArgumentList -join ' '))
    # Windows PowerShell 5.1 turns native stderr (javac notes, tool warnings)
    # into terminating errors when ErrorActionPreference is Stop. Keep the
    # process running and judge success by the exit code instead.
    $previousEap = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $FilePath @ArgumentList
    } finally {
        $ErrorActionPreference = $previousEap
    }
    if ($LASTEXITCODE -ne 0) {
        throw ("Command failed with exit code {0}: {1}" -f $LASTEXITCODE, $FilePath)
    }
}

# ---------------------------------------------------------------------------
# Resolve the JDK: use -JdkHome, then JAVA_HOME, otherwise javac on PATH.
# ---------------------------------------------------------------------------
$resolvedJdkHome = $null
$jdkBin = $null
$javacExe = $null
$configuredJdkSource = $null

if (-not [string]::IsNullOrWhiteSpace($JdkHome)) {
    $configuredJdkSource = '-JdkHome'
} else {
    $envJavaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME')
    if (-not [string]::IsNullOrWhiteSpace($envJavaHome)) {
        $JdkHome = $envJavaHome
        $configuredJdkSource = 'JAVA_HOME'
    }
}

if ($null -ne $configuredJdkSource) {
    $configuredJavac = Join-Path $JdkHome 'bin\javac.exe'
    $configuredJava = Join-Path $JdkHome 'bin\java.exe'
    if ((Test-Path -LiteralPath $configuredJavac -PathType Leaf) -and
        (Test-Path -LiteralPath $configuredJava -PathType Leaf)) {
        $jdkBin = Join-Path $JdkHome 'bin'
        $javacExe = $configuredJavac
        $resolvedJdkHome = $JdkHome
    } elseif ($configuredJdkSource -eq '-JdkHome') {
        throw ("JDK not found at '{0}' (from -JdkHome): expected bin\javac.exe and bin\java.exe." -f $JdkHome)
    } else {
        Write-Warning ("JAVA_HOME '{0}' does not contain bin\javac.exe and bin\java.exe; falling back to javac on PATH." -f $JdkHome)
    }
}

if ($null -eq $resolvedJdkHome) {
    $javacCommand = Get-Command 'javac.exe' -ErrorAction SilentlyContinue
    if ($null -eq $javacCommand) {
        if ($null -ne $configuredJdkSource) {
            throw ("JDK not found: '{0}' (from {1}) is not a valid JDK and javac.exe is not on PATH. Set JAVA_HOME or pass -JdkHome." -f $JdkHome, $configuredJdkSource)
        }
        throw 'JDK not found: set JAVA_HOME or pass -JdkHome, or add javac.exe to PATH.'
    }
    $javacExe = $javacCommand.Source

    # A PATH entry such as Oracle's javapath is often only a launcher shim.
    # Ask javac for java.home so JAVA_HOME and jar/keytool point at a real JDK.
    $probedJdkHome = $null
    $probeErrorActionPreference = $ErrorActionPreference
    $javacSettings = ''
    $javacProbeExit = -1
    try {
        # javac writes its settings to stderr; keep Windows PowerShell from
        # turning that redirected output into a terminating error.
        $ErrorActionPreference = 'Continue'
        $javacSettings = (& $javacExe -J-XshowSettings:properties -version 2>&1 | Out-String)
        $javacProbeExit = $LASTEXITCODE
    } catch {
        $javacProbeExit = -1
    } finally {
        $ErrorActionPreference = $probeErrorActionPreference
    }
    if (($javacProbeExit -eq 0) -and ($javacSettings -match '(?m)^\s*java\.home\s*=\s*(.+?)\s*$')) {
        $candidateHome = $Matches[1].Trim()
        if ((Test-Path -LiteralPath (Join-Path $candidateHome 'bin\javac.exe') -PathType Leaf) -and
            (Test-Path -LiteralPath (Join-Path $candidateHome 'bin\java.exe') -PathType Leaf)) {
            $probedJdkHome = $candidateHome
        }
    }

    if ($null -ne $probedJdkHome) {
        $JdkHome = $probedJdkHome
        $jdkBin = Join-Path $JdkHome 'bin'
        $javacExe = Join-Path $jdkBin 'javac.exe'
        $resolvedJdkHome = $JdkHome
    } else {
        $jdkBin = Split-Path -Parent $javacExe
    }
}

# Only override JAVA_HOME when it points at a directory with bin\java.exe.
# Otherwise leave it untouched so d8/apksigner can use java from PATH.
if ($null -ne $resolvedJdkHome) {
    $env:JAVA_HOME = $resolvedJdkHome
}
$env:Path = "{0};{1}" -f $jdkBin, $env:Path

$jarExe = Join-Path $jdkBin 'jar.exe'
if (-not (Test-Path -LiteralPath $jarExe -PathType Leaf)) {
    $jarCommand = Get-Command 'jar.exe' -ErrorAction SilentlyContinue
    if ($null -eq $jarCommand) {
        throw ("jar.exe was not found in '{0}' or on PATH." -f $jdkBin)
    }
    $jarExe = $jarCommand.Source
}

$keytoolExe = Join-Path $jdkBin 'keytool.exe'
if (-not (Test-Path -LiteralPath $keytoolExe -PathType Leaf)) {
    $keytoolCommand = Get-Command 'keytool.exe' -ErrorAction SilentlyContinue
    if ($null -eq $keytoolCommand) {
        throw ("keytool.exe was not found in '{0}' or on PATH." -f $jdkBin)
    }
    $keytoolExe = $keytoolCommand.Source
}

$javaExe = Join-Path $jdkBin 'java.exe'
if (-not (Test-Path -LiteralPath $javaExe -PathType Leaf)) {
    $javaCommand = Get-Command 'java.exe' -ErrorAction SilentlyContinue
    if ($null -eq $javaCommand) {
        throw ("java.exe was not found in '{0}' or on PATH." -f $jdkBin)
    }
    $javaExe = $javaCommand.Source
}

# ---------------------------------------------------------------------------
# Resolve Python: -PythonPath, otherwise python.exe from PATH.
# ---------------------------------------------------------------------------
$pythonExe = $null
if (-not [string]::IsNullOrWhiteSpace($PythonPath)) {
    if (-not (Test-Path -LiteralPath $PythonPath -PathType Leaf)) {
        throw ("Python not found at '{0}' (from -PythonPath)." -f $PythonPath)
    }
    $pythonExe = $PythonPath
} else {
    $pythonCommand = Get-Command 'python.exe' -ErrorAction SilentlyContinue
    if ($null -eq $pythonCommand) {
        throw 'Python not found: add python.exe to PATH or pass -PythonPath.'
    }
    $pythonExe = $pythonCommand.Source
}

# ---------------------------------------------------------------------------
# Resolve the Android SDK: -SdkRoot, then ANDROID_HOME / ANDROID_SDK_ROOT,
# then the default per-user SDK location.
# ---------------------------------------------------------------------------
$explicitSdkRoot = -not [string]::IsNullOrWhiteSpace($SdkRoot)
$sdkCandidates = @()
if ($explicitSdkRoot) {
    $sdkCandidates += $SdkRoot
} else {
    foreach ($envName in @('ANDROID_HOME', 'ANDROID_SDK_ROOT')) {
        $envValue = [Environment]::GetEnvironmentVariable($envName)
        if (-not [string]::IsNullOrWhiteSpace($envValue)) {
            $sdkCandidates += $envValue
        }
    }
    $localAppData = [Environment]::GetEnvironmentVariable('LOCALAPPDATA')
    if (-not [string]::IsNullOrWhiteSpace($localAppData)) {
        $sdkCandidates += (Join-Path $localAppData 'Android\Sdk')
    }
    $userProfileForSdk = [Environment]::GetEnvironmentVariable('USERPROFILE')
    if (-not [string]::IsNullOrWhiteSpace($userProfileForSdk)) {
        $sdkCandidates += (Join-Path $userProfileForSdk 'AppData\Local\Android\Sdk')
    }
}
$resolvedSdkRoot = $null
foreach ($candidate in $sdkCandidates) {
    if (Test-Path -LiteralPath $candidate -PathType Container) {
        $resolvedSdkRoot = $candidate
        break
    }
}
if ($null -eq $resolvedSdkRoot) {
    if ($explicitSdkRoot) {
        throw ("Android SDK not found at '{0}' (from -SdkRoot)." -f $SdkRoot)
    }
    if (@($sdkCandidates).Count -eq 0) {
        throw 'Android SDK not found: set ANDROID_HOME or ANDROID_SDK_ROOT, or pass -SdkRoot.'
    }
    throw ("Android SDK not found: set ANDROID_HOME or ANDROID_SDK_ROOT, or pass -SdkRoot. Checked: {0}" -f (@($sdkCandidates) -join '; '))
}
$SdkRoot = $resolvedSdkRoot

# ---------------------------------------------------------------------------
# Project paths and build-tools.
# ---------------------------------------------------------------------------
$buildToolsDir = Join-Path $SdkRoot ("build-tools\{0}" -f $BuildToolsVersion)
$androidJar = Join-Path $SdkRoot ("platforms\{0}\android.jar" -f $AndroidPlatform)

if (-not (Test-Path -LiteralPath $androidJar -PathType Leaf)) {
    throw ("Android platform '{0}' was not found under SDK '{1}' (expected {2}). Install it or pass -AndroidPlatform." -f $AndroidPlatform, $SdkRoot, $androidJar)
}
if (-not (Test-Path -LiteralPath $buildToolsDir -PathType Container)) {
    throw ("Android build-tools '{0}' were not found under SDK '{1}' (expected {2}). Install them or pass -BuildToolsVersion." -f $BuildToolsVersion, $SdkRoot, $buildToolsDir)
}
$aapt2 = Join-Path $buildToolsDir 'aapt2.exe'
$d8 = Join-Path $buildToolsDir 'd8.bat'
$zipalign = Join-Path $buildToolsDir 'zipalign.exe'
$apksigner = Join-Path $buildToolsDir 'apksigner.bat'

$resDir = Join-Path $ProjectDir 'res'
$srcDir = Join-Path $ProjectDir 'src'
$manifest = Join-Path $ProjectDir 'AndroidManifest.xml'
$buildDir = Join-Path $ProjectDir 'build'
$genDir = Join-Path $buildDir 'gen'
$classesDir = Join-Path $buildDir 'classes'
$dexDir = Join-Path $buildDir 'dex'
$outDir = Join-Path $ProjectDir 'out'

$resZip = Join-Path $buildDir 'res.zip'
$unalignedApk = Join-Path $buildDir 'app-unaligned.apk'
$classesJar = Join-Path $buildDir 'classes.jar'
$classesDex = Join-Path $dexDir 'classes.dex'
$withDexApk = Join-Path $buildDir 'app-with-dex.apk'
$alignedApk = Join-Path $buildDir 'app-aligned.apk'
$sourceArgFile = Join-Path $buildDir 'sources.txt'
$outApk = Join-Path $outDir ("openbuds-control-{0}.apk" -f $VersionName)

$requiredFiles = @(
    $manifest,
    $androidJar,
    $aapt2,
    $d8,
    $zipalign,
    $apksigner,
    $javacExe,
    $javaExe,
    $jarExe,
    $keytoolExe,
    $pythonExe
)
foreach ($requiredFile in $requiredFiles) {
    if (-not (Test-Path -LiteralPath $requiredFile -PathType Leaf)) {
        throw ("Required file was not found: {0}" -f $requiredFile)
    }
}
foreach ($requiredDir in @($resDir, $srcDir)) {
    if (-not (Test-Path -LiteralPath $requiredDir -PathType Container)) {
        throw ("Required directory was not found: {0}" -f $requiredDir)
    }
}

# ---------------------------------------------------------------------------
# a. Clean build/ and out/, then create the working directories.
# ---------------------------------------------------------------------------
Write-Host '==> Cleaning build and out directories'
foreach ($dir in @($buildDir, $outDir)) {
    if (Test-Path -LiteralPath $dir) {
        Remove-Item -LiteralPath $dir -Recurse -Force
    }
}
foreach ($dir in @($buildDir, (Join-Path $buildDir 'res'), $genDir, $classesDir, $dexDir, $outDir)) {
    if (-not (Test-Path -LiteralPath $dir)) {
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
    }
}

# ---------------------------------------------------------------------------
# b. Compile resources.
# ---------------------------------------------------------------------------
Invoke-Native -FilePath $aapt2 -ArgumentList @(
    'compile',
    '--dir', $resDir,
    '-o', $resZip
)
if (-not (Test-Path -LiteralPath $resZip -PathType Leaf)) {
    throw ("aapt2 compile did not produce {0}" -f $resZip)
}

# ---------------------------------------------------------------------------
# c. Link resources and manifest, and generate R.java.
# ---------------------------------------------------------------------------
Invoke-Native -FilePath $aapt2 -ArgumentList @(
    'link',
    '-o', $unalignedApk,
    '-I', $androidJar,
    '--manifest', $manifest,
    '-R', $resZip,
    '--java', $genDir,
    '--min-sdk-version', [string]$MinSdk,
    '--target-sdk-version', [string]$TargetSdk,
    '--version-code', [string]$VersionCode,
    '--version-name', $VersionName,
    '--auto-add-overlay'
)
$generatedR = Join-Path $genDir 'io\github\cjcxj\openbudscontrol\R.java'
if (-not (Test-Path -LiteralPath $generatedR -PathType Leaf)) {
    throw ("aapt2 link did not generate {0}" -f $generatedR)
}

# ---------------------------------------------------------------------------
# d. Compile all Java sources with javac, using an @argfile for the file list.
# ---------------------------------------------------------------------------
$javaSourceFiles = @()
$javaSourceFiles += @(Get-ChildItem -LiteralPath $srcDir -Recurse -File -Filter '*.java' | Sort-Object FullName)
$javaSourceFiles += @(Get-ChildItem -LiteralPath $genDir -Recurse -File -Filter '*.java' | Sort-Object FullName)
$javaSourceFiles = @($javaSourceFiles)
if ($javaSourceFiles.Count -eq 0) {
    throw 'No Java sources were found under src/ or build/gen.'
}

# Use forward slashes and one quoted path per line so spaces in the project
# path and very long source lists are both handled correctly.
$sourceArgLines = @()
foreach ($sourceFile in $javaSourceFiles) {
    $sourceArgLines += ('"{0}"' -f ($sourceFile.FullName -replace '\\', '/'))
}
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllLines($sourceArgFile, [string[]]$sourceArgLines, $utf8NoBom)

Invoke-Native -FilePath $javacExe -ArgumentList @(
    '--release', '11',
    '-nowarn',
    '-encoding', 'UTF-8',
    '-classpath', $androidJar,
    '-d', $classesDir,
    ("@{0}" -f $sourceArgFile)
)

# ---------------------------------------------------------------------------
# e. Package compiled classes into a jar.
# ---------------------------------------------------------------------------
Invoke-Native -FilePath $jarExe -ArgumentList @(
    'cf', $classesJar,
    '-C', $classesDir,
    '.'
)
if (-not (Test-Path -LiteralPath $classesJar -PathType Leaf)) {
    throw ("jar did not produce {0}" -f $classesJar)
}

# ---------------------------------------------------------------------------
# f. Convert the jar to classes.dex with d8.
# ---------------------------------------------------------------------------
Invoke-Native -FilePath $d8 -ArgumentList @(
    '--release',
    '--min-api', [string]$MinSdk,
    '--lib', $androidJar,
    '--output', $dexDir,
    $classesJar
)
if (-not (Test-Path -LiteralPath $classesDex -PathType Leaf)) {
    throw ("d8 did not produce {0}" -f $classesDex)
}

# ---------------------------------------------------------------------------
# g. Copy classes.dex into the APK with Python's zipfile module.
# ---------------------------------------------------------------------------
$addDexPy = Join-Path $buildDir 'add_dex.py'
$addDexSource = @'
import os
import sys
import zipfile

base_apk, dex_path, output_apk = sys.argv[1:]
if not os.path.isfile(base_apk):
    raise SystemExit("missing base APK: " + base_apk)
if not os.path.isfile(dex_path):
    raise SystemExit("missing dex: " + dex_path)

with zipfile.ZipFile(base_apk, "r") as source, zipfile.ZipFile(output_apk, "w") as target:
    for entry in source.infolist():
        if entry.filename == "classes.dex":
            continue
        data = source.read(entry.filename)
        info = zipfile.ZipInfo(entry.filename, date_time=entry.date_time)
        info.external_attr = entry.external_attr
        info.compress_type = entry.compress_type
        target.writestr(info, data)
    target.write(dex_path, "classes.dex", compress_type=zipfile.ZIP_DEFLATED)

with zipfile.ZipFile(output_apk, "r") as check:
    names = check.namelist()
    if "classes.dex" not in names:
        raise SystemExit("classes.dex is missing from the output APK")
    dex_entry = check.getinfo("classes.dex")
    if dex_entry.compress_type != zipfile.ZIP_DEFLATED:
        raise SystemExit("classes.dex is not stored with DEFLATED compression")
    if dex_entry.file_size != os.path.getsize(dex_path):
        raise SystemExit("classes.dex size mismatch in the output APK")
    for required_name in ("AndroidManifest.xml", "resources.arsc"):
        if required_name not in names:
            raise SystemExit("missing entry in the output APK: " + required_name)
    print("classes.dex added: {0} bytes, method={1}".format(dex_entry.file_size, dex_entry.compress_type))
'@
[System.IO.File]::WriteAllText($addDexPy, $addDexSource, $utf8NoBom)

Invoke-Native -FilePath $pythonExe -ArgumentList @(
    $addDexPy,
    $unalignedApk,
    $classesDex,
    $withDexApk
)
if (-not (Test-Path -LiteralPath $withDexApk -PathType Leaf)) {
    throw ("Python did not produce {0}" -f $withDexApk)
}

# ---------------------------------------------------------------------------
# h. 4-byte align the APK before signing.
# ---------------------------------------------------------------------------
Invoke-Native -FilePath $zipalign -ArgumentList @(
    '-f', '4',
    $withDexApk,
    $alignedApk
)
if (-not (Test-Path -LiteralPath $alignedApk -PathType Leaf)) {
    throw ("zipalign did not produce {0}" -f $alignedApk)
}

# ---------------------------------------------------------------------------
# i. Sign with the user's debug keystore, or generate a local fallback.
# ---------------------------------------------------------------------------
$userProfile = $env:USERPROFILE
if ([string]::IsNullOrWhiteSpace($userProfile)) {
    $userProfile = [Environment]::GetFolderPath('UserProfile')
}
$defaultKeystore = Join-Path $userProfile '.android\debug.keystore'
if (Test-Path -LiteralPath $defaultKeystore -PathType Leaf) {
    $keystore = $defaultKeystore
    Write-Host ("==> Using debug keystore {0}" -f $keystore)
} else {
    $keystore = Join-Path $buildDir 'debug.keystore'
    Write-Host ("==> Generating debug keystore {0}" -f $keystore)
    Invoke-Native -FilePath $keytoolExe -ArgumentList @(
        '-genkeypair',
        '-v',
        '-keystore', $keystore,
        '-alias', 'androiddebugkey',
        '-keysize', '2048',
        '-keyalg', 'RSA',
        '-validity', '10000',
        '-storepass', 'android',
        '-keypass', 'android',
        '-dname', 'CN=OpenBuds Control,O=Local,C=CN'
    )
}

if (Test-Path -LiteralPath $outApk -PathType Leaf) {
    Remove-Item -LiteralPath $outApk -Force
}

Invoke-Native -FilePath $apksigner -ArgumentList @(
    'sign',
    '--ks', $keystore,
    '--ks-pass', 'pass:android',
    '--ks-key-alias', 'androiddebugkey',
    '--key-pass', 'pass:android',
    '--out', $outApk,
    $alignedApk
)
if (-not (Test-Path -LiteralPath $outApk -PathType Leaf)) {
    throw ("apksigner did not produce {0}" -f $outApk)
}

# ---------------------------------------------------------------------------
# j. Verify the signed APK and report its path and size.
# ---------------------------------------------------------------------------
Invoke-Native -FilePath $apksigner -ArgumentList @(
    'verify',
    '--verbose',
    '--print-certs',
    $outApk
)

$apkInfo = Get-Item -LiteralPath $outApk
$digest = (Get-FileHash -Algorithm SHA256 -LiteralPath $outApk).Hash.ToLowerInvariant()
[System.IO.File]::WriteAllText("$outApk.sha256", "$digest  $($apkInfo.Name)`n", [System.Text.Encoding]::ASCII)
Write-Host "APK SHA-256: $digest"
Write-Host ''
Write-Host ("APK path: {0}" -f $apkInfo.FullName)
Write-Host ("APK size: {0} bytes ({1:N2} MiB)" -f $apkInfo.Length, ($apkInfo.Length / 1MB))
