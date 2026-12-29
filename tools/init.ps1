$ErrorActionPreference='Stop'
Set-Location (Join-Path $PSScriptRoot '..')
mysql --default-character-set=utf8mb4 -u root -p -e "source db/init.sql"
if ($LASTEXITCODE -ne 0) {throw 'SQL failed'}
