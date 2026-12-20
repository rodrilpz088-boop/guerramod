#Requires -Version 5.1
<#
.SYNOPSIS
    Vigila el equipo en tiempo real y avisa de actividad sospechosa.
.DESCRIPTION
    Cada pocos segundos revisa:
      - eventos de seguridad (fuerza bruta, cuentas y administradores nuevos, registros borrados,
        servicios y tareas nuevos, detecciones de Defender, scripts de PowerShell sospechosos),
      - cambios de estado (firewall o antivirus apagados, puertos nuevos a la escucha,
        programas de inicio nuevos, cambios en el archivo hosts, nuevos administradores).
    Las alertas se guardan en registros\alertas.log, en el Visor de eventos (Aplicación,
    origen "GuardianSeguridad"), se muestran como notificación y, si se configura, se envían a un webhook.
.PARAMETER UnaVez
    Ejecuta una sola pasada y termina (para pruebas).
#>
[CmdletBinding()]
param(
    [int]$Intervalo,
    [switch]$UnaVez
)

$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'Comun.psm1') -Force -DisableNameChecking
Assert-Administrador

$cfg = Get-GuardianConfig
$mcfg = $cfg.Monitor
if (-not $Intervalo) { $Intervalo = [int]$mcfg.IntervaloSegundos }
if ($Intervalo -lt 10) { $Intervalo = 10 }
$datos = Get-GuardianDatos
$rutaLineaBase = Join-Path $datos 'registros\monitor_linea_base.json'
$origen = 'GuardianSeguridad'
$severidades = @{ Baja = 1; Media = 2; Alta = 3; Critica = 4 }
$minNotif = $severidades["$($mcfg.SeveridadMinimaNotificar)"]
if (-not $minNotif) { $minNotif = 2 }

# Una sola instancia
$mutex = New-Object System.Threading.Mutex($false, 'Global\GuardianSeguridadMonitor')
if (-not $mutex.WaitOne(0)) { Write-Estado -Tipo Aviso -Texto 'El monitor ya se está ejecutando.'; return }

try { if (-not [Diagnostics.EventLog]::SourceExists($origen)) { New-EventLog -LogName Application -Source $origen } } catch { }

$script:Icono = $null
if ($mcfg.Notificaciones -and -not (Test-EsSistema)) {
    try {
        Add-Type -AssemblyName System.Windows.Forms, System.Drawing
        $script:Icono = New-Object System.Windows.Forms.NotifyIcon
        $script:Icono.Icon = [System.Drawing.SystemIcons]::Shield
        $script:Icono.Text = 'Guardián de Seguridad'
        $script:Icono.Visible = $true
    } catch { $script:Icono = $null }
}

function Send-Alerta {
    param(
        [ValidateSet('Baja', 'Media', 'Alta', 'Critica')][string]$Severidad,
        [string]$Titulo,
        [string]$Detalle = ''
    )
    $texto = "[$Severidad] $Titulo"
    if ($Detalle) { $texto += " - $Detalle" }
    Write-RegistroGuardian -Mensaje $texto -Archivo 'alertas.log'

    $color = switch ($Severidad) { 'Critica' { 'Red' } 'Alta' { 'Red' } 'Media' { 'Yellow' } default { 'Gray' } }
    Write-Host ('{0:HH:mm:ss} ' -f (Get-Date)) -NoNewline -ForegroundColor DarkGray
    Write-Host $texto -ForegroundColor $color

    try {
        $id = switch ($Severidad) { 'Critica' { 3004 } 'Alta' { 3003 } 'Media' { 3002 } default { 3001 } }
        $tipo = if ($Severidad -in @('Critica', 'Alta')) { 'Error' } else { 'Warning' }
        Write-EventLog -LogName Application -Source $origen -EventId $id -EntryType $tipo -Message $texto
    } catch { }

    if ($severidades[$Severidad] -lt $minNotif) { return }

    if ($script:Icono) {
        try {
            $cuerpo = $Detalle
            if ($cuerpo.Length -gt 220) { $cuerpo = $cuerpo.Substring(0, 217) + '...' }
            if (-not $cuerpo) { $cuerpo = $Titulo }
            $icono = if ($Severidad -in @('Critica', 'Alta')) { 'Error' } else { 'Warning' }
            $script:Icono.ShowBalloonTip(15000, "Guardián: $Titulo", $cuerpo, $icono)
        } catch { }
    }
    if ($mcfg.Webhook) {
        try {
            $msg = "Guardián de Seguridad ($env:COMPUTERNAME): $texto"
            $cuerpo = @{ content = $msg; text = $msg } | ConvertTo-Json -Compress
            Invoke-RestMethod -Uri $mcfg.Webhook -Method Post -Body ([Text.Encoding]::UTF8.GetBytes($cuerpo)) -ContentType 'application/json; charset=utf-8' -TimeoutSec 10 | Out-Null
        } catch { Write-RegistroGuardian "No se pudo enviar la alerta al webhook: $($_.Exception.Message)" }
    }
}

