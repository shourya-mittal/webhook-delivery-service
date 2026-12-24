# Local PostgreSQL without Docker, on 127.0.0.1:5434.
#
#   . .\scripts\dev-db.ps1          # start it, and set up this terminal to run the app and tests
#   . .\scripts\dev-db.ps1 -Stop    # stop it (data is kept in .local\pgdata)
#
# It needs PostgreSQL's programs: set PG_BIN to their folder, or keep the
# TypeScript project (webhook-platform) next to this one.
param([switch]$Stop)

$root = Split-Path $PSScriptRoot -Parent
$bin = $env:PG_BIN
if (-not $bin) { $bin = Join-Path (Split-Path $root -Parent) 'webhook-platform\.tools\Library\bin' }
if (-not (Test-Path "$bin\pg_ctl.exe")) { throw "PostgreSQL not found in '$bin'. Set PG_BIN." }

$local = Join-Path $root '.local'
$data = Join-Path $local 'pgdata'

if ($Stop) {
  & "$bin\pg_ctl.exe" -D $data stop
  return
}

if (-not (Test-Path "$data\PG_VERSION")) {
  New-Item -ItemType Directory -Force $local | Out-Null
  # "trust" means no password. Acceptable only because it listens on this computer alone.
  & "$bin\initdb.exe" -D $data -U postgres -A trust -E UTF8 --locale=C | Out-Null
  if ($LASTEXITCODE -ne 0) { throw 'initdb failed' }
}

& "$bin\pg_ctl.exe" -D $data status | Out-Null
if ($LASTEXITCODE -ne 0) {
  $pgArgs = "-D `"$data`" -l `"$local\pg.log`" -o `"-p 5434 -h 127.0.0.1`" -w start"
  $p = Start-Process "$bin\pg_ctl.exe" $pgArgs -WindowStyle Hidden -PassThru
  $null = $p.Handle # keeps ExitCode readable
  $p.WaitForExit()
  if ($p.ExitCode -ne 0) { throw "PostgreSQL did not start. See $local\pg.log" }
}

foreach ($db in 'webhooks', 'webhooks_test') {
  $found = & "$bin\psql.exe" -h 127.0.0.1 -p 5434 -U postgres -tAc "SELECT 1 FROM pg_database WHERE datname = '$db'"
  if ($found -ne '1') { & "$bin\createdb.exe" -h 127.0.0.1 -p 5434 -U postgres $db }
}

$env:TEST_DB = 'local'
if (-not $env:API_KEY) { $env:API_KEY = 'local-dev-key' } # for this computer only
Write-Host 'PostgreSQL is running on 127.0.0.1:5434 (databases: webhooks, webhooks_test)'
