#requires -Version 5.1
param([string]$Project='cinema-showcase',[ValidateRange(1,65535)][int]$Port=8086,[ValidateRange(1,65535)][int]$MetricsPort=9096,[switch]$NoOpen,[switch]$NewSession)
$ErrorActionPreference='Stop'
$Root=$PSScriptRoot
if (-not (Test-Path -LiteralPath (Join-Path $Root 'compose.yaml'))) { throw '请在解压后的展示包中运行 start-demo.ps1。源码构建说明见README。' }
if ($Project -notmatch '^[a-z0-9][a-z0-9_-]+$') { throw 'Invalid local project name' }
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    foreach ($candidate in @((Join-Path $env:LOCALAPPDATA 'Programs/DockerDesktop/resources/bin'), 'C:\Program Files\Docker\Docker\resources\bin')) {
        if (Test-Path -LiteralPath (Join-Path $candidate 'docker.exe')) { $env:PATH=$candidate+';'+$env:PATH;break }
    }
}
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { throw '请先安装并启动Docker Desktop（Linux容器模式）。' }
$dockerOs=& docker info --format '{{.OSType}}'
if ($LASTEXITCODE -ne 0) { throw 'Docker Desktop尚未就绪。请启动后重试。' }
if ($dockerOs.Trim() -ne 'linux') { throw '请将Docker Desktop切换为Linux容器模式。' }
$Local=Join-Path $Root '.local'
[IO.Directory]::CreateDirectory($Local) | Out-Null
$EnvFile=Join-Path $Root '.env'
$settings=@{}
if (Test-Path -LiteralPath $EnvFile) {
    foreach ($line in [IO.File]::ReadAllLines($EnvFile,[Text.Encoding]::UTF8)) {
        $split=$line.IndexOf('=');if ($split -gt 0 -and -not $line.StartsWith('#')) { $settings[$line.Substring(0,$split).Trim()]=$line.Substring($split+1) }
    }
}
function New-Secret {
    $rng=[Security.Cryptography.RandomNumberGenerator]::Create()
    try { $bytes=New-Object byte[] 24;$rng.GetBytes($bytes);return 'Aa1!'+[BitConverter]::ToString($bytes).Replace('-','').ToLowerInvariant() }
    finally { $rng.Dispose() }
}
foreach ($name in @('MYSQL_ROOT_PASSWORD','MYSQL_PASSWORD','RABBITMQ_PASSWORD','REDIS_PASSWORD','JWT_SECRET','CHECKER_PASSWORD','SCHEDULE_ORDER_BEARER_TOKEN','SCHEDULE_CHECKIN_BEARER_TOKEN','SCHEDULE_COORDINATOR_BEARER_TOKEN','ORDER_SERVICE_BEARER_TOKEN','ORDER_RECONCILE_BEARER_TOKEN','SENTINEL_PASSWORD','DEMO_ADMIN_PASSWORD','DEMO_BUYER_PASSWORD')) {
    if (-not $settings.ContainsKey($name) -or [string]::IsNullOrWhiteSpace($settings[$name])) { $settings[$name]=New-Secret }
}
foreach ($entry in @{CHECKER_USERNAME='checker01';SENTINEL_USERNAME='sentinel';NACOS_UI_PORT='8849';SENTINEL_PORT='8859';DEMO_ADMIN_USERNAME='admin_demo';DEMO_BUYER_USERNAME='buyer_demo'}.GetEnumerator()) {
    if (-not $settings.ContainsKey($entry.Key)) { $settings[$entry.Key]=$entry.Value }
}
if (-not $PSBoundParameters.ContainsKey('Port') -and $settings.ContainsKey('GATEWAY_PORT')) { $Port=[int]$settings['GATEWAY_PORT'] }
if (-not $PSBoundParameters.ContainsKey('MetricsPort') -and $settings.ContainsKey('PROMETHEUS_PORT')) { $MetricsPort=[int]$settings['PROMETHEUS_PORT'] }
if ($settings.ContainsKey('COMPOSE_PROJECT_NAME')) {
    if ($PSBoundParameters.ContainsKey('Project') -and $Project -ne $settings['COMPOSE_PROJECT_NAME']) { throw '此目录已属于另一个Compose项目。请使用独立解压目录，避免混用账号与数据库。' }
    $Project=$settings['COMPOSE_PROJECT_NAME']
}
if ($Project -notmatch '^[a-z0-9][a-z0-9_-]+$') { throw 'Invalid saved project name' }
$ports=@($Port,$MetricsPort,[int]$settings['NACOS_UI_PORT'],[int]$settings['SENTINEL_PORT'])
if (@($ports | Where-Object { $_ -lt 1 -or $_ -gt 65535 }).Count -gt 0 -or @($ports | Select-Object -Unique).Count -ne 4) { throw '网站、指标、Nacos和Sentinel端口必须在1至65535且互不重复。' }
$settings['GATEWAY_PORT']=[string]$Port;$settings['PROMETHEUS_PORT']=[string]$MetricsPort;$settings['COMPOSE_PROJECT_NAME']=$Project
[IO.File]::WriteAllLines($EnvFile,($settings.GetEnumerator() | Sort-Object Key | ForEach-Object { $_.Key+'='+$_.Value }),[Text.UTF8Encoding]::new($false))
$Compose=Join-Path $Root 'compose.yaml'
Push-Location -LiteralPath $Root
try {
    & docker compose --env-file $EnvFile -p $Project -f $Compose config --quiet
    if ($LASTEXITCODE -ne 0) { throw '展示配置校验失败' }
    & docker compose --env-file $EnvFile -p $Project -f $Compose up -d --build --wait --wait-timeout 420
    if ($LASTEXITCODE -ne 0) { throw '服务未全部启动，请查看 .local 和 docker compose logs。不要删除数据库卷。' }
    $Base='http://127.0.0.1:'+$Port
    function Api([string]$Path,[string]$Method='GET',$Data=$null,[string]$Token='') {
        $headers=@{'X-Trace-Id'=('showcase-'+[Guid]::NewGuid().ToString('N').Substring(0,16))}
        if ($Token) { $headers['Authorization']='Bearer '+$Token }
        $args=@{Uri=$Base+$Path;Method=$Method;Headers=$headers;TimeoutSec=30;UseBasicParsing=$true}
        if ($null -ne $Data) { $args['Body']=[Text.Encoding]::UTF8.GetBytes(($Data | ConvertTo-Json -Depth 12 -Compress));$args['ContentType']='application/json; charset=utf-8' }
        # Windows PowerShell 5.1 can decode charset-less JSON as a legacy code page.
        # Decode response bytes explicitly so Chinese titles match on repeat sessions.
        $response=Invoke-WebRequest @args
        $json=[Text.Encoding]::UTF8.GetString($response.RawContentStream.ToArray())
        $decoded=ConvertFrom-Json -InputObject $json
        foreach ($item in $decoded) { Write-Output $item }
    }
    foreach ($role in @('ADMIN','BUYER')) {
        $user=$settings['DEMO_'+$role+'_USERNAME'];$password=$settings['DEMO_'+$role+'_PASSWORD']
        if ($user -notmatch '^[A-Za-z0-9_]{3,32}$') { throw '展示账号名格式无效' }
        try { $null=Api '/api/auth/register' 'POST' @{username=$user;password=$password} }
        catch { if (-not $_.Exception.Response -or [int]$_.Exception.Response.StatusCode -ne 409) { throw } }
    }
    $adminName=$settings['DEMO_ADMIN_USERNAME']
    $sql="UPDATE cinema_user SET role_code='ADMIN' WHERE username='$adminName';"
    $sql | & docker compose --env-file $EnvFile -p $Project -f $Compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" exec mysql -ucinema cinema'
    if ($LASTEXITCODE -ne 0) { throw '本地管理员初始化失败' }
    $login=Api '/api/auth/login' 'POST' @{username=$adminName;password=$settings['DEMO_ADMIN_PASSWORD']}
    $token=$login.accessToken
    $StateFile=Join-Path $Local 'catalog-state.json'
    if ($NewSession -or -not (Test-Path -LiteralPath $StateFile)) {
        $catalog=[IO.File]::ReadAllText((Join-Path $Root 'catalog.json'),[Text.Encoding]::UTF8) | ConvertFrom-Json
        $created=New-Object System.Collections.Generic.List[object]
        $zone=[TimeZoneInfo]::FindSystemTimeZoneById('China Standard Time')
        $now=[TimeZoneInfo]::ConvertTimeFromUtc([DateTime]::UtcNow,$zone)
        $index=0
        $existingMovies=@(Api '/api/admin/movies' 'GET' $null $token)
        $sessionKey=$now.ToString('MMddHHmm')+'-'+[Guid]::NewGuid().ToString('N').Substring(0,4)
        foreach ($movie in $catalog) {
            $createdMovie=@($existingMovies | Where-Object { $_.title -eq $movie.title }) | Select-Object -First 1
            if ($createdMovie -and $createdMovie.status -ne 'ACTIVE') { $index++;continue }
            if (-not $createdMovie) { $createdMovie=Api '/api/admin/movies' 'POST' @{title=$movie.title;duration=$movie.duration;genre=$movie.genre;description=$movie.description;posterUrl=$movie.posterUrl} $token }
            $hall=Api '/api/admin/cinemas/1/halls' 'POST' @{name=('光影厅 '+($index+1)+' · '+$sessionKey);rowsCount=5;seatsPerRow=8} $token
            foreach ($offset in @(25,265,505)) {
                $start=$now.AddMinutes($offset+($index%3)*3).ToString('yyyy-MM-ddTHH:mm:ss')
                $show=Api '/api/admin/showtimes' 'POST' @{movieId=$createdMovie.id;hallId=$hall.id;startTime=$start;price=(39+($index%4)*5)} $token
                $op='seed-'+[Guid]::NewGuid().ToString('N')
                $show=Api ('/api/admin/showtimes/'+$show.id+'/initialize') 'POST' @{operationId=$op+'-init';version=$show.version} $token
                $show=Api ('/api/admin/showtimes/'+$show.id+'/open') 'POST' @{operationId=$op+'-open';version=$show.version} $token
                $created.Add(@{movie=$movie.title;showtimeId=$show.id;hallId=$hall.id;startTime=$show.startTime})
            }
            $index++
        }
        [IO.File]::WriteAllText((Join-Path $Local ('session-'+$sessionKey+'.json')),($created | ConvertTo-Json -Depth 8),[Text.UTF8Encoding]::new($false))
        [IO.File]::WriteAllText($StateFile,($created | ConvertTo-Json -Depth 8),[Text.UTF8Encoding]::new($false))
        Write-Host ('本期目录 '+$catalog.Count+' 部真实海报影片，新增 '+$created.Count+' 个课程演示场次。')
    }
    $Accounts=Join-Path $Local '试用账号.txt'
    $accountText=@"
智慧影院本机试用账号（首次启动随机生成，请勿上传或公开）
网站：$Base
管理员：$($settings['DEMO_ADMIN_USERNAME'])
管理员密码：$($settings['DEMO_ADMIN_PASSWORD'])
购票账号：$($settings['DEMO_BUYER_USERNAME'])
购票密码：$($settings['DEMO_BUYER_PASSWORD'])
检票账号：$($settings['CHECKER_USERNAME'])
检票密码：$($settings['CHECKER_PASSWORD'])
Sentinel：http://127.0.0.1:$($settings['SENTINEL_PORT'])
Sentinel账号：$($settings['SENTINEL_USERNAME'])
Sentinel密码：$($settings['SENTINEL_PASSWORD'])
Nacos：http://127.0.0.1:$($settings['NACOS_UI_PORT'])/nacos
Prometheus：http://127.0.0.1:$MetricsPort/targets
所有支付、退款和排期均为本地课程展示，不产生真实扣款。
"@
    [IO.File]::WriteAllText($Accounts,$accountText,[Text.UTF8Encoding]::new($false))
    & docker compose --env-file $EnvFile -p $Project -f $Compose ps
    Write-Host "网站已启动：$Base"
    Write-Host "随机账号保存在：$Accounts"
    Write-Host '停止时运行 stop-demo.bat；再次启动会保留数据库。请勿执行 down -v。'
    if (-not $NoOpen) { Start-Process $Base }
} finally { Pop-Location }
