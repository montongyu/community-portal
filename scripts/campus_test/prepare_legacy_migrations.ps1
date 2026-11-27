$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../..')).Path
$standard = Join-Path $repo 'src/main/resources/db/migration'
$legacy = Join-Path $repo '.verify/campus-legacy-migrations'
New-Item -ItemType Directory -Force -Path $legacy | Out-Null
Get-ChildItem -LiteralPath $standard -File -Filter '*.sql' | ForEach-Object {
    $migrationName = switch ($_.Name) {
        'V40__utility_reminder_batch_draft.sql' { 'V41__utility_reminder_batch_draft.sql' }
        'V41__mobile_repair_submissions.sql' { 'V40__mobile_repair_submissions.sql' }
        default { $_.Name }
    }
    Copy-Item -LiteralPath $_.FullName -Destination (Join-Path $legacy $migrationName) -Force
}
