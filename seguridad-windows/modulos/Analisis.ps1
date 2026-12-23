#Requires -Version 5.1
<#
.SYNOPSIS
    Busca malware: examen de Defender, procesos sospechosos y mecanismos de persistencia.
.DESCRIPTION
    - Actualiza las firmas y lanza un examen de Microsoft Defender (rápido, completo o sin conexión).
    - Revisa los procesos en ejecución: firma digital, ubicación, línea de comandos y conexiones.
    - Revisa la persistencia: inicio automático, tareas, servicios, WMI, Winlogon, IFEO y AppInit.
    Para cada elemento sospechoso calcula el SHA-256 para que puedas consultarlo a mano en VirusTotal
    (Guardián no sube nada a Internet). No borra nada: solo informa.
.PARAMETER Escaneo
    Ninguno, Rapido, Completo o SinConexion (este último reinicia el equipo).
#>
[CmdletBinding()]
param(
    [ValidateSet('Ninguno', 'Rapido', 'Completo', 'SinConexion')][string]$Escaneo = 'Rapido',
    [switch]$SinProcesos,
    [switch]$SinPersistencia,
    [switch]$SinAbrir
)

$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'Comun.psm1') -Force -DisableNameChecking
Assert-Administrador
$datos = Get-GuardianDatos
$hallazgos = New-Object System.Collections.Generic.List[object]

function Add-Hallazgo {
    param([string]$Tipo, [string]$Nombre, [string]$Ruta, [string]$Motivo, [string]$Comando = '', [string]$Firmante = '')
    $hash = ''
    if ($Ruta -and (Test-Path -LiteralPath $Ruta -PathType Leaf)) {
        try { $hash = (Get-FileHash -LiteralPath $Ruta -Algorithm SHA256).Hash } catch { }
    }
    $hallazgos.Add([pscustomobject]@{ Tipo = $Tipo; Nombre = $Nombre; Ruta = $Ruta; Motivo = $Motivo; Comando = $Comando; Firmante = $Firmante; SHA256 = $hash })
    Write-Estado -Tipo Riesgo -Texto "$Tipo - ${Nombre}: $Motivo"
    if ($Ruta) { Write-Host "         $Ruta" -ForegroundColor DarkGray }
}

function Test-Elemento {
    <# Evalúa un ejecutable/comando y devuelve el motivo de sospecha o $null. #>
    param([string]$Ruta, [string]$Comando, [switch]$ExigirFirmaFueraDeWindows)
    $m = Test-ComandoSospechoso $Comando
    if ($m) { return $m }
    if (-not $Ruta) { return $null }
    $f = Get-FirmaArchivo $Ruta
    if (-not $f.Existe) {
        if ($Ruta -match '^[A-Z]:\\') { return 'El ejecutable referenciado no existe (entrada huérfana o borrada por el antivirus)' }
        return $null
    }
    if ($f.Estado -eq 'HashMismatch') { return 'La firma digital no coincide: el archivo fue modificado' }
    if (-not $f.Firmado -and (Test-RutaUsuario $Ruta)) { return 'Ejecutable sin firma en una carpeta de usuario o temporal' }
    if ($ExigirFirmaFueraDeWindows -and -not $f.Firmado -and $Ruta -notlike "$env:SystemRoot\*") { return 'Ejecutable sin firma digital' }
    return $null
}

