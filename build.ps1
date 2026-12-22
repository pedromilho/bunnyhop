param(
    [string]$GameDir = $env:HYTALE_GAME_DIR,
    [switch]$Test
)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if (!$GameDir) {
        $GameDir = Join-Path $env:APPDATA 'Hytale\install\release\package\game\latest'
        if (!(Test-Path $GameDir)) {
            $GameDir = 'D:\Games\Hytale\install\release\package\game\latest'
        }
    }
    $server = Join-Path $GameDir 'Server\HytaleServer.jar'
    if (!(Test-Path -LiteralPath $server)) { throw "Server JAR missing at $server. Set HYTALE_GAME_DIR or pass -GameDir." }
    $classes = "build\classes-$([guid]::NewGuid())"
    New-Item -ItemType Directory -Path $classes -Force | Out-Null
    New-Item -ItemType Directory -Path dist -Force | Out-Null
    $sources = @((Get-ChildItem -LiteralPath src -Filter '*.java' -Recurse).FullName)
    javac -encoding UTF-8 --release 25 -cp $server -d $classes @sources
    if ($LASTEXITCODE) { throw 'Plugin compilation failed' }
    if ($Test) {
        $tests = @((Get-ChildItem -LiteralPath tests -Filter '*.java' -Recurse).FullName)
        javac -encoding UTF-8 --release 25 -cp "$server;$classes" -d build\tests @tests
        if ($LASTEXITCODE) { throw 'Test compilation failed' }
        java -ea -cp "$server;$classes;build\tests" br.pedro.bhop.Check
        if ($LASTEXITCODE) { throw 'Tests failed' }
    }
    $version = (Get-Content -LiteralPath resources\manifest.json -Raw | ConvertFrom-Json).Version
    $output = "dist\BunnyHop-$version.jar"
    jar --create --file $output -C $classes . -C resources .
    if ($LASTEXITCODE) { throw 'JAR packaging failed' }
    Get-Item -LiteralPath $output | Select-Object FullName,Length
} finally {
    Pop-Location
}
