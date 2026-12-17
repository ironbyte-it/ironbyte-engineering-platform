<#
.SYNOPSIS
    One-click Docker Container Manager for Engineering Portfolio Platform.
.EXAMPLE
    .\scripts\docker-manager.ps1 -Action up -Target all
    .\scripts\docker-manager.ps1 -Action up -Target auth
    .\scripts\docker-manager.ps1 -Action up -Target frontend
    .\scripts\docker-manager.ps1 -Action logs -Target auth-service
    .\scripts\docker-manager.ps1   # Interactive 1-click menu
#>
param(
    [ValidateSet("menu", "up", "down", "stop", "restart", "rebuild", "status", "logs", "clean")]
    [string]$Action = "menu",

    [string]$Target = "all"
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $PSScriptRoot
Set-Location $RepoRoot

function Assert-DockerRunning {
    $null = docker info 2>&1
    if ($LASTEXITCODE -ne 0) {
        Write-Host "[ERROR] Docker daemon is not running. Start Docker Desktop first." -ForegroundColor Red
        exit 1
    }
}

function Get-ProfileArgs([string]$Name) {
    switch ($Name.ToLower()) {
        "all"          { return @("--profile", "all") }
        "infra"        { return @("--profile", "infra") }
        "backend"      { return @("--profile", "backend") }
        "auth"         { return @("--profile", "auth") }
        "auth-service" { return @("--profile", "auth") }
        "frontend"     { return @("--profile", "frontend") }
        "tools"        { return @("--profile", "all", "--profile", "tools") }
        default        { return @("--profile", "all", "--profile", "tools") }
    }
}

function Invoke-ComposeUp([string]$Name, [switch]$Rebuild) {
    $profileArgs = Get-ProfileArgs $Name
    $cmdArgs = @("compose") + $profileArgs + @("up", "-d")
    if ($Rebuild) {
        $cmdArgs += "--build"
    }
    Write-Host ">> Running: docker $($cmdArgs -join ' ')" -ForegroundColor Cyan
    & docker @cmdArgs
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    Write-Host "`n[OK] Started '$Name'. Current container status:" -ForegroundColor Green
    & docker compose @profileArgs ps
}

function Invoke-ComposeSingleRebuild([string]$ServiceName) {
    $profileArgs = Get-ProfileArgs $ServiceName
    Write-Host ">> Rebuilding single service '$ServiceName' (without restarting unrelated containers)..." -ForegroundColor Cyan
    & docker compose @profileArgs up -d --no-deps --build $ServiceName
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & docker compose @profileArgs ps $ServiceName
}

function Invoke-ComposeStop([string]$Name) {
    if ($Name -eq "all") {
        Write-Host ">> Stopping all containers (volumes preserved)..." -ForegroundColor Yellow
        & docker compose --profile all --profile tools down
    } else {
        $serviceMap = @{
            "auth" = "auth-service"
        }
        $svc = if ($serviceMap.ContainsKey($Name)) { $serviceMap[$Name] } else { $Name }
        Write-Host ">> Stopping single service '$svc'..." -ForegroundColor Yellow
        & docker compose --profile all --profile tools stop $svc
    }
}

function Invoke-ComposeStatus {
    Write-Host "`n=== Engineering Portfolio Containers ===" -ForegroundColor Cyan
    & docker compose --profile all --profile tools ps -a
}

function Invoke-ComposeLogs([string]$Name) {
    if ($Name -eq "all") {
        & docker compose --profile all --profile tools logs -f --tail=100
    } else {
        $svc = if ($Name -eq "auth") { "auth-service" } else { $Name }
        & docker compose --profile all --profile tools logs -f --tail=100 $svc
    }
}

function Invoke-ComposeClean {
    Write-Host "[WARNING] This will stop all containers AND delete Postgres/Redis/Kafka/MinIO volumes!" -ForegroundColor Red
    $confirm = Read-Host "Type 'YES' to confirm"
    if ($confirm -eq "YES") {
        & docker compose --profile all --profile tools down -v --remove-orphans
        Write-Host "[OK] Containers and volumes removed." -ForegroundColor Green
    } else {
        Write-Host "Cancelled." -ForegroundColor Yellow
    }
}

function Show-InteractiveMenu {
    while ($true) {
        Write-Host ""
        Write-Host "=====================================================" -ForegroundColor Cyan
        Write-Host "   Engineering Portfolio - Docker Container Manager  " -ForegroundColor Cyan
        Write-Host "=====================================================" -ForegroundColor Cyan
        Write-Host "  [1] Run ALL (Frontend + Auth + Infra) [1-Click]    "
        Write-Host "  [2] Run ALL + Dev UIs (Adminer :8088, Kafka UI :8089)"
        Write-Host "  [3] Run SINGLE: Auth Service (+ Postgres + Redis)    "
        Write-Host "  [4] Run SINGLE: Frontend Angular SSR (:4000)         "
        Write-Host "  [5] Run ONLY Infrastructure (DB, Redis, Kafka, MinIO)"
        Write-Host "  [6] Rebuild single service (auth-service / frontend) "
        Write-Host "  [7] Status & Health of all containers                "
        Write-Host "  [8] Tail Logs (all or single service)                "
        Write-Host "  [9] Stop single service or Stop ALL                  "
        Write-Host "  [C] Clean all containers + volumes (RESET DB)        "
        Write-Host "  [0] Exit                                             "
        Write-Host "=====================================================" -ForegroundColor Cyan

        $choice = Read-Host "Select an option"
        switch ($choice.ToUpper()) {
            "1" { Invoke-ComposeUp "all" -Rebuild }
            "2" { Invoke-ComposeUp "tools" -Rebuild }
            "3" { Invoke-ComposeUp "auth" -Rebuild }
            "4" { Invoke-ComposeUp "frontend" -Rebuild }
            "5" { Invoke-ComposeUp "infra" }
            "6" {
                $svc = Read-Host "Service name (auth-service | frontend)"
                if ($svc) { Invoke-ComposeSingleRebuild $svc }
            }
            "7" { Invoke-ComposeStatus }
            "8" {
                $svc = Read-Host "Service name (or 'all')"
                if (-not $svc) { $svc = "all" }
                Invoke-ComposeLogs $svc
            }
            "9" {
                $svc = Read-Host "Service to stop (auth-service | frontend | postgres | all)"
                if (-not $svc) { $svc = "all" }
                Invoke-ComposeStop $svc
            }
            "C" { Invoke-ComposeClean }
            "0" { return }
            default { Write-Host "Invalid option." -ForegroundColor Yellow }
        }
    }
}

Assert-DockerRunning

switch ($Action) {
    "menu"    { Show-InteractiveMenu }
    "up"      { Invoke-ComposeUp $Target -Rebuild }
    "down"    { Invoke-ComposeStop "all" }
    "stop"    { Invoke-ComposeStop $Target }
    "restart" {
        Invoke-ComposeStop $Target
        Invoke-ComposeUp $Target
    }
    "rebuild" {
        if ($Target -eq "all") {
            Invoke-ComposeUp "all" -Rebuild
        } else {
            $svc = if ($Target -eq "auth") { "auth-service" } else { $Target }
            Invoke-ComposeSingleRebuild $svc
        }
    }
    "status"  { Invoke-ComposeStatus }
    "logs"    { Invoke-ComposeLogs $Target }
    "clean"   { Invoke-ComposeClean }
}
