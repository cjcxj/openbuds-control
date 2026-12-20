[CmdletBinding()]
param(
    # Toolchain locations are discovered from the environment/PATH by default.
    # Pass any of these parameters to override the discovered location.
    [string]$SdkRoot = '',
    [string]$AndroidPlatform = 'android-35',
    [string]$JdkHome = '',
    [string]$PythonPath = ''
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$testsDir = $PSScriptRoot
$projectDir = Split-Path -Parent $testsDir
if ([string]::IsNullOrWhiteSpace($projectDir)) {
    throw 'Could not determine the project directory from $PSScriptRoot.'
}
$out = Join-Path $testsDir 'out-unit'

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
$javaExe = $null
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
        $javaExe = $configuredJava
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
    # Ask javac for java.home so JAVA_HOME and bin/java point at a real JDK.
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
        $javaExe = Join-Path $jdkBin 'java.exe'
        $resolvedJdkHome = $JdkHome
    } else {
        $jdkBin = Split-Path -Parent $javacExe
        $javaExe = Join-Path $jdkBin 'java.exe'
        if (-not (Test-Path -LiteralPath $javaExe -PathType Leaf)) {
            $javaCommand = Get-Command 'java.exe' -ErrorAction SilentlyContinue
            if ($null -eq $javaCommand) {
                throw ("java.exe was not found in '{0}' or on PATH." -f $jdkBin)
            }
            $javaExe = $javaCommand.Source
        }
    }
}

if ($null -ne $resolvedJdkHome) {
    $env:JAVA_HOME = $resolvedJdkHome
}
# Put the resolved JDK first so tools launched from this script (including
# tests/audit_check.py, which looks up javac/java on PATH) use the same JDK.
$env:Path = "{0};{1}" -f $jdkBin, $env:Path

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

$androidJar = Join-Path $SdkRoot ("platforms\{0}\android.jar" -f $AndroidPlatform)
if (-not (Test-Path -LiteralPath $androidJar -PathType Leaf)) {
    throw ("Android platform '{0}' was not found under SDK '{1}' (expected {2}). Install it or pass -AndroidPlatform." -f $AndroidPlatform, $SdkRoot, $androidJar)
}

# ---------------------------------------------------------------------------
# Run the protocol audit and the Java test groups.
# ---------------------------------------------------------------------------
$tests = @(Get-ChildItem -LiteralPath $testsDir -Filter '*Test.java' -File | Sort-Object Name)
if ($tests.Count -eq 0) {
    throw ("No *Test.java files were found in '{0}'." -f $testsDir)
}
if (-not (Test-Path -LiteralPath $out)) {
    New-Item -ItemType Directory -Path $out -Force | Out-Null
}

Push-Location $projectDir
try {
    Invoke-Native -FilePath $pythonExe -ArgumentList @('tests/audit_check.py')

    $javacArgs = @(
        '--release', '11',
        '-encoding', 'UTF-8',
        '-classpath', $androidJar,
        '-sourcepath', (Join-Path $projectDir 'src'),
        '-d', $out
    ) + @($tests.FullName)
    Invoke-Native -FilePath $javacExe -ArgumentList $javacArgs

    foreach ($test in $tests) {
        $name = $test.BaseName
        if ($name -ne 'DeviceCatalogTest') {
            $name = "io.github.cjcxj.openbudscontrol.$name"
        }
        Invoke-Native -FilePath $javaExe -ArgumentList @('-Dfile.encoding=UTF-8', '-cp', $out, $name)
        Write-Host ("[PASS] {0}" -f $test.BaseName)
    }
} finally {
    Pop-Location
}

Write-Host ("All {0} Java test groups passed; protocol audit passed." -f $tests.Count)
