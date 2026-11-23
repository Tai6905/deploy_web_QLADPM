<# Read-only Azure DevOps export. PAT stays in memory and is not saved. #>
[CmdletBinding()]
param([string]$OutputPath = (Join-Path $PSScriptRoot '..\.azure-devops.local\sprint-4.json'))
$ErrorActionPreference = 'Stop'
$baseUri = 'https://dev.azure.com/khoadinhkaris2220658/qldapm-02-261'
$headers = $null
$secret = $null
$pat = $null
$oldProtocol = [Net.ServicePointManager]::SecurityProtocol
function Read-BoardApi {
    param([string]$Path, [string]$Query)
    $request = @{ Uri = "$baseUri/$Path"; Headers = $headers; Method = 'Get'; TimeoutSec = 45; MaximumRedirection = 0; ErrorAction = 'Stop' }
    if ($Query) {
        # WIQL POST executes a read-only query; no tasks are modified.
        $request.Method = 'Post'
        $request.ContentType = 'application/json; charset=utf-8'
        $request.Body = @{ query = $Query } | ConvertTo-Json -Compress
    }
    try { $result = Invoke-RestMethod @request } catch {
        $status = $null
        if ($_.Exception.Response) { $status = [int]$_.Exception.Response.StatusCode }
        throw "Azure DevOps request failed (HTTP $status). Check network, PAT expiration, project access and Work Items (Read) scope."
    }
    if ($result -is [string]) { throw 'Expected JSON; received text/sign-in page. Check PAT and access.' }
    return $result
}
try {
    [Net.ServicePointManager]::SecurityProtocol = $oldProtocol -bor [Net.SecurityProtocolType]::Tls12
    $secret = Read-Host 'Paste Azure DevOps PAT (input hidden)' -AsSecureString
    $pat = [Net.NetworkCredential]::new('', $secret).Password
    if ([string]::IsNullOrWhiteSpace($pat)) { throw 'PAT cannot be empty.' }
    $headers = @{ Authorization = 'Basic ' + [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes(':' + $pat.Trim())); Accept = 'application/json' }
    $pat = $null
    $query = "SELECT [System.Id] FROM WorkItems WHERE [System.TeamProject] = 'qldapm-02-261' AND [System.IterationPath] UNDER 'qldapm-02-261\sprint 4'"
    $all = Read-BoardApi '_apis/wit/wiql?api-version=7.1' "$query ORDER BY [System.Id]"
    $mine = Read-BoardApi '_apis/wit/wiql?api-version=7.1' "$query AND [System.AssignedTo] = @Me"
    if (-not $all.PSObject.Properties['workItems'] -or -not $mine.PSObject.Properties['workItems']) { throw 'Unexpected WIQL response.' }
    $ids = @($all.workItems | ForEach-Object { [int]$_.id })
    $mineIds = @($mine.workItems | ForEach-Object { [int]$_.id })
    $items = @()
    for ($offset = 0; $offset -lt $ids.Count; $offset += 200) {
        $last = [Math]::Min($offset + 199, $ids.Count - 1)
        $idList = $ids[$offset..$last] -join ','
        $batch = Read-BoardApi ("_apis/wit/workitems?ids=$idList&" + '$expand=relations&api-version=7.1')
        if (-not $batch.PSObject.Properties['value']) { throw 'Unexpected work item response.' }
        foreach ($item in $batch.value) {
            $items += [pscustomobject]@{
                id = $item.id
                assignedToCurrentUser = ($mineIds -contains [int]$item.id)
                fields = $item.fields
                relations = @($item.relations)
                url = "$baseUri/_workitems/edit/$($item.id)"
            }
        }
    }
    $output = [ordered]@{
        exportedAtUtc = [DateTime]::UtcNow.ToString('o')
        iterationPath = 'qldapm-02-261\sprint 4'
        scope = 'All project work items in this iteration; current-user assignments marked.'
        count = $items.Count
        myCount = $mineIds.Count
        items = @($items)
    }
    $destination = [IO.Path]::GetFullPath($OutputPath)
    $null = New-Item -ItemType Directory -Path ([IO.Path]::GetDirectoryName($destination)) -Force
    $output | ConvertTo-Json -Depth 30 | Set-Content -LiteralPath $destination -Encoding UTF8
    Write-Host "Connected. Exported $($items.Count) work items; $($mineIds.Count) assigned to your account."
    Write-Host "Saved: $destination"
} finally {
    $pat = $null
    if ($headers) { $headers.Clear() }
    if ($secret) { $secret.Dispose() }
    [Net.ServicePointManager]::SecurityProtocol = $oldProtocol
}