# ---------------------------------------------------------------------------
#  1. Microsoft Defender
# ---------------------------------------------------------------------------
if ($Escaneo -ne 'Ninguno') {
    Write-Estado -Tipo Titulo -Texto 'Examen antivirus'
    if (-not (Test-DefenderActivo)) {
        Write-Estado -Tipo Aviso -Texto 'Microsoft Defender no es el antivirus activo: usa tu antivirus para examinar el equipo.'
    } else {
        try { Write-Estado 'Actualizando firmas...'; Update-MpSignature -ErrorAction Stop; Write-Estado -Tipo OK -Texto 'Firmas actualizadas.' }
        catch { Write-Estado -Tipo Aviso -Texto "No se pudieron actualizar las firmas: $($_.Exception.Message)" }

        $inicio = Get-Date
        switch ($Escaneo) {
            'Rapido'   { Write-Estado 'Examen rápido en curso (unos minutos)...'; Start-MpScan -ScanType QuickScan }
            'Completo' { Write-Estado 'Examen completo en curso (puede tardar más de una hora)...'; Start-MpScan -ScanType FullScan }
            'SinConexion' {
                Write-Estado -Tipo Aviso -Texto 'El examen sin conexión REINICIA el equipo y tarda unos 15 minutos. Guarda tu trabajo.'
                $r = Read-Host '¿Reiniciar ahora y examinar? (S/N)'
                if ($r -match '^\s*[sS]') { Start-MpWDOScan; return }
            }
        }
        $det = @(Get-MpThreatDetection -ErrorAction SilentlyContinue | Where-Object { $_.InitialDetectionTime -ge $inicio.AddMinutes(-1) })
        if ($det.Count -eq 0) { Write-Estado -Tipo OK -Texto 'Defender no encontró amenazas.' }
        foreach ($d in $det) {
            $t = Get-MpThreat -ThreatID $d.ThreatID -ErrorAction SilentlyContinue
            $res = @($d.Resources) -join '; '
            $hallazgos.Add([pscustomobject]@{ Tipo = 'Defender'; Nombre = "$($t.ThreatName)"; Ruta = $res; Motivo = "Detectado por Defender (acción: $($d.ActionSuccess))"; Comando = ''; Firmante = ''; SHA256 = '' })
            Write-Estado -Tipo Riesgo -Texto "Amenaza: $($t.ThreatName) en $res"
        }
    }
}

# ---------------------------------------------------------------------------
#  2. Procesos en ejecución
# ---------------------------------------------------------------------------
if (-not $SinProcesos) {
    Write-Estado -Tipo Titulo -Texto 'Procesos en ejecución'
    $conexiones = @{}
    Get-NetTCPConnection -State Established -ErrorAction SilentlyContinue |
        Where-Object { $_.RemoteAddress -notmatch '^(127\.|::1|0\.0\.0\.0|::$)' } |
        ForEach-Object {
            $k = [int]$_.OwningProcess
            if (-not $conexiones.ContainsKey($k)) { $conexiones[$k] = New-Object System.Collections.Generic.List[string] }
            $conexiones[$k].Add("$($_.RemoteAddress):$($_.RemotePort)")
        }
    $procs = @(Get-CimInstance Win32_Process -ErrorAction Stop)
    $porPid = @{}; foreach ($p in $procs) { $porPid[[int]$p.ProcessId] = $p }
    $sospechosos = 0
    foreach ($p in $procs) {
        $ruta = $p.ExecutablePath
        $m = Test-Elemento -Ruta $ruta -Comando $p.CommandLine
        # Procesos de Office o navegadores que lanzan intérpretes de comandos
        $padre = $porPid[[int]$p.ParentProcessId]
        if (-not $m -and $padre -and $padre.Name -match '^(winword|excel|powerpnt|outlook|msaccess|acrord32|acrobat)\.exe$' -and
            $p.Name -match '^(cmd|powershell|pwsh|wscript|cscript|mshta|rundll32|regsvr32)\.exe$') {
            $m = "Lanzado por $($padre.Name) (típico de macros o documentos maliciosos)"
        }
        # Nombres de procesos del sistema ejecutándose desde otra carpeta (suplantación)
        if (-not $m -and $ruta -and $p.Name -match '^(svchost|lsass|csrss|winlogon|services|smss|explorer|spoolsv|taskhostw|dllhost)\.exe$' -and
            $ruta -notlike "$env:SystemRoot\*") {
            $m = "Nombre de proceso del sistema ejecutado fuera de $env:SystemRoot"
        }
        if ($m) {
            $sospechosos++
            if ($conexiones.ContainsKey([int]$p.ProcessId)) { $m += " | Conectado a: $(($conexiones[[int]$p.ProcessId] | Select-Object -First 5) -join ', ')" }
            Add-Hallazgo -Tipo 'Proceso' -Nombre "$($p.Name) (PID $($p.ProcessId))" -Ruta $ruta -Motivo $m -Comando $p.CommandLine -Firmante (Get-FirmaArchivo $ruta).Firmante
        }
    }
    if ($sospechosos -eq 0) { Write-Estado -Tipo OK -Texto "$($procs.Count) procesos revisados, ninguno sospechoso." }

    $sinFirma = @($procs | Where-Object { $_.ExecutablePath } | Select-Object -ExpandProperty ExecutablePath -Unique |
            Where-Object { -not (Get-FirmaArchivo $_).Firmado })
    if ($sinFirma.Count -gt 0) {
        Write-Estado -Tipo Info -Texto "$($sinFirma.Count) ejecutables en uso sin firma digital (no siempre es malo, pero conviene conocerlos):"
        $sinFirma | Select-Object -First 25 | ForEach-Object { Write-Host "         $_" -ForegroundColor DarkGray }
    }
}