function Get-DatosEvento {
    param($Evento)
    $h = @{}
    try {
        $x = [xml]$Evento.ToXml()
        foreach ($d in @($x.Event.EventData.Data)) { if ($d -and $d.Name) { $h[$d.Name] = "$($d.'#text')" } }
    } catch { }
    return $h
}

# ---------------------------------------------------------------------------
#  Reglas sobre el registro de eventos
# ---------------------------------------------------------------------------
$defLog = 'Microsoft-Windows-Windows Defender/Operational'
$reglas = @(
    @{ Log = 'Security'; Ids = @(4720); Sev = 'Alta'; Titulo = 'Se ha creado una cuenta de usuario'; Campos = @('TargetUserName', 'SubjectUserName') }
    @{ Log = 'Security'; Ids = @(4732, 4728, 4756); Sev = 'Alta'; Titulo = 'Se añadió un miembro a un grupo de seguridad'; Campos = @('MemberName', 'MemberSid', 'TargetUserName', 'SubjectUserName') }
    @{ Log = 'Security'; Ids = @(1102); Sev = 'Critica'; Titulo = 'Se borró el registro de seguridad'; Campos = @('SubjectUserName') }
    @{ Log = 'Security'; Ids = @(4740); Sev = 'Media'; Titulo = 'Cuenta bloqueada por demasiados intentos fallidos'; Campos = @('TargetUserName', 'TargetDomainName') }
    @{ Log = 'Security'; Ids = @(4698); Sev = 'Media'; Titulo = 'Se creó una tarea programada'; Campos = @('TaskName', 'SubjectUserName') }
    @{ Log = 'System'; Ids = @(104); Sev = 'Alta'; Titulo = 'Se borró un registro de eventos'; Campos = @() }
    @{ Log = 'System'; Ids = @(7045); Sev = 'Media'; Titulo = 'Se instaló un servicio nuevo'; Campos = @('ServiceName', 'ImagePath', 'AccountName') }
    @{ Log = $defLog; Ids = @(1116, 1117); Sev = 'Critica'; Titulo = 'Microsoft Defender detectó una amenaza'; Campos = @('Threat Name', 'Path', 'Action Name') }
    @{ Log = $defLog; Ids = @(5001); Sev = 'Critica'; Titulo = 'Se desactivó la protección en tiempo real de Defender'; Campos = @() }
    @{ Log = $defLog; Ids = @(5010, 5012); Sev = 'Critica'; Titulo = 'Se desactivó el análisis de Defender'; Campos = @() }
    @{ Log = $defLog; Ids = @(1121, 1122); Sev = 'Media'; Titulo = 'Una regla ASR bloqueó una acción'; Campos = @('Process Name', 'Path') }
    @{ Log = $defLog; Ids = @(1123, 1124); Sev = 'Media'; Titulo = 'Acceso controlado a carpetas bloqueó un programa'; Campos = @('Process Name', 'Path') }
    @{ Log = $defLog; Ids = @(5007); Sev = 'Alta'; Titulo = 'Se añadió o cambió una exclusión de Defender'; Campos = @('New Value'); Filtro = 'Exclusions' }
    @{ Log = 'Microsoft-Windows-PowerShell/Operational'; Ids = @(4104); Nivel = 3; Sev = 'Alta'; Titulo = 'PowerShell ejecutó un script marcado como sospechoso'; Campos = @('Path', 'ScriptBlockText') }
)

$script:Desde = (Get-Date).AddSeconds(-$Intervalo)
$script:UltimaFuerzaBruta = @{}

