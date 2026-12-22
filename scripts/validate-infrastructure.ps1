# IronByte Engineering Platform — Local Infrastructure Validation Script
# Usage: .\scripts\validate-infrastructure.ps1

$ErrorActionPreference = "Stop"

Write-Host "==============================================" -ForegroundColor Cyan
Write-Host " IronByte Local Infrastructure Validation" -ForegroundColor Cyan
Write-Host "==============================================" -ForegroundColor Cyan

$composeArgs = @(
    "compose",
    "--env-file", ".env.infrastructure",
    "-f", "infrastructure/docker-compose.yml"
)

# 1. Check Docker
Write-Host "`n[1/6] Checking Docker..." -ForegroundColor Yellow
docker --version
docker compose version

# 2. Check containers
Write-Host "`n[2/6] Checking container status..." -ForegroundColor Yellow
& docker @composeArgs ps

# 3. Check PostgreSQL databases
Write-Host "`n[3/6] Checking PostgreSQL databases..." -ForegroundColor Yellow
$pgUser = (Select-String -Path .env.infrastructure -Pattern "^POSTGRES_USER=").Line -replace "^POSTGRES_USER=", ""
$pgPassword = (Select-String -Path .env.infrastructure -Pattern "^POSTGRES_PASSWORD=").Line -replace "^POSTGRES_PASSWORD=", ""

if (-not $pgUser -or -not $pgPassword) {
    Write-Host "ERROR: POSTGRES_USER or POSTGRES_PASSWORD missing in .env.infrastructure" -ForegroundColor Red
    exit 1
}

$dbs = docker exec -e PGPASSWORD="$pgPassword" ironbyte-postgres psql -U "$pgUser" -d postgres -t -A -c "SELECT datname FROM pg_database WHERE datname LIKE '%_db' ORDER BY datname;"
Write-Host "Databases found:" -ForegroundColor Green
$dbs | ForEach-Object { Write-Host "  - $_" }

$expectedDbs = @("analytics_db", "auth_db", "blog_db", "contact_db", "media_db", "portfolio_db")
foreach ($db in $expectedDbs) {
    if ($dbs -notcontains $db) {
        Write-Host "ERROR: Missing database $db" -ForegroundColor Red
        exit 1
    }
}
Write-Host "All 6 databases present." -ForegroundColor Green

# 4. Check Redis
Write-Host "`n[4/6] Checking Redis..." -ForegroundColor Yellow
$redisPassword = (Select-String -Path .env.infrastructure -Pattern "^REDIS_PASSWORD=").Line -replace "^REDIS_PASSWORD=", ""
$redisPing = docker exec ironbyte-redis redis-cli --no-auth-warning -a "$redisPassword" ping
if ($redisPing.Trim() -ne "PONG") {
    Write-Host "ERROR: Redis did not respond PONG" -ForegroundColor Red
    exit 1
}
Write-Host "Redis responded PONG." -ForegroundColor Green

# 5. Check MinIO/SILO health
Write-Host "`n[5/6] Checking MinIO/SILO..." -ForegroundColor Yellow
$minioHealth = docker exec ironbyte-minio /usr/bin/silo healthcheck ready
if ($LASTEXITCODE -ne 0) {
    Write-Host "ERROR: MinIO/SILO not ready" -ForegroundColor Red
    exit 1
}
Write-Host "MinIO/SILO is ready." -ForegroundColor Green

# 6. Check Kafka
Write-Host "`n[6/6] Checking Kafka..." -ForegroundColor Yellow
$kafkaStatus = docker exec ironbyte-kafka /opt/kafka/bin/kafka-broker-api-versions.sh --bootstrap-server localhost:9092 2>&1
if ($LASTEXITCODE -ne 0) {
    Write-Host "ERROR: Kafka not responding" -ForegroundColor Red
    exit 1
}
Write-Host "Kafka is responding." -ForegroundColor Green

Write-Host "`n==============================================" -ForegroundColor Cyan
Write-Host " ALL CHECKS PASSED ✅" -ForegroundColor Green
Write-Host "==============================================" -ForegroundColor Cyan