# ---------------------------------------------------------------------------
#  3. Persistencia
# ---------------------------------------------------------------------------
if (-not $SinPersistencia) {
    Write-Estado -Tipo Titulo -Texto 'Persistencia (lo que arranca solo)'
    $antes = $hallazgos.Count

    foreach ($i in (Get-ElementosInicio)) {
        $m = Test-Elemento -Ruta $i.Ruta -Comando $i.Comando
        if ($m) { Add-Hallazgo -Tipo 'Inicio' -Nombre $i.Nombre -Ruta $i.Ruta -Motivo $m -Comando $i.Comando -Firmante (Get-FirmaArchivo $i.Ruta).Firmante }
    }

    foreach ($t in (Get-TareasProgramadas -IncluirMicrosoft)) {
        $exigir = $t.Tarea -notlike '\Microsoft\*'
        $m = Test-Elemento -Ruta $t.Ruta -Comando $t.Comando -ExigirFirmaFueraDeWindows:$exigir
        if ($m -and $m -like 'El ejecutable referenciado no existe*' -and $t.Tarea -like '\Microsoft\*') { continue }
        if ($m) { Add-Hallazgo -Tipo 'Tarea' -Nombre $t.Tarea -Ruta $t.Ruta -Motivo $m -Comando $t.Comando -Firmante (Get-FirmaArchivo $t.Ruta).Firmante }
    }

    foreach ($s in @(Get-CimInstance Win32_Service -ErrorAction SilentlyContinue)) {
        if (-not $s.PathName -or $s.StartMode -eq 'Disabled') { continue }
        $ruta = Resolve-RutaComando $s.PathName
        $m = Test-ComandoSospechoso $s.PathName
        if (-not $m) {
            $f = Get-FirmaArchivo $ruta
            if ($f.Existe -and -not $f.Firmado -and $ruta -notlike "$env:SystemRoot\*") { $m = 'Servicio con ejecutable sin firma' }
            elseif ($f.Existe -and (Test-RutaUsuario $ruta)) { $m = 'Servicio que se ejecuta desde una carpeta de usuario' }
        }
        if (-not $m -and $s.PathName -match '^[A-Z]:\\[^"]*\s[^"]*\.exe' -and $s.PathName -notmatch '^"') {
            $m = 'Ruta de servicio con espacios y sin comillas (permite escalar privilegios)'
        }
        if ($m) { Add-Hallazgo -Tipo 'Servicio' -Nombre "$($s.Name) ($($s.DisplayName))" -Ruta $ruta -Motivo $m -Comando $s.PathName -Firmante (Get-FirmaArchivo $ruta).Firmante }
    }

    foreach ($cl in @('CommandLineEventConsumer', 'ActiveScriptEventConsumer')) {
        foreach ($w in @(Get-CimInstance -Namespace 'root/subscription' -ClassName $cl -ErrorAction SilentlyContinue)) {
            Add-Hallazgo -Tipo 'WMI' -Nombre $w.Name -Ruta '' -Motivo 'Consumidor WMI que ejecuta código al producirse un evento' -Comando "$($w.CommandLineTemplate)$($w.ScriptText)"
        }
    }

    $wl = 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Winlogon'
    $shell = "$(Get-ValorRegistro $wl 'Shell')"
    $userinit = "$(Get-ValorRegistro $wl 'Userinit')"
    if ($shell -and $shell -notmatch '^\s*explorer\.exe\s*$') { Add-Hallazgo -Tipo 'Winlogon' -Nombre 'Shell' -Ruta '' -Motivo 'El shell de Windows no es explorer.exe' -Comando $shell }
    if ($userinit -and $userinit -notmatch '^\s*[A-Z]:\\Windows\\system32\\userinit\.exe,?\s*$') { Add-Hallazgo -Tipo 'Winlogon' -Nombre 'Userinit' -Ruta '' -Motivo 'Userinit modificado' -Comando $userinit }

    $ifeo = 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Image File Execution Options'
    Get-ChildItem -LiteralPath $ifeo -ErrorAction SilentlyContinue | ForEach-Object {
        $dbg = Get-ValorRegistro $_.PSPath 'Debugger'
        if ($dbg -and $dbg -notmatch 'vsjitdebugger|windbg') {
            Add-Hallazgo -Tipo 'IFEO' -Nombre $_.PSChildName -Ruta (Resolve-RutaComando $dbg) -Motivo 'Debugger que intercepta la ejecución de un programa' -Comando $dbg
        }
    }

    foreach ($k in @('HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Windows', 'HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows NT\CurrentVersion\Windows')) {
        $dlls = "$(Get-ValorRegistro $k 'AppInit_DLLs')"
        if ($dlls.Trim()) { Add-Hallazgo -Tipo 'AppInit' -Nombre 'AppInit_DLLs' -Ruta '' -Motivo 'DLL que se carga en todos los procesos con interfaz' -Comando $dlls }
    }

    if ($hallazgos.Count -eq $antes) { Write-Estado -Tipo OK -Texto 'No se encontró persistencia sospechosa.' }
}

