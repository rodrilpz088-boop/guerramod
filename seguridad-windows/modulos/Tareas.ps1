#Requires -Version 5.1
<#
.SYNOPSIS
    Instala o desinstala la protección permanente de Guardián.
.DESCRIPTION
    -Instalar:
      * copia Guardián a "C:\Program Files\GuardianSeguridad" (solo los administradores pueden
        modificar esa carpeta; así nadie puede alterar los scripts que se ejecutan con privilegios),
      * crea la tarea "Monitor" (al iniciar sesión, con privilegios, en segundo plano),
      * crea la tarea "Auditoría semanal" (domingos, como SYSTEM, deja el informe en ProgramData).
    -Desinstalar: elimina las tareas y la copia instalada. Los informes y registros se conservan.
#>
[CmdletBinding()]
param(
    [switch]$Instalar,
    [switch]$Desinstalar,
    [switch]$SinConfirmar
)

$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'Comun.psm1') -Force -DisableNameChecking
Assert-Administrador

$origen = Get-GuardianRaiz
$destino = Join-Path $env:ProgramFiles 'GuardianSeguridad'
$carpetaTareas = '\GuardianSeguridad\'
$ps = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
$accesoDirecto = Join-Path $env:ProgramData 'Microsoft\Windows\Start Menu\Programs\Guardian de Seguridad.lnk'

function Get-UsuarioInteractivo {
    try {
        $u = (Get-CimInstance Win32_ComputerSystem -ErrorAction Stop).UserName
        if ($u) { return $u }
    } catch { }
    return "$env:USERDOMAIN\$env:USERNAME"
}

if ($Desinstalar) {
    Write-Estado -Tipo Titulo -Texto 'Desinstalar protección permanente'
    Get-ScheduledTask -TaskPath $carpetaTareas -ErrorAction SilentlyContinue | ForEach-Object {
        Stop-ScheduledTask -TaskPath $_.TaskPath -TaskName $_.TaskName -ErrorAction SilentlyContinue
        Unregister-ScheduledTask -TaskPath $_.TaskPath -TaskName $_.TaskName -Confirm:$false
        Write-Estado -Tipo OK -Texto "Tarea eliminada: $($_.TaskName)"
    }
    # Detener el monitor si sigue en marcha
    Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" -ErrorAction SilentlyContinue |
        Where-Object { $_.CommandLine -like '*GuardianSeguridad*Monitor.ps1*' -and $_.ProcessId -ne $PID } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
    if ((Test-Path -LiteralPath $destino) -and ($origen -ne $destino)) {
        Remove-Item -LiteralPath $destino -Recurse -Force
        Write-Estado -Tipo OK -Texto "Eliminada la copia instalada en $destino"
    } elseif ($origen -eq $destino) {
        Write-Estado -Tipo Aviso -Texto "Estás ejecutando Guardián desde $destino; borra esa carpeta a mano cuando cierres esta ventana."
    }
    if (Test-Path -LiteralPath $accesoDirecto) {
        Remove-Item -LiteralPath $accesoDirecto -Force
        Write-Estado -Tipo OK -Texto 'Acceso directo del menú Inicio eliminado.'
    }
    Write-Estado "Los informes y registros se conservan en $(Join-Path $env:ProgramData 'GuardianSeguridad')."
    return
}

if (-not $Instalar) { Write-Estado -Tipo Aviso -Texto 'Indica -Instalar o -Desinstalar.'; return }

Write-Estado -Tipo Titulo -Texto 'Instalar protección permanente'
$usuario = Get-UsuarioInteractivo
Write-Host "  Se instalará en: $destino"
Write-Host "  Monitor en tiempo real: al iniciar sesión $usuario (con privilegios, en segundo plano)"
Write-Host '  Auditoría automática: domingos a las 11:00 (o en cuanto se encienda el equipo)'
if (-not $SinConfirmar) {
    $r = Read-Host '¿Continuar? (S/N)'
    if ($r -notmatch '^\s*[sS]') { Write-Estado 'Cancelado.'; return }
}

