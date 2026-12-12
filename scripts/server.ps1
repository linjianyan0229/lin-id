param([switch]$Bootstrap)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $projectRoot '.env'
if (Test-Path -LiteralPath $envFile) {
  foreach ($line in Get-Content -LiteralPath $envFile) {
    if ($line -match '^([A-Z][A-Z0-9_]*)=(.*)$') { [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process') }
  }
}
Push-Location (Join-Path $projectRoot 'server')
try {
 if ($Bootstrap) { & ./mvnw.ps1 spring-boot:run '-Dspring-boot.run.profiles=bootstrap' }
 else { & ./mvnw.ps1 spring-boot:run }
} finally { Pop-Location }