# ---------------------------------------------------------------------------
#  Informe
# ---------------------------------------------------------------------------
$sello = (Get-Date).ToString('yyyyMMdd_HHmmss')
$ruta = Join-Path (Join-Path $datos 'informes') "analisis_$sello.html"
$filas = New-Object System.Text.StringBuilder
foreach ($h in $hallazgos) {
    $vt = ''
    if ($h.SHA256) { $vt = "<a href='https://www.virustotal.com/gui/file/$($h.SHA256)' target='_blank' rel='noopener'>Consultar en VirusTotal</a><div class='h'>$($h.SHA256)</div>" }
    [void]$filas.AppendLine("<tr><td>$(ConvertTo-Html5Texto $h.Tipo)</td><td><b>$(ConvertTo-Html5Texto $h.Nombre)</b><div class='h'>$(ConvertTo-Html5Texto $h.Ruta)</div><div class='h'>$(ConvertTo-Html5Texto $h.Comando)</div></td><td>$(ConvertTo-Html5Texto $h.Motivo)<div class='h'>Firmante: $(ConvertTo-Html5Texto $(if ($h.Firmante) { $h.Firmante } else { 'sin firma' }))</div></td><td>$vt</td></tr>")
}
if ($hallazgos.Count -eq 0) { [void]$filas.AppendLine("<tr><td colspan='4'>No se encontró nada sospechoso.</td></tr>") }
$html = @"
<!DOCTYPE html><html lang="es"><head><meta charset="utf-8"><title>Análisis de malware - $(ConvertTo-Html5Texto $env:COMPUTERNAME)</title>
<style>:root{color-scheme:light dark}body{font:14px/1.5 "Segoe UI",system-ui,sans-serif;max-width:1200px;margin:30px auto;padding:0 20px}
table{width:100%;border-collapse:collapse}th,td{border-bottom:1px solid #8884;padding:8px 10px;text-align:left;vertical-align:top;word-break:break-word}
.h{font-size:12px;opacity:.7}h1{margin-bottom:0}.s{opacity:.7;margin-bottom:20px}</style></head><body>
<h1>Análisis de malware y persistencia</h1><div class="s">$(ConvertTo-Html5Texto $env:COMPUTERNAME) - $((Get-Date).ToString('dd/MM/yyyy HH:mm')) - $($hallazgos.Count) elementos para revisar</div>
<p>Un elemento listado no es necesariamente malicioso: revisa si reconoces el programa. Puedes consultar su huella SHA-256 en VirusTotal (solo se busca la huella, el archivo no se sube).</p>
<table><thead><tr><th>Tipo</th><th>Elemento</th><th>Motivo</th><th>Verificar</th></tr></thead><tbody>
$($filas.ToString())
</tbody></table></body></html>
"@
[IO.File]::WriteAllText($ruta, $html, (New-Object Text.UTF8Encoding $true))
[pscustomobject]@{
    Fecha     = (Get-Date).ToString('o')
    Equipo    = $env:COMPUTERNAME
    Escaneo   = $Escaneo
    Informe   = $ruta
    Hallazgos = @($hallazgos)
} | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath ($ruta -replace '\.html$', '.json') -Encoding UTF8
Write-RegistroGuardian "Análisis completado: $($hallazgos.Count) hallazgos. Informe: $ruta"

Write-Host ''
if ($hallazgos.Count -eq 0) { Write-Estado -Tipo OK -Texto 'Análisis terminado: no se encontró nada sospechoso.' }
else { Write-Estado -Tipo Aviso -Texto "Análisis terminado: $($hallazgos.Count) elementos para revisar." }
Write-Estado "Informe: $ruta"
if (-not $SinAbrir -and -not (Test-EsSistema)) { Start-Process $ruta }
