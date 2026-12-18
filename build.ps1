# Recompila el módulo (pruebas incluidas) y deja el .mochypck en dist\.
#
#   .\build.ps1                                  versión para publicar: sin servidor dentro; cada persona
#                                                aprueba el suyo en Mochy (solo servidores públicos con HTTPS)
#   .\build.ps1 -Dominio navidrome.ejemplo.com   versión para un servidor concreto (también de casa o Tailscale)
#   .\build.ps1 -Dominio a.com,b.com             varios servidores (hasta 64)
#   .\build.ps1 -Preguntar                       te pregunta el dominio
param(
    [string[]]$Dominio = @(),
    [switch]$Preguntar
)
$ErrorActionPreference = "Stop"
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot"
Set-Location $PSScriptRoot

if ($Preguntar) {
    $respuesta = Read-Host "Dominio del servidor Navidrome (vacío = versión para publicar)"
    $Dominio = @($respuesta)
}
$hosts = ($Dominio -join ",").Trim()

.\gradlew.bat :module:test :app:mochyPack "-PnavidromeDomains=$hosts" --console=plain
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$nombre = if ($hosts) { "navidrome-total-" + (@($hosts -split "[,; ]" | Where-Object { $_ })[0] -replace '^https?://', '' -replace '[/:].*$', '').ToLower() + ".mochypck" } else { "navidrome-total.mochypck" }
Write-Host ""
Write-Host "Listo: $PSScriptRoot\dist\$nombre"