function Invoke-RevisionEventos {
    $hasta = Get-Date
    foreach ($r in $reglas) {
        $filtro = @{ LogName = $r.Log; Id = $r.Ids; StartTime = $script:Desde }
        if ($r.Nivel) { $filtro['Level'] = $r.Nivel }
        $eventos = @(Get-WinEvent -FilterHashtable $filtro -ErrorAction SilentlyContinue)
        foreach ($e in ($eventos | Sort-Object TimeCreated)) {
            $d = Get-DatosEvento $e
            if ($r.Filtro) {
                $todo = ($d.Values -join ' ') + ' ' + $e.Message
                if ($todo -notmatch $r.Filtro) { continue }
            }
            $partes = @()
            foreach ($c in $r.Campos) {
                if ($d.ContainsKey($c) -and $d[$c] -and $d[$c] -ne '-') {
                    $v = $d[$c]
                    if ($v.Length -gt 160) { $v = $v.Substring(0, 157) + '...' }
                    $partes += "${c}: $v"
                }
            }
            if ($partes.Count -eq 0 -and $e.Message) { $partes += ($e.Message -split "`r?`n")[0] }
            $sev = $r.Sev
            # Un servicio o tarea nueva con comando sospechoso sube de gravedad
            $cmd = "$($d['ImagePath']) $($d['TaskContent'])"
            $motivo = Test-ComandoSospechoso $cmd
            if ($motivo) { $sev = 'Critica'; $partes += "SOSPECHOSO: $motivo" }
            Send-Alerta -Severidad $sev -Titulo $r.Titulo -Detalle ("[evento $($e.Id)] " + ($partes -join ' | '))
        }
    }

    # Fuerza bruta: muchos inicios de sesión fallidos en la ventana configurada
    $ventana = [int]$mcfg.VentanaMinutos; if ($ventana -lt 1) { $ventana = 5 }
    $umbral = [int]$mcfg.UmbralInicioFallido; if ($umbral -lt 1) { $umbral = 5 }
    $fallos = @(Get-WinEvent -FilterHashtable @{ LogName = 'Security'; Id = 4625; StartTime = (Get-Date).AddMinutes(-$ventana) } -ErrorAction SilentlyContinue)
    if ($fallos.Count -ge $umbral) {
        $grupos = $fallos | ForEach-Object {
            $d = Get-DatosEvento $_
            [pscustomobject]@{ Clave = "$($d['TargetUserName']) desde $($d['IpAddress'])" }
        } | Group-Object Clave | Sort-Object Count -Descending
        foreach ($g in $grupos) {
            if ($g.Count -lt $umbral) { continue }
            $ultima = $script:UltimaFuerzaBruta[$g.Name]
            if ($ultima -and ((Get-Date) - $ultima).TotalMinutes -lt $ventana * 2) { continue }
            $script:UltimaFuerzaBruta[$g.Name] = Get-Date
            Send-Alerta -Severidad Alta -Titulo 'Posible ataque de fuerza bruta' -Detalle "$($g.Count) inicios de sesión fallidos en $ventana min: $($g.Name)"
        }
    }
    $script:Desde = $hasta
}

# ---------------------------------------------------------------------------
#  Línea base de estado
# ---------------------------------------------------------------------------
function Get-FotoEstado {
    $foto = [ordered]@{}
    try { $foto.FirewallApagado = @(Get-NetFirewallProfile | Where-Object { "$($_.Enabled)" -ne 'True' } | ForEach-Object { $_.Name }) } catch { $foto.FirewallApagado = @() }
    $foto.DefenderTiempoReal = $null
    try { if (Test-DefenderActivo) { $foto.DefenderTiempoReal = [bool](Get-MpComputerStatus).RealTimeProtectionEnabled } } catch { }
    $foto.Puertos = @(Get-PuertosEscucha -SoloExpuestos | ForEach-Object { "$($_.Puerto)|$($_.Proceso)" } | Select-Object -Unique)
    $foto.Inicio = @(Get-ElementosInicio | ForEach-Object { "$($_.Ubicacion)|$($_.Nombre)|$($_.Comando)" })
    $foto.Administradores = @(Get-MiembrosAdministradores)
    $foto.Tareas = @(Get-TareasProgramadas | ForEach-Object { "$($_.Tarea)|$($_.Comando)" } | Select-Object -Unique)
    try { $foto.Hosts = (Get-FileHash -LiteralPath (Join-Path $env:SystemRoot 'System32\drivers\etc\hosts') -Algorithm SHA256).Hash } catch { $foto.Hosts = '' }
    return [pscustomobject]$foto
}

function Compare-Lista {
    param($Antes, $Ahora)
    $a = @($Antes | Where-Object { $_ }); $b = @($Ahora | Where-Object { $_ })
    return @($b | Where-Object { $a -notcontains $_ })
}

