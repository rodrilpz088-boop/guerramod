#Requires -Version 5.1
<#
.SYNOPSIS
    Guardián de Seguridad para Windows - menú principal.
.DESCRIPTION
    Ejecuta Iniciar.bat (pide permisos de administrador) o, desde PowerShell como administrador:
        powershell -ExecutionPolicy Bypass -File .\Guardian.ps1
#>
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$modulos = Join-Path $PSScriptRoot 'modulos'
Get-ChildItem -LiteralPath $PSScriptRoot -Recurse -File -ErrorAction SilentlyContinue | Unblock-File -ErrorAction SilentlyContinue
Import-Module (Join-Path $modulos 'Comun.psm1') -Force -DisableNameChecking

try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch { }
$Host.UI.RawUI.WindowTitle = 'Guardián de Seguridad'

if (-not (Test-EsAdministrador)) {
    Write-Host ''
    Write-Host '  Guardián necesita permisos de administrador.' -ForegroundColor Yellow
    Write-Host '  Cierra esta ventana y ejecuta Iniciar.bat (aceptando el aviso de Windows).' -ForegroundColor Yellow
    Write-Host ''
    Read-Host 'Pulsa Intro para salir' | Out-Null
    return
}

function Invoke-Modulo {
    param([string]$Script, [hashtable]$Parametros = @{})
    try { & (Join-Path $modulos $Script) @Parametros | Out-Null }
    catch { Write-Estado -Tipo Riesgo -Texto "Error: $($_.Exception.Message)" }
    Write-Host ''
    Read-Host 'Pulsa Intro para volver al menú' | Out-Null
}

function Show-Encabezado {
    Clear-Host
    $cfg = Get-GuardianConfig
    $instalado = [bool](Get-ScheduledTask -TaskPath '\GuardianSeguridad\' -ErrorAction SilentlyContinue)
    $ultimo = Get-ChildItem -LiteralPath (Join-Path (Get-GuardianDatos) 'informes') -Filter 'auditoria_*.json' -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | Select-Object -First 1
    $puntos = 'sin auditar'
    if ($ultimo) {
        try { $j = Get-Content -LiteralPath $ultimo.FullName -Raw -Encoding UTF8 | ConvertFrom-Json; $puntos = "$($j.Puntuacion)/100 ($($j.Nota)) el $($ultimo.LastWriteTime.ToString('dd/MM HH:mm'))" } catch { }
    }
    Write-Host ''
    Write-Host '   ╔══════════════════════════════════════════════════════╗' -ForegroundColor Cyan
    Write-Host '   ║          GUARDIÁN DE SEGURIDAD PARA WINDOWS          ║' -ForegroundColor Cyan
    Write-Host '   ╚══════════════════════════════════════════════════════╝' -ForegroundColor Cyan
    Write-Host "     Equipo: $env:COMPUTERNAME    Nivel configurado: $($cfg.Nivel)"
    Write-Host "     Última auditoría: $puntos"
    Write-Host -NoNewline '     Protección permanente: '
    if ($instalado) { Write-Host 'INSTALADA' -ForegroundColor Green } else { Write-Host 'no instalada' -ForegroundColor Yellow }
    Write-Host ''
}

do {
    Show-Encabezado
    Write-Host '   1. Auditoría de seguridad (informe con puntuación)'
    Write-Host '   2. Endurecer el sistema (muestra el plan antes de cambiar nada)'
    Write-Host '   3. Buscar malware, procesos y persistencia sospechosos'
    Write-Host '   4. Monitor en tiempo real (en esta ventana)'
    Write-Host '   5. Instalar protección permanente (monitor + auditoría semanal)'
    Write-Host '   6. Actualizar firmas del antivirus y aplicaciones (winget)'
    Write-Host '   7. Deshacer el endurecimiento (restaurar respaldo)'
    Write-Host '   8. Desinstalar protección permanente'
    Write-Host '   9. Abrir carpeta de informes y alertas'
    Write-Host '   G. Abrir la interfaz gráfica'
    Write-Host '   0. Salir'
    Write-Host ''
    $op = Read-Host '   Elige una opción'

    switch ($op) {
        '1' { Invoke-Modulo 'Auditoria.ps1' }
        '2' {
            Write-Host ''
            Write-Host '   Niveles:  1) Básico   - sin efectos secundarios'
            Write-Host '             2) Recomendado - equilibrio para casa y oficina (por defecto)'
            Write-Host '             3) Estricto - máxima protección, puede afectar a programas antiguos'
            $n = Read-Host '   Nivel [2]'
            $nivel = switch ($n) { '1' { 'Basico' } '3' { 'Estricto' } default { 'Recomendado' } }
            Invoke-Modulo 'Endurecimiento.ps1' @{ Nivel = $nivel }
        }
        '3' {
            Write-Host ''
            Write-Host '   Examen antivirus:  1) Rápido   2) Completo   3) Sin conexión (reinicia)   4) Ninguno'
            $n = Read-Host '   Opción [1]'
            $tipo = switch ($n) { '2' { 'Completo' } '3' { 'SinConexion' } '4' { 'Ninguno' } default { 'Rapido' } }
            Invoke-Modulo 'Analisis.ps1' @{ Escaneo = $tipo }
        }
        '4' {
            $m = Join-Path $modulos 'Monitor.ps1'
            Start-Process -FilePath (Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe') `
                -ArgumentList @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-NoExit', '-File', "`"$m`"")
            Write-Estado -Tipo OK -Texto 'Monitor abierto en una ventana nueva (ciérrala o pulsa Ctrl+C para detenerlo).'
            Start-Sleep -Seconds 2
        }
        '5' { Invoke-Modulo 'Tareas.ps1' @{ Instalar = $true } }
        '6' {
            Write-Estado -Tipo Titulo -Texto 'Actualizaciones'
            try { Update-MpSignature -ErrorAction Stop; Write-Estado -Tipo OK -Texto 'Firmas de Defender actualizadas.' }
            catch { Write-Estado -Tipo Aviso -Texto "Defender: $($_.Exception.Message)" }
            $wg = Get-Command winget.exe -ErrorAction SilentlyContinue
            if ($wg) {
                Write-Estado 'Buscando actualizaciones de aplicaciones con winget...'
                & $wg.Source upgrade --include-unknown
                $r = Read-Host '¿Instalar todas las actualizaciones? (S/N)'
                if ($r -match '^\s*[sS]') { & $wg.Source upgrade --all --include-unknown --accept-package-agreements --accept-source-agreements }
            } else { Write-Estado -Tipo Aviso -Texto 'winget no está disponible. Instala "Instalador de aplicación" desde Microsoft Store.' }
            Write-Estado 'Recuerda revisar también Windows Update (Configuración > Windows Update).'
            Write-Host ''; Read-Host 'Pulsa Intro para volver al menú' | Out-Null
        }
        '7' { Invoke-Modulo 'Endurecimiento.ps1' @{ Restaurar = $true } }
        '8' { Invoke-Modulo 'Tareas.ps1' @{ Desinstalar = $true } }
        '9' { Start-Process explorer.exe (Get-GuardianDatos) }
        { $_ -in @('g', 'G') } {
            Start-Process -FilePath (Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe') `
                -ArgumentList @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-STA', '-WindowStyle', 'Hidden', '-File', "`"$(Join-Path $PSScriptRoot 'GuardianGUI.ps1')`"")
        }
    }
} while ($op -ne '0')
