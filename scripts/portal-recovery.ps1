#Requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Backup','Restore','Verify')][string]$Action,
    [Parameter(Mandatory)][ValidatePattern('^[a-z0-9][a-z0-9_-]{1,47}$')][string]$Project,
    [string]$Manifest,
    [string]$Revision,
    [ValidateRange(1024,65535)][int]$Port = 18095,
    [switch]$Quiesce
)

$ErrorActionPreference = 'Stop'
$repository = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$privateRoot = Join-Path $repository '.verify/portal-recovery'
New-Item -ItemType Directory -Force -Path $privateRoot | Out-Null
$runtimeSettings = @(
    'APP_RECURRING_WINDOW_DAYS','APP_BILL_REMINDERS_OFFSETS','APP_BILL_REMINDERS_CRON',
    'APP_REPAIR_CHECK_FEE','APP_REPAIR_QUALITY_WINDOW_DAYS','APP_REPAIR_QUALITY_MINIMUM_SAMPLES',
    'APP_REPAIR_QUALITY_LOW_RATING_MAX','APP_REPAIR_QUALITY_EVENT_THRESHOLD',
    'APP_SERVICE_NOTICE_CRON','APP_SERVICE_NOTICE_MEAL_GRACE_MINUTES',
    'APP_SERVICE_NOTICE_PET_GRACE_MINUTES','APP_SERVICE_NOTICE_FOLLOW_UP_ENABLED'
)

function Invoke-Docker {
    $output = & docker @args
    if ($LASTEXITCODE -ne 0) { throw "Docker $($args[0]) 失败，退出码 $LASTEXITCODE。" }
    return $output
}

function Read-Container([string]$Id,[string]$Template) {
    return (Invoke-Docker inspect --format $Template $Id | Select-Object -First 1).Trim()
}

function Get-ServiceId([string]$Name) {
    $matches = @(Invoke-Docker ps -aq --filter "label=com.docker.compose.project=$Project" --filter "label=com.docker.compose.service=$Name" --filter 'label=com.docker.compose.oneoff=False')
    if ($matches.Count -ne 1) { throw "项目 $Project 应有且只有一个 $Name 容器。" }
    return $matches[0]
}

function Get-VolumeName([string]$Id,[string]$Destination) {
    $template = '{{range .Mounts}}{{if and (eq .Type "volume") (eq .Destination "'+$Destination+'")}}{{.Name}}{{end}}{{end}}'
    $name = Read-Container $Id $template
    if (!$name) { throw "未找到服务的 $Destination 命名卷。" }
    return $name
}

function Read-Setting([string]$Id,[string]$Key) {
    $template = '{{range .Config.Env}}{{if eq (index (split . "=") 0) "'+$Key+'"}}{{index (split . "=") 1}}{{end}}{{end}}'
    return Read-Container $Id $template
}

function Read-Database([string]$Id,[string]$Sql) {
    return (Invoke-Docker exec $Id psql -X -Atq -v ON_ERROR_STOP=1 -U community -d community -c $Sql) -join [Environment]::NewLine
}

function Measure-Tables([string]$Id) {
    return Read-Database $Id @'
SELECT jsonb_object_agg(tablename,
 (xpath('/row/count/text()',query_to_xml(format('SELECT count(*) AS count FROM %I.%I',schemaname,tablename),false,true,'')))[1]::text::bigint)
FROM pg_tables WHERE schemaname='public';
'@
}

function Get-Flyway([string]$Id) {
    return Read-Database $Id 'SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1'
}

function Write-AttachmentIndex([string]$App,[string]$Image,[string]$Directory,[string]$Filename) {
    Invoke-Docker run --rm --user 0 --entrypoint sh --volumes-from "$($App):ro" --mount "type=bind,source=$Directory,target=/recovery" $Image -ec "cd /app/uploads; find . -type f -print0 | LC_ALL=C sort -z | xargs -0 -r sha256sum -- > /recovery/$Filename" | Out-Null
}

function Get-Fingerprint([string]$File) {
    $item = Get-Item -LiteralPath $File
    return @{bytes=$item.Length; sha256=(Get-FileHash -LiteralPath $item.FullName).Hash.ToLowerInvariant()}
}

