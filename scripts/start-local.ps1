param(
    [switch]$SkipBuild,
    [string]$JavaHome = 'C:\Program Files\Java\jdk-21',
    [string]$PostgresBin = 'C:\Program Files\PostgreSQL\18\bin',
    [int]$DatabasePort = 54329,
    [ValidateRange(1024, 65535)]
    [int]$BackendPort = 8081
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$backendRoot = Join-Path $projectRoot 'backend'
$runtimeRoot = Join-Path $projectRoot 'scratch\local-runtime'
$databasePath = Join-Path $runtimeRoot 'postgres'
$backendEnv = Join-Path $backendRoot '.env'
New-Item -ItemType Directory -Path $runtimeRoot -Force | Out-Null

function Require-Success([string]$Step) {
    if ($LASTEXITCODE -ne 0) { throw "$Step failed (exit $LASTEXITCODE)." }
}

function Wait-ForHttp([string]$Url, [int]$Seconds = 120) {
    $deadline = (Get-Date).AddSeconds($Seconds)
    while ((Get-Date) -lt $deadline) {
        try {
            $response = Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec 5
            if ($response.StatusCode -eq 200) { return }
        } catch { }
        Start-Sleep -Seconds 2
    }
    throw "Timed out waiting for $Url. Check logs in $runtimeRoot."
}

function New-LocalSecret {
    $bytes = New-Object byte[] 48
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    [Convert]::ToBase64String($bytes)
}

if (-not (Test-Path (Join-Path $JavaHome 'bin\java.exe'))) { throw 'Java 21 was not found. Supply -JavaHome.' }
if (-not (Test-Path (Join-Path $PostgresBin 'initdb.exe'))) { throw 'PostgreSQL was not found. Supply -PostgresBin.' }
$env:JAVA_HOME = $JavaHome
$env:Path = "$JavaHome\bin;$env:Path"
$java = Join-Path $JavaHome 'bin\java.exe'
$maven = (Get-Command mvn.cmd -ErrorAction Stop).Source
$node = (Get-Command node.exe -ErrorAction Stop).Source

# Build before changing the working frontend configuration or starting services.
if (-not $SkipBuild) {
    Push-Location $backendRoot
    try {
        & $maven -B "-Dmaven.repo.local=$runtimeRoot\m2" '-Dtest=!LiveResendEmailTest' test package
        Require-Success 'Backend build and tests'
    } finally { Pop-Location }
}
$jar = Join-Path $backendRoot 'target\flora-fusion-backend-1.0.0.jar'
if (-not (Test-Path $jar)) { throw 'Backend JAR is missing. Run again without -SkipBuild.' }

$passwordFile = Join-Path $runtimeRoot 'database-password.txt'
if (-not (Test-Path $passwordFile)) {
    Set-Content -LiteralPath $passwordFile -Value (New-LocalSecret) -Encoding ASCII
}
$databasePassword = (Get-Content -LiteralPath $passwordFile -Raw).Trim()
if (-not (Test-Path (Join-Path $databasePath 'PG_VERSION'))) {
    if (Test-Path $databasePath) { throw "An incomplete cluster exists at $databasePath. Inspect it before retrying; this script will not delete it." }
    & (Join-Path $PostgresBin 'initdb.exe') -D $databasePath -U flora_local --auth=scram-sha-256 "--pwfile=$passwordFile" --encoding=UTF8 --locale=C
    Require-Success 'Database initialization'
    Add-Content -LiteralPath (Join-Path $databasePath 'postgresql.conf') -Value "`nlisten_addresses = '127.0.0.1'`nport = $DatabasePort"
}

& (Join-Path $PostgresBin 'pg_ctl.exe') status -D $databasePath *> $null
if ($LASTEXITCODE -ne 0) {
    & (Join-Path $PostgresBin 'pg_ctl.exe') start -D $databasePath -l (Join-Path $runtimeRoot 'postgres.log') -w
    Require-Success 'Database startup'
}

$previousPgPassword = $env:PGPASSWORD
try {
    $env:PGPASSWORD = $databasePassword
    $exists = & (Join-Path $PostgresBin 'psql.exe') -h 127.0.0.1 -p $DatabasePort -U flora_local -d postgres -Atc "SELECT 1 FROM pg_database WHERE datname='flora_fusion'"
    Require-Success 'Database connection'
    if ($exists -ne '1') {
        & (Join-Path $PostgresBin 'createdb.exe') -h 127.0.0.1 -p $DatabasePort -U flora_local flora_fusion
        Require-Success 'Database creation'
    }
} finally { $env:PGPASSWORD = $previousPgPassword }

if (-not (Test-Path $backendEnv)) {
    $jwtSecret = New-LocalSecret
    @"
SERVER_ADDRESS=127.0.0.1
SERVER_PORT=$BackendPort
SPRING_PROFILES_ACTIVE=dev
DATABASE_URL=jdbc:postgresql://127.0.0.1:$DatabasePort/flora_fusion
DATABASE_USERNAME=flora_local
DATABASE_PASSWORD=$databasePassword
JWT_SECRET=$jwtSecret
CORS_ALLOWED_ORIGINS=http://localhost:3000,http://127.0.0.1:3000
FRONTEND_URL=http://localhost:3000
# External services remain unconfigured until you add your own credentials.
EMAIL_PROVIDER=mock
GEMINI_API_KEY=
GOOGLE_CLIENT_ID=
RAZORPAY_KEY_ID=
RAZORPAY_KEY_SECRET=
SHIPROCKET_TEST_MODE=true
SHIPROCKET_EMAIL=
SHIPROCKET_PASSWORD=
SHIPROCKET_PICKUP_LOCATION=Primary
N8N_WEBHOOK_URL=
N8N_WEBHOOK_SECRET=
N8N_INTERNAL_SECRET=
"@ | Set-Content -LiteralPath $backendEnv -Encoding ASCII
}

$backendLines = @(Get-Content -LiteralPath $backendEnv | Where-Object { $_ -notmatch '^SERVER_PORT=' })
$backendLines += "SERVER_PORT=$BackendPort"
Set-Content -LiteralPath $backendEnv -Value $backendLines -Encoding ASCII
$backendBaseUrl = "http://localhost:$BackendPort"
$backendListeners = @(Get-NetTCPConnection -LocalPort $BackendPort -State Listen -ErrorAction SilentlyContinue)
if ($backendListeners.Count -gt 0) {
    $pidFile = Join-Path $runtimeRoot 'backend.pid'
    $trackedProcessId = if (Test-Path $pidFile) { (Get-Content -LiteralPath $pidFile -Raw).Trim() } else { '' }
    $trackedProcess = if ($trackedProcessId -match '^\d+$') { Get-Process -Id ([int]$trackedProcessId) -ErrorAction SilentlyContinue } else { $null }
    $foreignListeners = @($backendListeners | Where-Object { [string]$_.OwningProcess -ne $trackedProcessId })
    if (-not $trackedProcess -or $trackedProcess.ProcessName -ne 'java' -or $foreignListeners.Count -gt 0) {
        throw "Port $BackendPort is occupied by another process. Run this script with -BackendPort and a free port, for example -BackendPort 8082."
    }
} else {
    $backendProcess = Start-Process -FilePath $java -ArgumentList @('-jar', 'target/flora-fusion-backend-1.0.0.jar') -WorkingDirectory $backendRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runtimeRoot 'backend.stdout.log') -RedirectStandardError (Join-Path $runtimeRoot 'backend.stderr.log')
    Set-Content -LiteralPath (Join-Path $runtimeRoot 'backend.pid') -Value $backendProcess.Id
}
Wait-ForHttp "$backendBaseUrl/actuator/health"
$products = Invoke-RestMethod "$backendBaseUrl/api/v1/products?size=100"
if (@($products.content).Count -lt 1) { throw 'The API returned no seeded products. Check the backend migration logs.' }

