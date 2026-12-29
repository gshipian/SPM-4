$ErrorActionPreference='Stop'
Set-Location (Join-Path $PSScriptRoot '..')
.\mvnw.cmd -B clean verify
if ($LASTEXITCODE -ne 0) {throw 'Build failed'}
if (!(Test-Path 'target/spm4.war')) {throw 'WAR missing'}