function Assert-Healthy([string]$Container) {
    if ((Read-Container $Container '{{.State.Health.Status}}') -ne 'healthy') { throw '应用或数据库未达到健康状态。' }
}

function Invoke-Compose([string]$Directory,[string[]]$NativeArguments) {
    return Invoke-Docker compose --env-file (Join-Path $Directory 'restore.env') -p $Project -f (Join-Path $repository 'compose.yaml') -f (Join-Path $Directory 'restore.yaml') @NativeArguments
}

function Assert-Distinct([object]$Data,[string]$DbVolume,[string]$UploadVolume) {
    if ($Project -eq $Data.project -or $DbVolume -eq $Data.databaseVolume -or $UploadVolume -eq $Data.uploadVolume) {
        throw '恢复项目及两个数据卷必须与备份来源独立。'
    }
}

Push-Location $repository
try {
    $payload = @('community.dump','uploads.tar','uploads.sha256','app.jar')
    if ($Action -eq 'Backup') {
        if (!$Revision) { $Revision = (& git rev-parse HEAD).Trim() }
        if ($Revision -notmatch '^[a-fA-F0-9]{7,40}$') { throw '请输入正在运行的应用 Git 提交编号。' }
        $Revision = (& git rev-parse --verify "$Revision^{commit}").Trim()
        if ($LASTEXITCODE -ne 0) { throw '找不到应用 Git 提交。' }
        $app = Get-ServiceId 'app'
        $db = Get-ServiceId 'db'
        Assert-Healthy $db
        $appImage = Read-Container $app '{{.Image}}'
        $dbImage = Read-Container $db '{{.Image}}'
        $zone = Read-Setting $app 'APP_ZONE'
        if (!$zone) { $zone = 'Asia/Singapore' }
        $settings = [ordered]@{}
        foreach ($key in $runtimeSettings) { $settings[$key] = Read-Setting $app $key }
        $wasRunning = (Read-Container $app '{{.State.Running}}') -eq 'true'
        if ($wasRunning -and !$Quiesce) { throw '源应用仍在运行。请安排停写窗口后显式使用 -Quiesce。' }
        $directory = Join-Path $privateRoot ("backup-$Project-" + (Get-Date -Format 'yyyyMMdd-HHmmssfff'))
        New-Item -ItemType Directory -Path $directory | Out-Null
        $dump = "/tmp/portal-backup-$([guid]::NewGuid().ToString('N')).dump"
        try {
            if ($wasRunning) { Invoke-Docker stop --time 30 $app | Out-Null }
            $clients = "SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND pid<>pg_backend_pid() AND backend_type='client backend'"
            if ((Read-Database $db $clients) -ne '0') { throw '发现其他数据库客户端，无法确认停写。' }
            $rows = Measure-Tables $db
            Write-AttachmentIndex $app $appImage $directory 'uploads.sha256'
            Invoke-Docker exec $db pg_dump -U community -d community --format=custom --no-owner --no-privileges --file=$dump | Out-Null
            Invoke-Docker cp "$($db):$dump" (Join-Path $directory 'community.dump') | Out-Null
            Invoke-Docker run --rm --user 0 --entrypoint sh --volumes-from "$($app):ro" --mount "type=bind,source=$directory,target=/recovery" $appImage -ec 'tar -cf /recovery/uploads.tar -C /app/uploads .; cp /app/app.jar /recovery/app.jar' | Out-Null
            Write-AttachmentIndex $app $appImage $directory 'uploads-after.sha256'
            if ($rows -ne (Measure-Tables $db) -or (Read-Database $db $clients) -ne '0' -or
                (Get-Fingerprint (Join-Path $directory 'uploads.sha256')).sha256 -ne (Get-Fingerprint (Join-Path $directory 'uploads-after.sha256')).sha256) {
                throw '停写期间检测到连接、表计数或附件指纹变化。本次备份未生成成功清单。'
            }
            $files = [ordered]@{}
            foreach ($name in $payload) { $files[$name] = Get-Fingerprint (Join-Path $directory $name) }
            $metadata = [ordered]@{
                format=1; project=$Project; timezone=$zone; capturedAt=[DateTimeOffset]::UtcNow.ToString('o'); revision=$Revision
                appImage=$appImage; databaseImage=$dbImage; databaseVersion=(Read-Database $db 'SHOW server_version')
                flyway=(Get-Flyway $db); databaseVolume=(Get-VolumeName $db '/var/lib/postgresql/data'); uploadVolume=(Get-VolumeName $app '/app/uploads')
                settings=$settings; files=$files; rows=($rows | ConvertFrom-Json)
                attachments=@(Get-Content -LiteralPath (Join-Path $directory 'uploads.sha256')).Count
            }
        } finally {
            try { Invoke-Docker exec $db rm -f -- $dump | Out-Null }
            finally { if ($wasRunning -and (Read-Container $app '{{.State.Running}}') -ne 'true') { Invoke-Docker start $app | Out-Null } }
        }
        $output = Join-Path $directory 'manifest.json'
        $metadata | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $output -Encoding utf8
        Write-Output "备份已完成：$output"
        return
    }

    if (!$Manifest) { throw '请指定 -Manifest。' }
    $manifestFile = (Resolve-Path -LiteralPath $Manifest).Path
    if (!$manifestFile.StartsWith($privateRoot + [IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)) {
        throw '清单须位于仓库忽略目录 .verify/portal-recovery 下。'
    }
    $source = Split-Path -Parent $manifestFile
    $data = Get-Content -Raw -LiteralPath $manifestFile | ConvertFrom-Json
    if ($data.format -ne 1 -or $data.timezone -notmatch '^[A-Za-z0-9_+/-]{1,60}$') { throw '不支持的备份清单。' }
    foreach ($name in $payload) {
        $wanted = $data.files.$name
        $actual = Get-Fingerprint (Join-Path $source $name)
        if (!$wanted -or $actual.bytes -ne $wanted.bytes -or $actual.sha256 -ne $wanted.sha256) { throw "备份文件校验失败：$name。" }
    }

    $target = Join-Path $privateRoot "restore-$Project"
    if ($Action -eq 'Restore') {
        $dbName = "$($Project)_postgres-data"
        $uploadName = "$($Project)_repair-uploads"
        Assert-Distinct $data $dbName $uploadName
        if ((Test-Path -LiteralPath $target) -or @(Invoke-Docker ps -aq --filter "label=com.docker.compose.project=$Project").Count -gt 0 -or
            @(Invoke-Docker network ls -q --filter "label=com.docker.compose.project=$Project").Count -gt 0 -or
            (@(Invoke-Docker volume ls -q) | Where-Object { $_ -eq $dbName -or $_ -eq $uploadName })) {
            throw '目标目录、项目、网络或卷已存在，请换用新的项目名。'
        }
        $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,$Port)
        try { $listener.Start() } catch { throw "端口 $Port 不可用。" } finally { $listener.Stop() }
        foreach ($image in @($data.appImage,$data.databaseImage)) {
            if ($image -notmatch '^sha256:[a-f0-9]{64}$') { throw '无效镜像标识。' }
            Invoke-Docker image inspect --format '{{.Id}}' $image | Out-Null
        }
        New-Item -ItemType Directory -Path $target | Out-Null
        Copy-Item -LiteralPath (Join-Path $source 'app.jar') -Destination (Join-Path $target 'app.jar')
        $appTag = "community-portal-recovery-app:$Project"
        $dbTag = "community-portal-recovery-db:$Project"
        Invoke-Docker image tag $data.appImage $appTag | Out-Null
        Invoke-Docker image tag $data.databaseImage $dbTag | Out-Null
        @("APP_PORT=$Port",('POSTGRES_PASSWORD='+[guid]::NewGuid().ToString('N'))) | Set-Content -LiteralPath (Join-Path $target 'restore.env') -Encoding ascii
        $jarPath = (Join-Path $target 'app.jar').Replace('\','/').Replace("'","''")
        $paused = @('APP_BILL_REMINDERS_CRON','APP_SERVICE_NOTICE_CRON','APP_SERVICE_NOTICE_FOLLOW_UP_ENABLED')
        $appSettings = foreach ($key in $runtimeSettings) {
            $value = $data.settings.$key
            if ($key -in $paused -or [string]::IsNullOrEmpty($value)) { continue }
            if ($value -match '[\r\n]') { throw "备份清单中的 $key 包含无效字符。" }
            "      $($key): '$($value.Replace("'","''"))'"
        }
        $runtimeYaml = $appSettings -join [Environment]::NewLine
        @"
services:
  db:
    image: $dbTag
  app:
    build: !reset null
    image: $appTag
    environment:
      APP_ZONE: '$($data.timezone)'
      APP_BILL_REMINDERS_CRON: '-'
      APP_SERVICE_NOTICE_CRON: '-'
      APP_SERVICE_NOTICE_FOLLOW_UP_ENABLED: 'false'
$runtimeYaml
    volumes:
      - type: bind
        source: '$jarPath'
        target: /app/app.jar
        read_only: true
"@ | Set-Content -LiteralPath (Join-Path $target 'restore.yaml') -Encoding utf8
        Invoke-Compose $target @('up','--wait','-d','--no-build','db') | Out-Null
        $db = Get-ServiceId 'db'
        if ((Read-Database $db "SELECT count(*) FROM pg_tables WHERE schemaname='public'") -ne '0') { throw '目标数据库已有业务表，停止恢复。' }
        $dump = '/tmp/portal-recovery.dump'
        Invoke-Docker cp (Join-Path $source 'community.dump') "$($db):$dump" | Out-Null
        Invoke-Docker exec $db pg_restore --exit-on-error --single-transaction --no-owner --no-privileges -U community -d community $dump | Out-Null
        Invoke-Docker exec $db rm -f -- $dump | Out-Null
        Invoke-Compose $target @('create','--no-build','app') | Out-Null
        $app = Get-ServiceId 'app'
        Assert-Distinct $data (Get-VolumeName $db '/var/lib/postgresql/data') (Get-VolumeName $app '/app/uploads')
        Invoke-Docker run --rm --user 0 --entrypoint sh --volumes-from $app --mount "type=bind,source=$source,target=/archive,readonly" $data.appImage -ec 'test -z "$(find /app/uploads -mindepth 1 -print -quit)"; tar -xf /archive/uploads.tar -C /app/uploads' | Out-Null
        Invoke-Compose $target @('up','-d','--no-build','--no-deps','--wait','--wait-timeout','150','app') | Out-Null
    }

    $app = Get-ServiceId 'app'
    $db = Get-ServiceId 'db'
    Assert-Distinct $data (Get-VolumeName $db '/var/lib/postgresql/data') (Get-VolumeName $app '/app/uploads')
    Assert-Healthy $app
    Assert-Healthy $db
    if ((Read-Container $app '{{.Image}}') -ne $data.appImage -or (Read-Container $db '{{.Image}}') -ne $data.databaseImage -or
        (Get-Flyway $db) -ne $data.flyway -or (Read-Database $db 'SHOW server_version') -ne $data.databaseVersion -or
        (Get-Fingerprint (Join-Path $target 'app.jar')).sha256 -ne $data.files.'app.jar'.sha256) {
        throw '恢复环境的镜像、应用包、数据库或迁移版本与清单不一致。'
    }
    $actual = Measure-Tables $db | ConvertFrom-Json -AsHashtable
    $expected = @($data.rows.PSObject.Properties)
    if ($actual.Count -ne $expected.Count) { throw '数据库表数量与清单不一致。' }
    foreach ($row in $expected) {
        if (!$actual.Contains($row.Name) -or $actual[$row.Name] -ne $row.Value) { throw "表 $($row.Name) 的记录数与清单不一致。" }
    }
    Write-AttachmentIndex $app $data.appImage $target 'restored-uploads.sha256'
    if ((Get-Fingerprint (Join-Path $target 'restored-uploads.sha256')).sha256 -ne $data.files.'uploads.sha256'.sha256) { throw '附件清单或内容指纹与清单不一致。' }
    $report = [ordered]@{project=$Project; source=$data.project; revision=$data.revision; flyway=$data.flyway;
        tables=$actual.Count; attachments=$data.attachments; rows=$actual; verifiedAt=[DateTimeOffset]::UtcNow.ToString('o')}
    $report | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $target 'verified.json') -Encoding utf8
    Write-Output "恢复已核验：$Project，$($report.tables) 张表，$($report.attachments) 个附件，Flyway V$($report.flyway)。"
    Invoke-Docker port $app '8080/tcp'
} finally { Pop-Location }