$frontendEnv = Join-Path $projectRoot '.env.local'
$envLines = if (Test-Path $frontendEnv) { @(Get-Content $frontendEnv) } else { @() }
$envLines = @($envLines | Where-Object { $_ -notmatch '^NEXT_PUBLIC_API_URL=' })
$envLines += "NEXT_PUBLIC_API_URL=$backendBaseUrl/api/v1"
Set-Content -LiteralPath $frontendEnv -Value $envLines -Encoding ASCII

if (-not (Test-Path (Join-Path $projectRoot 'node_modules\next\dist\bin\next'))) {
    Push-Location $projectRoot
    try { & npm.cmd ci; Require-Success 'Frontend dependency installation' } finally { Pop-Location }
}
if (-not (Get-NetTCPConnection -LocalPort 3000 -State Listen -ErrorAction SilentlyContinue)) {
    $frontendProcess = Start-Process -FilePath $node -ArgumentList @('node_modules/next/dist/bin/next', 'dev', '-p', '3000', '-H', '127.0.0.1') -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runtimeRoot 'frontend.stdout.log') -RedirectStandardError (Join-Path $runtimeRoot 'frontend.stderr.log')
    Set-Content -LiteralPath (Join-Path $runtimeRoot 'frontend.pid') -Value $frontendProcess.Id
}
Wait-ForHttp 'http://localhost:3000' 180
Write-Host "Database-backed API is running with $(@($products.content).Count) products."
Write-Host 'Storefront: http://localhost:3000'
Write-Host "API documentation: $backendBaseUrl/swagger-ui.html"
Write-Host 'External AI, email, Google login, payments and shipping still require configuration.'
Start-Process 'http://localhost:3000'
