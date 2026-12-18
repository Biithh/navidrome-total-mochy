# Prueba el módulo contra TU servidor Navidrome, sin cambiar nada en él (ni favoritos, ni playlists,
# ni reproducciones). La contraseña la escribes tú aquí, no se guarda en ningún archivo y no se muestra.
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot"

$url  = Read-Host "URL del servidor (ej. https://music.example.com)"
$user = Read-Host "Usuario"
$sec  = Read-Host "Contraseña" -AsSecureString
$pass = [System.Net.NetworkCredential]::new("", $sec).Password

try {
    $env:NAVIDROME_URL = $url
    $env:NAVIDROME_USER = $user
    $env:NAVIDROME_PASS = $pass
    .\gradlew.bat :module:liveCheck --console=plain -q
} finally {
    Remove-Item Env:NAVIDROME_URL, Env:NAVIDROME_USER, Env:NAVIDROME_PASS -ErrorAction SilentlyContinue
    $pass = $null
}
