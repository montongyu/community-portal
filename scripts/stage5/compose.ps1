param(
  [Parameter(Mandatory)][ValidateSet('Fresh','Upgrade')][string]$Environment,
  [Parameter(Mandatory)][ValidateSet('Baseline','Build','Restart','Inspect','Stop')][string]$Action
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$project = if ($Environment -eq 'Fresh') { 'community-portal-s5-fresh' } else { 'community-portal-s5-upgrade' }
$port = if ($Environment -eq 'Fresh') { 18080 } else { 18081 }
$previousPort = $env:APP_PORT
$previousPassword = $env:POSTGRES_PASSWORD
$env:APP_PORT = $port
$env:POSTGRES_PASSWORD = 'community-demo-local'

function Invoke-CheckedNative {
  param([string]$Program, [string[]]$Arguments)
  & $Program @Arguments
  if ($LASTEXITCODE) { throw "$Program returned $LASTEXITCODE" }
}

Push-Location -LiteralPath $root
try {
  $config = Join-Path $root 'compose.yaml'
  if ($Action -eq 'Baseline') {
    if ($Environment -ne 'Upgrade') { throw 'Baseline is only valid in the Upgrade project.' }
    if (Test-Path '.verify/stage5/baseline.json') {
      throw 'A baseline manifest already exists. Verify it or use a separately named evaluation project.'
    }
    $archiveDir = (New-Item -ItemType Directory -Path '.verify/stage5/build-v17' -Force).FullName
    $archive = Join-Path $archiveDir 'source.tar'
    Invoke-CheckedNative 'git' @('archive','--format=tar','-o',$archive,'8d1bbc1','--',
      'compose.yaml','Dockerfile','.dockerignore','.mvn','pom.xml','mvnw','src')
    Invoke-CheckedNative 'tar' @('-xf',$archive,'-C',$archiveDir)
    $config = Join-Path $archiveDir 'compose.yaml'
  }
  $composeArgs = @('compose','-p',$project,'-f',$config)
  Invoke-CheckedNative 'docker' ($composeArgs + @('config','-q'))
  switch ($Action) {
    'Baseline' { Invoke-CheckedNative 'docker' ($composeArgs + @('up','--build','-d','--wait')) }
    'Build' { Invoke-CheckedNative 'docker' ($composeArgs + @('up','--build','-d','--wait')) }
    'Restart' {
      Invoke-CheckedNative 'docker' ($composeArgs + @('down'))
      Invoke-CheckedNative 'docker' ($composeArgs + @('up','-d','--wait'))
    }
    'Stop' { Invoke-CheckedNative 'docker' ($composeArgs + @('down')) }
  }
  if ($Action -ne 'Stop') {
    Invoke-CheckedNative 'docker' ($composeArgs + @('ps'))
    Invoke-CheckedNative 'docker' ($composeArgs + @('exec','-T','db','psql','-v','ON_ERROR_STOP=1',
      '-U','community','-d','community','-At','-c',
      "SELECT version || ':' || success FROM flyway_schema_history ORDER BY installed_rank;"))
    Write-Output "http://127.0.0.1:$port/login"
  }
} finally {
  Pop-Location
  $env:APP_PORT = $previousPort
  $env:POSTGRES_PASSWORD = $previousPassword
}