# 1. Copiar a Program Files
$copiaCfg = $null
if ($origen -ne $destino) {
    if (Test-Path -LiteralPath $destino) {
        # Conservar la configuración existente si ya estaba instalado
        $cfgInstalada = Join-Path $destino 'config.json'
        if (Test-Path -LiteralPath $cfgInstalada) { $copiaCfg = Get-Content -LiteralPath $cfgInstalada -Raw -Encoding UTF8 }
        Remove-Item -LiteralPath $destino -Recurse -Force
    }
    New-Item -ItemType Directory -Path $destino -Force | Out-Null
    Get-ChildItem -LiteralPath $origen -Force | Where-Object { $_.Name -notin @('.git') } |
        Copy-Item -Destination $destino -Recurse -Force
    if ($copiaCfg) {
        $r = 'N'
        if (-not $SinConfirmar) { $r = Read-Host 'Ya había una configuración instalada. ¿Sustituirla por la de esta carpeta? (S/N)' }
        if ($r -notmatch '^\s*[sS]') { Set-Content -LiteralPath (Join-Path $destino 'config.json') -Value $copiaCfg -Encoding UTF8 }
    }
    Get-ChildItem -LiteralPath $destino -Recurse -File | Unblock-File -ErrorAction SilentlyContinue
    Write-Estado -Tipo OK -Texto "Archivos copiados a $destino"
}

# 2. Tarea del monitor
$argMonitor = "-NoProfile -NonInteractive -ExecutionPolicy Bypass -WindowStyle Hidden -File `"$(Join-Path $destino 'modulos\Monitor.ps1')`""
$accion = New-ScheduledTaskAction -Execute $ps -Argument $argMonitor
$disparador = New-ScheduledTaskTrigger -AtLogOn -User $usuario
$principal = New-ScheduledTaskPrincipal -UserId $usuario -LogonType Interactive -RunLevel Highest
$ajustes = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable `
    -ExecutionTimeLimit ([TimeSpan]::Zero) -MultipleInstances IgnoreNew -RestartCount 5 -RestartInterval (New-TimeSpan -Minutes 1)
Register-ScheduledTask -TaskPath $carpetaTareas -TaskName 'Monitor' -Action $accion -Trigger $disparador -Principal $principal -Settings $ajustes `
    -Description 'Guardián de Seguridad: vigila el equipo y avisa de actividad sospechosa.' -Force | Out-Null
Write-Estado -Tipo OK -Texto 'Tarea "Monitor" registrada.'

# 3. Auditoría semanal como SYSTEM
$argAud = "-NoProfile -NonInteractive -ExecutionPolicy Bypass -WindowStyle Hidden -File `"$(Join-Path $destino 'modulos\Auditoria.ps1')`" -SinAbrir -Silencioso"
$accion = New-ScheduledTaskAction -Execute $ps -Argument $argAud
$disparador = New-ScheduledTaskTrigger -Weekly -DaysOfWeek Sunday -At '11:00'
$principal = New-ScheduledTaskPrincipal -UserId 'SYSTEM' -LogonType ServiceAccount -RunLevel Highest
$ajustes = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable -ExecutionTimeLimit (New-TimeSpan -Hours 1)
Register-ScheduledTask -TaskPath $carpetaTareas -TaskName 'Auditoria semanal' -Action $accion -Trigger $disparador -Principal $principal -Settings $ajustes `
    -Description 'Guardián de Seguridad: auditoría semanal con informe en ProgramData\GuardianSeguridad\informes.' -Force | Out-Null
Write-Estado -Tipo OK -Texto 'Tarea "Auditoria semanal" registrada.'

# 4. Acceso directo a la interfaz gráfica en el menú Inicio
$gui = Join-Path $destino 'GuardianGUI.ps1'
if (Test-Path -LiteralPath $gui) {
    try {
        $sh = New-Object -ComObject WScript.Shell
        $l = $sh.CreateShortcut($accesoDirecto)
        $l.TargetPath = $ps
        $l.Arguments = "-NoProfile -ExecutionPolicy Bypass -STA -WindowStyle Hidden -File `"$gui`""
        $l.WorkingDirectory = $destino
        $l.IconLocation = "$env:SystemRoot\System32\imageres.dll,73"
        $l.Description = 'Guardián de Seguridad para Windows'
        $l.Save()
        Write-Estado -Tipo OK -Texto 'Acceso directo "Guardian de Seguridad" creado en el menú Inicio.'
    } catch { Write-Estado -Tipo Aviso -Texto "No se pudo crear el acceso directo: $($_.Exception.Message)" }
}

# 5. Arrancar el monitor ya
try {
    Start-ScheduledTask -TaskPath $carpetaTareas -TaskName 'Monitor'
    Write-Estado -Tipo OK -Texto 'Monitor iniciado en segundo plano.'
} catch { Write-Estado -Tipo Aviso -Texto 'El monitor arrancará en el próximo inicio de sesión.' }

Write-Host ''
Write-Estado "Para cambiar la configuración edita $(Join-Path $destino 'config.json') (como administrador)."
Write-Estado "Las alertas aparecen como notificaciones y en $(Join-Path $env:ProgramData 'GuardianSeguridad\registros\alertas.log')."
