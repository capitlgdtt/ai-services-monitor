param(
    [string]$IngestionUrl = 'http://localhost:8081',
    [string]$AnalyticsUrl = 'http://localhost:8083'
)
$ErrorActionPreference = 'Stop'
$now = [DateTimeOffset]::UtcNow
$before = @{ taskId = [guid]::NewGuid().ToString(); observedAt = $now.AddSeconds(-1).ToString('o'); snapshot = 'baseline' }
$after = @{ taskId = [guid]::NewGuid().ToString(); observedAt = $now.ToString('o'); snapshot = 'updated' }

foreach ($task in @($before, $before, $after)) {
    $accepted = Invoke-RestMethod -Method Post -Uri "$IngestionUrl/api/v1/fixture-tasks" -ContentType 'application/json' -Body ($task | ConvertTo-Json)
    if ($accepted.taskId -ne $task.taskId -or $accepted.source -ne 'fixture') {
        throw 'Unexpected task acknowledgement.'
    }
}

$deadline = [DateTimeOffset]::UtcNow.AddSeconds(25)
do {
    $history = Invoke-RestMethod -Uri "$AnalyticsUrl/api/v1/services/demo-ai/history?limit=200"
    $rows = @($history | Where-Object { $_.taskId -in @($before.taskId, $after.taskId) })
    if ($rows.Count -ge 2) { break }
    Start-Sleep -Milliseconds 500
} while ([DateTimeOffset]::UtcNow -lt $deadline)

if ($rows.Count -ne 2 -or $rows[0].taskId -ne $after.taskId -or $rows[1].taskId -ne $before.taskId) {
    throw 'Expected exactly two snapshots, latest first.'
}
if (@($rows | Where-Object { $_.source -ne 'fixture' }).Count -ne 0) {
    throw 'Fixture provenance was lost.'
}
foreach ($index in 0, 1) {
    $expectedPrice = @(200, 250)[$index]
    $expectedModels = @('text-large,text-small', 'text-legacy,text-small')[$index]
    $models = $rows[$index].models
    $small = $models | Where-Object { $_.model -eq 'text-small' }
    if (($models.model -join ',') -ne $expectedModels -or $small.currency -ne 'USD' -or $small.pricePerMillionTokens -ne $expectedPrice) {
        throw "Unexpected model composition or price in snapshot $index."
    }
}
Write-Output 'Smoke passed: Kafka tasks, PostgreSQL history, REST models and prices.'
