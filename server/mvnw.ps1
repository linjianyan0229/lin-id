$ErrorActionPreference = 'Stop'
$version = '3.9.12'
$base = Join-Path $PSScriptRoot '.mvn'
$maven = Join-Path $base "apache-maven-$version/bin/mvn.cmd"
if (!(Test-Path -LiteralPath $maven)) {
  New-Item -ItemType Directory -Path $base -Force | Out-Null
  $url = "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/$version/apache-maven-$version-bin.zip"
  $archive = Join-Path $base 'maven.zip'
  Invoke-WebRequest $url -OutFile $archive
  $expected = (Invoke-RestMethod "$url.sha512").Trim()
  if ((Get-FileHash -LiteralPath $archive -Algorithm SHA512).Hash -ne $expected) { throw 'Maven checksum mismatch' }
  Expand-Archive -LiteralPath $archive -DestinationPath $base -Force
}
& $maven -f (Join-Path $PSScriptRoot 'pom.xml') @args
exit $LASTEXITCODE