function Invoke-RevisionEstado {
    param($Antes)
    $ahora = Get-FotoEstado

    foreach ($p in (Compare-Lista $Antes.FirewallApagado $ahora.FirewallApagado)) {
        Send-Alerta -Severidad Critica -Titulo 'Se desactivó el firewall' -Detalle "Perfil: $p"
    }
    if ($Antes.DefenderTiempoReal -eq $true -and $ahora.DefenderTiempoReal -eq $false) {
        Send-Alerta -Severidad Critica -Titulo 'La protección en tiempo real está apagada' -Detalle 'Vuelve a activarla en Seguridad de Windows.'
    }
    foreach ($p in (Compare-Lista $Antes.Puertos $ahora.Puertos)) {
        $x = $p -split '\|'
        Send-Alerta -Severidad Media -Titulo 'Nuevo puerto abierto a la red' -Detalle "Puerto $($x[0]) por el proceso $($x[1])"
    }
    foreach ($i in (Compare-Lista $Antes.Inicio $ahora.Inicio)) {
        $x = $i -split '\|', 3
        $sev = 'Alta'
        $m = Test-ComandoSospechoso $x[2]
        if ($m) { $sev = 'Critica' }
        Send-Alerta -Severidad $sev -Titulo 'Nuevo programa en el inicio de Windows' -Detalle ("$($x[1]): $($x[2])" + $(if ($m) { " | SOSPECHOSO: $m" } else { '' }))
    }
    foreach ($u in (Compare-Lista $Antes.Administradores $ahora.Administradores)) {
        Send-Alerta -Severidad Critica -Titulo 'Nuevo administrador en el equipo' -Detalle $u
    }
    foreach ($t in (Compare-Lista $Antes.Tareas $ahora.Tareas)) {
        $x = $t -split '\|', 2
        $sev = 'Media'
        $m = Test-ComandoSospechoso $x[1]
        if ($m) { $sev = 'Critica' }
        Send-Alerta -Severidad $sev -Titulo 'Nueva tarea programada' -Detalle ("$($x[0]): $($x[1])" + $(if ($m) { " | SOSPECHOSO: $m" } else { '' }))
    }
    if ($Antes.Hosts -and $ahora.Hosts -and $Antes.Hosts -ne $ahora.Hosts) {
        Send-Alerta -Severidad Alta -Titulo 'Se modificó el archivo hosts' -Detalle (Join-Path $env:SystemRoot 'System32\drivers\etc\hosts')
    }
    try { $ahora | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $rutaLineaBase -Encoding UTF8 } catch { }
    return $ahora
}

# ---------------------------------------------------------------------------
#  Bucle principal
# ---------------------------------------------------------------------------
Write-Estado -Tipo Titulo -Texto 'Monitor de seguridad en tiempo real'
Write-Estado "Revisando cada $Intervalo segundos. Alertas en $(Join-Path $datos 'registros\alertas.log')"
if (-not $UnaVez) { Write-Estado 'Pulsa Ctrl+C para detenerlo.' }

try {
    # Si hay línea base de una ejecución anterior, se detectan los cambios ocurridos mientras estaba parado.
    $estado = $null
    if (Test-Path -LiteralPath $rutaLineaBase) {
        try { $estado = Get-Content -LiteralPath $rutaLineaBase -Raw -Encoding UTF8 | ConvertFrom-Json } catch { $estado = $null }
    }
    if ($estado) { $estado = Invoke-RevisionEstado -Antes $estado }
    else {
        $estado = Get-FotoEstado
        $estado | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $rutaLineaBase -Encoding UTF8
    }
    Write-RegistroGuardian 'Monitor iniciado'

    do {
        try { Invoke-RevisionEventos } catch { Write-RegistroGuardian "Monitor (eventos): $($_.Exception.Message)" }
        try { $estado = Invoke-RevisionEstado -Antes $estado } catch { Write-RegistroGuardian "Monitor (estado): $($_.Exception.Message)" }
        if ($UnaVez) { break }
        Start-Sleep -Seconds $Intervalo
    } while ($true)
} finally {
    if ($script:Icono) { $script:Icono.Visible = $false; $script:Icono.Dispose() }
    Write-RegistroGuardian 'Monitor detenido'
    try { $mutex.ReleaseMutex() } catch { }
    $mutex.Dispose()
}
