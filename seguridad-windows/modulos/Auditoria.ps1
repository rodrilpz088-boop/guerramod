#Requires -Version 5.1
<#
.SYNOPSIS
    Auditoría de seguridad del equipo con puntuación e informe HTML.
.DESCRIPTION
    Revisa el catálogo de medidas de Guardián y comprobaciones adicionales
    (antivirus, actualizaciones, cifrado, arranque seguro, puertos, persistencia...).
    No cambia nada en el sistema.
.PARAMETER SinAbrir
    No abre el informe en el navegador al terminar.
.PARAMETER Silencioso
    No escribe el detalle en la consola (útil en tareas programadas).
#>
[CmdletBinding()]
param(
    [switch]$SinAbrir,
    [switch]$Silencioso
)

$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'Comun.psm1') -Force -DisableNameChecking
Assert-Administrador

$cfg = Get-GuardianConfig
$datos = Get-GuardianDatos
$resultados = New-Object System.Collections.Generic.List[object]

function Add-Resultado {
    param(
        [string]$Categoria, [string]$Descripcion,
        [ValidateSet('Cumple', 'NoCumple', 'Aviso', 'Info', 'NoAplica', 'Error')][string]$Estado,
        [string]$Detalle = '', [string]$Recomendacion = '', [int]$Peso = 2, [string]$Nivel = ''
    )
    $resultados.Add([pscustomobject]@{
            Categoria = $Categoria; Descripcion = $Descripcion; Estado = $Estado
            Detalle = $Detalle; Recomendacion = $Recomendacion; Peso = $Peso; Nivel = $Nivel
        })
}

function Invoke-Comprobacion {
    param([string]$Nombre, [scriptblock]$Bloque)
    try { & $Bloque }
    catch { Add-Resultado -Categoria 'Sistema' -Descripcion $Nombre -Estado Error -Detalle $_.Exception.Message -Peso 0 }
}

if (-not $Silencioso) { Write-Estado -Tipo Titulo -Texto 'Auditoría de seguridad' ; Write-Estado 'Analizando el equipo, puede tardar un minuto...' }

# ---------------------------------------------------------------------------
#  1. Medidas del catálogo
# ---------------------------------------------------------------------------
foreach ($a in (Get-CatalogoGuardian -Config $cfg)) {
    $estado = Test-AccionGuardian -Accion $a
    $rec = ''
    if ($estado -eq 'NoCumple') {
        $rec = "Se corrige con Endurecer (nivel $($a.Nivel))."
        if ($cfg.Excluir -contains $a.Id) { $rec = 'Excluida en config.json: no se aplicará automáticamente.' }
        if ($a.Nota) { $rec += " $($a.Nota)" }
    }
    Add-Resultado -Categoria $a.Categoria -Descripcion $a.Descripcion -Estado $estado -Peso $a.Peso -Nivel $a.Nivel -Recomendacion $rec -Detalle "Id: $($a.Id)"
}

# ---------------------------------------------------------------------------
#  2. Antivirus
# ---------------------------------------------------------------------------
Invoke-Comprobacion 'Antivirus' {
    $mp = $null
    try { $mp = Get-MpComputerStatus -ErrorAction Stop } catch { }
    if ($mp -and (Test-DefenderActivo)) {
        $componentes = @{
            'Tiempo real'             = $mp.RealTimeProtectionEnabled
            'Comportamiento'          = $mp.BehaviorMonitorEnabled
            'Descargas y adjuntos'    = $mp.IoavProtectionEnabled
            'Protección al acceder'   = $mp.OnAccessProtectionEnabled
        }
        $off = @($componentes.Keys | Where-Object { -not $componentes[$_] })
        if ($off.Count -eq 0) { Add-Resultado 'Antivirus' 'Microsoft Defender activo con todos sus componentes' Cumple -Peso 5 }
        else { Add-Resultado 'Antivirus' 'Componentes de Microsoft Defender desactivados' NoCumple -Peso 5 -Detalle ($off -join ', ') -Recomendacion 'Actívalos en Seguridad de Windows > Protección antivirus y contra amenazas.' }

        $edad = [int]$mp.AntivirusSignatureAge
        if ($edad -le 3) { Add-Resultado 'Antivirus' "Firmas de Defender actualizadas (hace $edad días)" Cumple -Peso 3 }
        else { Add-Resultado 'Antivirus' "Firmas de Defender desactualizadas ($edad días)" NoCumple -Peso 3 -Recomendacion 'Ejecuta la opción 6 del menú o Update-MpSignature.' }

        if ($mp.PSObject.Properties['IsTamperProtected']) {
            if ($mp.IsTamperProtected) { Add-Resultado 'Antivirus' 'Protección contra alteraciones activada' Cumple -Peso 3 }
            else { Add-Resultado 'Antivirus' 'Protección contra alteraciones desactivada' NoCumple -Peso 3 -Recomendacion 'Seguridad de Windows > Protección antivirus > Administrar configuración > Protección contra alteraciones. Impide que el malware apague Defender.' }
        }

        $escaneo = [long]$mp.QuickScanAge
        if ($escaneo -le 7) { Add-Resultado 'Antivirus' "Último examen rápido hace $escaneo días" Cumple -Peso 1 }
        else { Add-Resultado 'Antivirus' 'No hay exámenes recientes' Aviso -Peso 1 -Recomendacion 'Lanza un examen desde la opción 3 del menú.' }

        $pref = Get-MpPreference
        $excl = @(@($pref.ExclusionPath) + @($pref.ExclusionProcess) + @($pref.ExclusionExtension) | Where-Object { $_ })
        if ($excl.Count -eq 0) { Add-Resultado 'Antivirus' 'Sin exclusiones en Defender' Cumple -Peso 2 }
        else { Add-Resultado 'Antivirus' "Defender tiene $($excl.Count) exclusiones" Aviso -Peso 2 -Detalle ($excl -join '; ') -Recomendacion 'Comprueba que las reconoces todas: el malware suele añadir exclusiones para esconderse.' }

        $amenazas = @(Get-MpThreatDetection -ErrorAction SilentlyContinue | Where-Object { $_.InitialDetectionTime -gt (Get-Date).AddDays(-30) })
        if ($amenazas.Count -eq 0) { Add-Resultado 'Antivirus' 'Sin detecciones de malware en los últimos 30 días' Cumple -Peso 2 }
        else {
            $nombres = @($amenazas | ForEach-Object { (Get-MpThreat -ThreatID $_.ThreatID -ErrorAction SilentlyContinue).ThreatName } | Where-Object { $_ } | Select-Object -Unique)
            Add-Resultado 'Antivirus' "$($amenazas.Count) detecciones de malware en los últimos 30 días" Aviso -Peso 2 -Detalle ($nombres -join ', ') -Recomendacion 'Revisa el historial de protección y haz un examen completo o sin conexión.'
        }
    } else {
        $avs = @(Get-CimInstance -Namespace 'root/SecurityCenter2' -ClassName AntiVirusProduct -ErrorAction SilentlyContinue)
        $activos = @($avs | Where-Object {
                $hex = '{0:X6}' -f [int]$_.productState
                $_.displayName -notmatch 'Windows Defender|Microsoft Defender' -and $hex.Substring(2, 2) -in @('10', '11')
            })
        if ($activos.Count -gt 0) {
            Add-Resultado 'Antivirus' "Antivirus de terceros activo: $(($activos.displayName) -join ', ')" Cumple -Peso 5 -Recomendacion 'Las medidas de Defender de este informe no aplican mientras uses otro antivirus.'
        } else {
            Add-Resultado 'Antivirus' 'No se detecta ningún antivirus activo' NoCumple -Peso 8 -Recomendacion 'Activa Microsoft Defender o instala un antivirus de confianza inmediatamente.'
        }
    }
}

# ---------------------------------------------------------------------------
#  3. Actualizaciones y soporte del sistema
# ---------------------------------------------------------------------------
Invoke-Comprobacion 'Soporte de Windows' {
    $cv = Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion'
    $build = [int]$cv.CurrentBuild
    $edicion = "$($cv.EditionID)"
    $version = "$($cv.DisplayVersion)"
    $nombre = if ($build -ge 22000) { 'Windows 11' } else { 'Windows 10' }
    # Fin de soporte para Home/Pro (Enterprise/Education suelen tener 12 meses más).
    $fin = @{
        19045 = '2025-10-14'; 22000 = '2023-10-10'; 22621 = '2024-10-08'
        22631 = '2025-11-11'; 26100 = '2026-10-13'; 26200 = '2027-10-12'
    }
    if ($edicion -match 'EnterpriseS|IoT|Server') {
        Add-Resultado 'Actualizaciones' "$nombre $edicion (compilación $build)" Info -Peso 0 -Detalle 'Edición LTSC/IoT/Server: consulta su ciclo de vida propio.'
    } elseif ($fin.ContainsKey($build)) {
        $limite = [datetime]::ParseExact($fin[$build], 'yyyy-MM-dd', $null)
        if ($edicion -match 'Enterprise|Education') { $limite = $limite.AddYears(1) }
        if ((Get-Date) -gt $limite) {
            Add-Resultado 'Actualizaciones' "$nombre $version ya no recibe parches de seguridad (fin: $($limite.ToString('dd/MM/yyyy')))" NoCumple -Peso 5 `
                -Recomendacion 'Actualiza a la última versión de Windows 11 desde Windows Update (o contrata ESU si sigues en Windows 10).'
        } else {
            Add-Resultado 'Actualizaciones' "$nombre $version con soporte hasta $($limite.ToString('dd/MM/yyyy'))" Cumple -Peso 3
        }
    } elseif ($build -lt 19045) {
        Add-Resultado 'Actualizaciones' "$nombre compilación $build sin soporte" NoCumple -Peso 5 -Recomendacion 'Actualiza Windows a una versión soportada.'
    } else {
        Add-Resultado 'Actualizaciones' "$nombre $version (compilación $build)" Cumple -Peso 3
    }
}

Invoke-Comprobacion 'Windows Update' {
    $ultima = $null
    try {
        $ses = New-Object -ComObject Microsoft.Update.Session
        $bus = $ses.CreateUpdateSearcher()
        $n = $bus.GetTotalHistoryCount()
        if ($n -gt 0) {
            $ultima = @($bus.QueryHistory(0, [Math]::Min($n, 100))) |
                Where-Object { $_.ResultCode -eq 2 -and $_.Title -notmatch 'Defender|Security Intelligence|Inteligencia de seguridad|antimalware' } |
                Sort-Object Date -Descending | Select-Object -First 1 -ExpandProperty Date
        }
    } catch { }
    if (-not $ultima) {
        $ultima = Get-HotFix -ErrorAction SilentlyContinue | Where-Object { $_.InstalledOn } |
            Sort-Object InstalledOn -Descending | Select-Object -First 1 -ExpandProperty InstalledOn
    }
    if (-not $ultima) {
        Add-Resultado 'Actualizaciones' 'No se pudo determinar la última actualización instalada' Aviso -Peso 3 -Recomendacion 'Abre Windows Update y busca actualizaciones.'
    } else {
        $dias = [int]((Get-Date) - $ultima).TotalDays
        if ($dias -le 35) { Add-Resultado 'Actualizaciones' "Última actualización de Windows hace $dias días" Cumple -Peso 4 }
        elseif ($dias -le 60) { Add-Resultado 'Actualizaciones' "Última actualización de Windows hace $dias días" Aviso -Peso 4 -Recomendacion 'Busca actualizaciones en Windows Update.' }
        else { Add-Resultado 'Actualizaciones' "Windows lleva $dias días sin actualizarse" NoCumple -Peso 4 -Recomendacion 'Instala las actualizaciones pendientes cuanto antes.' }
    }
    $pend = (Test-Path 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\WindowsUpdate\Auto Update\RebootRequired') -or
            (Test-Path 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Component Based Servicing\RebootPending')
    if ($pend) { Add-Resultado 'Actualizaciones' 'Hay un reinicio pendiente para terminar de instalar actualizaciones' Aviso -Peso 2 -Recomendacion 'Reinicia el equipo.' }
}

# ---------------------------------------------------------------------------
#  4. Hardware y cifrado
# ---------------------------------------------------------------------------
Invoke-Comprobacion 'Cifrado del disco' {
    $estado = $null
    try {
        $v = Get-BitLockerVolume -MountPoint $env:SystemDrive -ErrorAction Stop
        $estado = ("$($v.ProtectionStatus)" -eq 'On')
    } catch {
        try {
            $v = Get-CimInstance -Namespace 'root/cimv2/Security/MicrosoftVolumeEncryption' -ClassName Win32_EncryptableVolume -ErrorAction Stop |
                Where-Object { $_.DriveLetter -eq $env:SystemDrive }
            if ($v) { $estado = ([int]$v.ProtectionStatus -eq 1) }
        } catch { }
    }
    if ($null -eq $estado) { Add-Resultado 'Hardware y cifrado' 'No se pudo comprobar el cifrado del disco del sistema' Aviso -Peso 3 -Recomendacion 'Revisa Configuración > Privacidad y seguridad > Cifrado del dispositivo.' }
    elseif ($estado) { Add-Resultado 'Hardware y cifrado' "Disco del sistema ($env:SystemDrive) cifrado con BitLocker" Cumple -Peso 3 }
    else { Add-Resultado 'Hardware y cifrado' "Disco del sistema ($env:SystemDrive) sin cifrar" NoCumple -Peso 3 -Recomendacion 'Activa BitLocker o el Cifrado del dispositivo y guarda la clave de recuperación fuera del PC. Protege tus datos si te roban el equipo.' }
}

Invoke-Comprobacion 'Arranque seguro' {
    try {
        if (Confirm-SecureBootUEFI -ErrorAction Stop) { Add-Resultado 'Hardware y cifrado' 'Arranque seguro (Secure Boot) activado' Cumple -Peso 2 }
        else { Add-Resultado 'Hardware y cifrado' 'Arranque seguro desactivado' NoCumple -Peso 2 -Recomendacion 'Actívalo en la configuración UEFI/BIOS. Protege contra bootkits.' }
    } catch {
        Add-Resultado 'Hardware y cifrado' 'Arranque seguro no disponible (BIOS heredado)' Aviso -Peso 2 -Recomendacion 'Si el equipo lo admite, cambia a modo UEFI con Secure Boot.'
    }
}

Invoke-Comprobacion 'TPM' {
    $t = Get-Tpm -ErrorAction Stop
    if ($t.TpmPresent -and $t.TpmReady) { Add-Resultado 'Hardware y cifrado' 'Chip TPM presente y listo' Cumple -Peso 1 }
    elseif ($t.TpmPresent) { Add-Resultado 'Hardware y cifrado' 'Chip TPM presente pero no preparado' Aviso -Peso 1 -Recomendacion 'Ejecuta tpm.msc para prepararlo.' }
    else { Add-Resultado 'Hardware y cifrado' 'No hay chip TPM' Aviso -Peso 1 }
}

Invoke-Comprobacion 'Integridad de memoria' {
    $dg = Get-CimInstance -Namespace 'root/Microsoft/Windows/DeviceGuard' -ClassName Win32_DeviceGuard -ErrorAction Stop
    $srv = @($dg.SecurityServicesRunning)
    if ($srv -contains 2) { Add-Resultado 'Hardware y cifrado' 'Integridad de memoria (HVCI) activa' Cumple -Peso 2 }
    else { Add-Resultado 'Hardware y cifrado' 'Integridad de memoria (HVCI) desactivada' Aviso -Peso 2 -Recomendacion 'Seguridad de Windows > Seguridad del dispositivo > Aislamiento del núcleo > Integridad de memoria.' }
    if ($srv -contains 1) { Add-Resultado 'Hardware y cifrado' 'Credential Guard en ejecución' Info -Peso 0 }
}

# ---------------------------------------------------------------------------
#  5. Cuentas
# ---------------------------------------------------------------------------
Invoke-Comprobacion 'Administradores' {
    $adm = @(Get-MiembrosAdministradores)
    $det = $adm -join ', '
    if ($adm.Count -le 2) { Add-Resultado 'Cuentas' "$($adm.Count) cuentas con permisos de administrador" Info -Peso 0 -Detalle $det }
    else { Add-Resultado 'Cuentas' "$($adm.Count) cuentas con permisos de administrador" Aviso -Peso 2 -Detalle $det -Recomendacion 'Deja solo las imprescindibles. Para el uso diario es más seguro una cuenta estándar.' }
}

Invoke-Comprobacion 'Cuentas sin contraseña' {
    $sin = @(Get-LocalUser -ErrorAction Stop | Where-Object { $_.Enabled -and -not $_.PasswordRequired })
    if ($sin.Count -eq 0) { Add-Resultado 'Cuentas' 'Todas las cuentas locales activas requieren contraseña' Cumple -Peso 2 }
    else { Add-Resultado 'Cuentas' 'Cuentas locales activas que no requieren contraseña' Aviso -Peso 2 -Detalle (($sin.Name) -join ', ') -Recomendacion 'Asígnales contraseña o desactívalas.' }
}

Invoke-Comprobacion 'Inicio de sesión automático' {
    $wl = 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Winlogon'
    $auto = Get-ValorRegistro $wl 'AutoAdminLogon'
    $clave = Get-ValorRegistro $wl 'DefaultPassword'
    if ("$auto" -eq '1' -and $clave) { Add-Resultado 'Cuentas' 'Inicio de sesión automático con contraseña guardada en texto claro' NoCumple -Peso 3 -Recomendacion 'Desactívalo (netplwiz) y elimina el valor DefaultPassword de Winlogon.' }
    elseif ("$auto" -eq '1') { Add-Resultado 'Cuentas' 'Inicio de sesión automático activado' Aviso -Peso 2 -Recomendacion 'Cualquiera con acceso físico entra sin contraseña.' }
    else { Add-Resultado 'Cuentas' 'Sin inicio de sesión automático' Cumple -Peso 2 }
}

Invoke-Comprobacion 'Nivel de UAC' {
    $v = Get-ValorRegistro 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Policies\System' 'ConsentPromptBehaviorAdmin'
    if ("$v" -eq '0') { Add-Resultado 'Cuentas' 'UAC eleva sin preguntar a los administradores' NoCumple -Peso 3 -Recomendacion 'Sube el control de cuentas de usuario al menos al nivel predeterminado.' }
}

# ---------------------------------------------------------------------------
#  6. Red
# ---------------------------------------------------------------------------
Invoke-Comprobacion 'Puertos abiertos' {
    $riesgo = @{ 21 = 'FTP'; 22 = 'SSH'; 23 = 'Telnet'; 1433 = 'SQL Server'; 3306 = 'MySQL'; 3389 = 'Escritorio remoto'; 5432 = 'PostgreSQL'
                 5900 = 'VNC'; 5901 = 'VNC'; 5985 = 'WinRM'; 5986 = 'WinRM'; 6379 = 'Redis'; 27017 = 'MongoDB' }
    $exp = @(Get-PuertosEscucha -SoloExpuestos)
    $peligrosos = @($exp | Where-Object { $riesgo.ContainsKey($_.Puerto) })
    $lista = ($exp | ForEach-Object { "$($_.Puerto) ($($_.Proceso))" } | Select-Object -Unique) -join ', '
    if ($peligrosos.Count -gt 0) {
        $det = ($peligrosos | ForEach-Object { "$($_.Puerto) $($riesgo[$_.Puerto]) - $($_.Proceso)" } | Select-Object -Unique) -join '; '
        Add-Resultado 'Red' 'Servicios de acceso remoto o bases de datos escuchando en la red' Aviso -Peso 3 -Detalle $det -Recomendacion 'Desactiva los que no uses o limítalos con el firewall.'
    } else {
        Add-Resultado 'Red' 'Ningún servicio de alto riesgo expuesto a la red' Cumple -Peso 3
    }
    Add-Resultado 'Red' "$(@($exp | Select-Object Puerto -Unique).Count) puertos TCP a la escucha en la red" Info -Peso 0 -Detalle $lista
}

Invoke-Comprobacion 'Carpetas compartidas' {
    $todos = (New-Object Security.Principal.SecurityIdentifier 'S-1-1-0').Translate([Security.Principal.NTAccount]).Value
    $shares = @(Get-SmbShare -ErrorAction Stop | Where-Object { -not $_.Special -and $_.Name -notmatch '\$$' })
    if ($shares.Count -eq 0) { Add-Resultado 'Red' 'No hay carpetas compartidas' Cumple -Peso 2; return }
    $abiertas = @($shares | Where-Object { Get-SmbShareAccess -Name $_.Name -ErrorAction SilentlyContinue | Where-Object { $_.AccountName -eq $todos -and "$($_.AccessControlType)" -eq 'Allow' } })
    $det = ($shares | ForEach-Object { "$($_.Name) -> $($_.Path)" }) -join '; '
    if ($abiertas.Count -gt 0) { Add-Resultado 'Red' "Carpetas compartidas con '$todos'" Aviso -Peso 2 -Detalle (($abiertas.Name) -join ', ') -Recomendacion 'Limita el acceso a usuarios concretos.' }
    else { Add-Resultado 'Red' "$($shares.Count) carpetas compartidas" Info -Peso 0 -Detalle $det }
}

Invoke-Comprobacion 'Archivo hosts' {
    $h = Join-Path $env:SystemRoot 'System32\drivers\etc\hosts'
    $lineas = @(Get-Content -LiteralPath $h -ErrorAction Stop | Where-Object { $_ -match '^\s*[^#\s]' -and $_ -notmatch '^\s*(127\.0\.0\.1|::1)\s+localhost\s*$' })
    if ($lineas.Count -eq 0) { Add-Resultado 'Red' 'Archivo hosts sin modificaciones' Cumple -Peso 2 }
    else { Add-Resultado 'Red' "Archivo hosts con $($lineas.Count) entradas" Aviso -Peso 2 -Detalle (($lineas | Select-Object -First 15) -join '; ') -Recomendacion 'Comprueba que las has añadido tú: el malware las usa para redirigir webs de bancos o bloquear antivirus.' }
}

Invoke-Comprobacion 'Proxy' {
    $is = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings'
    if (Test-EsSistema) { return }
    $proxy = Get-ValorRegistro $is 'ProxyEnable'
    $pac = Get-ValorRegistro $is 'AutoConfigURL'
    if ("$proxy" -eq '1' -or $pac) { Add-Resultado 'Red' 'Hay un proxy configurado' Aviso -Peso 1 -Detalle "$(Get-ValorRegistro $is 'ProxyServer') $pac" -Recomendacion 'Si no lo configuraste tú, podría estar interceptando tu tráfico.' }
}

# ---------------------------------------------------------------------------
#  7. Persistencia (programas que arrancan solos)
# ---------------------------------------------------------------------------
Invoke-Comprobacion 'Inicio automático' {
    $items = @(Get-ElementosInicio)
    $sosp = @(foreach ($i in $items) {
            $motivo = Test-ComandoSospechoso $i.Comando
            if (-not $motivo -and (Test-RutaUsuario $i.Ruta)) {
                $f = Get-FirmaArchivo $i.Ruta
                if ($f.Existe -and -not $f.Firmado) { $motivo = 'Ejecutable sin firma en carpeta de usuario' }
            }
            if ($motivo) { "$($i.Nombre): $motivo [$($i.Comando)]" }
        })
    if ($sosp.Count -gt 0) { Add-Resultado 'Persistencia' 'Programas de inicio sospechosos' NoCumple -Peso 4 -Detalle ($sosp -join ' | ') -Recomendacion 'Analízalos con la opción 3 del menú y elimínalos si no los reconoces.' }
    else { Add-Resultado 'Persistencia' 'Sin programas de inicio sospechosos' Cumple -Peso 4 }
    Add-Resultado 'Persistencia' "$($items.Count) programas arrancan con Windows" Info -Peso 0 -Detalle (($items | ForEach-Object { $_.Nombre }) -join ', ')
}

Invoke-Comprobacion 'Tareas programadas' {
    $sosp = @(Get-TareasProgramadas -IncluirMicrosoft | ForEach-Object {
            $m = Test-ComandoSospechoso $_.Comando
            if ($m) { "$($_.Tarea): $m" }
        })
    if ($sosp.Count -gt 0) { Add-Resultado 'Persistencia' 'Tareas programadas sospechosas' NoCumple -Peso 4 -Detalle ($sosp -join ' | ') -Recomendacion 'Revísalas en el Programador de tareas (taskschd.msc).' }
    else { Add-Resultado 'Persistencia' 'Sin tareas programadas sospechosas' Cumple -Peso 4 }
}

Invoke-Comprobacion 'Suscripciones WMI' {
    $cons = @()
    foreach ($cl in @('CommandLineEventConsumer', 'ActiveScriptEventConsumer')) {
        $cons += @(Get-CimInstance -Namespace 'root/subscription' -ClassName $cl -ErrorAction SilentlyContinue)
    }
    if ($cons.Count -eq 0) { Add-Resultado 'Persistencia' 'Sin consumidores WMI persistentes' Cumple -Peso 3 }
    else { Add-Resultado 'Persistencia' 'Consumidores WMI que ejecutan comandos' NoCumple -Peso 3 -Detalle (($cons | ForEach-Object { "$($_.Name): $($_.CommandLineTemplate)$($_.ScriptText)" }) -join ' | ') -Recomendacion 'Técnica habitual de malware avanzado. Analiza el equipo a fondo.' }
}

# ---------------------------------------------------------------------------
#  8. Copias de seguridad y otros
# ---------------------------------------------------------------------------
Invoke-Comprobacion 'Puntos de restauración' {
    $rp = @(Get-ComputerRestorePoint -ErrorAction SilentlyContinue)
    $recientes = @($rp | Where-Object { $_.ConvertToDateTime($_.CreationTime) -gt (Get-Date).AddDays(-30) })
    if ($recientes.Count -gt 0) { Add-Resultado 'Copias de seguridad' 'Hay puntos de restauración recientes' Cumple -Peso 1 }
    else { Add-Resultado 'Copias de seguridad' 'Sin puntos de restauración en los últimos 30 días' Aviso -Peso 1 -Recomendacion 'Activa Protección del sistema en la unidad C: (sysdm.cpl > Protección del sistema).' }
    Add-Resultado 'Copias de seguridad' 'Copia de seguridad de tus archivos' Info -Peso 0 -Recomendacion 'Guardián no puede verificarlo: mantén una copia en un disco externo desconectado o en la nube (regla 3-2-1). Es la mejor defensa contra el ransomware.'
}

Invoke-Comprobacion 'Directiva de ejecución' {
    $p = "$(Get-ExecutionPolicy -Scope LocalMachine)"
    if ($p -in @('Unrestricted', 'Bypass')) { Add-Resultado 'Ejecución' "Directiva de ejecución de PowerShell del equipo: $p" Aviso -Peso 1 -Recomendacion 'Usa RemoteSigned: Set-ExecutionPolicy RemoteSigned -Scope LocalMachine' }
}

# ---------------------------------------------------------------------------
#  Puntuación
# ---------------------------------------------------------------------------
$total = 0.0; $obtenido = 0.0
foreach ($r in $resultados) {
    switch ($r.Estado) {
        'Cumple'   { $total += $r.Peso; $obtenido += $r.Peso }
        'NoCumple' { $total += $r.Peso }
        'Aviso'    { $total += $r.Peso; $obtenido += $r.Peso / 2 }
    }
}
$puntos = if ($total -gt 0) { [int][Math]::Round(100 * $obtenido / $total) } else { 0 }
$nota = switch ($puntos) { { $_ -ge 90 } { 'A'; break } { $_ -ge 80 } { 'B'; break } { $_ -ge 65 } { 'C'; break } { $_ -ge 50 } { 'D'; break } default { 'F' } }
$color = switch ($nota) { 'A' { '#1f9d55' } 'B' { '#5aa02c' } 'C' { '#d4a017' } 'D' { '#e07b00' } default { '#c0392b' } }

$cuenta = @{}
foreach ($e in 'Cumple', 'NoCumple', 'Aviso', 'Info', 'NoAplica', 'Error') { $cuenta[$e] = @($resultados | Where-Object { $_.Estado -eq $e }).Count }

# ---------------------------------------------------------------------------
#  Consola
# ---------------------------------------------------------------------------
if (-not $Silencioso) {
    foreach ($g in ($resultados | Group-Object Categoria)) {
        Write-Estado -Tipo Titulo -Texto $g.Name
        foreach ($r in $g.Group) {
            $tipo = switch ($r.Estado) { 'Cumple' { 'OK' } 'NoCumple' { 'Riesgo' } 'Aviso' { 'Aviso' } 'NoAplica' { 'NoAplica' } 'Error' { 'Aviso' } default { 'Info' } }
            $txt = $r.Descripcion
            if ($r.Estado -eq 'Error') { $txt = "$txt (no se pudo comprobar: $($r.Detalle))" }
            Write-Estado -Tipo $tipo -Texto $txt
        }
    }
    Write-Host ''
    Write-Host ('  PUNTUACIÓN: {0}/100  (nota {1})' -f $puntos, $nota) -ForegroundColor White -BackgroundColor DarkBlue
    Write-Host ('  {0} correctas, {1} a corregir, {2} avisos' -f $cuenta['Cumple'], $cuenta['NoCumple'], $cuenta['Aviso'])
}

# ---------------------------------------------------------------------------
#  Informe HTML
# ---------------------------------------------------------------------------
$fecha = Get-Date
$sello = $fecha.ToString('yyyyMMdd_HHmmss')
$rutaHtml = Join-Path (Join-Path $datos 'informes') "auditoria_$sello.html"
$rutaJson = Join-Path (Join-Path $datos 'informes') "auditoria_$sello.json"

$etiquetas = @{ Cumple = 'Correcto'; NoCumple = 'Corregir'; Aviso = 'Revisar'; Info = 'Info'; NoAplica = 'No aplica'; Error = 'Error' }
$sb = New-Object System.Text.StringBuilder
$orden = @{ NoCumple = 0; Aviso = 1; Error = 2; Cumple = 3; Info = 4; NoAplica = 5 }
foreach ($g in ($resultados | Group-Object Categoria)) {
    [void]$sb.AppendLine("<h2>$(ConvertTo-Html5Texto $g.Name)</h2><table><thead><tr><th>Estado</th><th>Comprobación</th><th>Detalle y recomendación</th></tr></thead><tbody>")
    foreach ($r in ($g.Group | Sort-Object { $orden[$_.Estado] })) {
        $det = ''
        if ($r.Detalle) { $det += "<div class='det'>$(ConvertTo-Html5Texto $r.Detalle)</div>" }
        if ($r.Recomendacion) { $det += "<div class='rec'>$(ConvertTo-Html5Texto $r.Recomendacion)</div>" }
        $niv = ''
        if ($r.Nivel) { $niv = " <span class='niv'>$(ConvertTo-Html5Texto $r.Nivel)</span>" }
        [void]$sb.AppendLine("<tr><td><span class='b $($r.Estado)'>$($etiquetas[$r.Estado])</span></td><td>$(ConvertTo-Html5Texto $r.Descripcion)$niv</td><td>$det</td></tr>")
    }
    [void]$sb.AppendLine('</tbody></table>')
}

$equipo = ConvertTo-Html5Texto $env:COMPUTERNAME
$html = @"
<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Auditoría de seguridad - $equipo</title>
<style>
:root{color-scheme:light dark;--fondo:#f6f7f9;--carta:#fff;--texto:#1d2330;--suave:#5b6474;--borde:#e2e5ea}
@media (prefers-color-scheme:dark){:root{--fondo:#15181e;--carta:#1e222a;--texto:#e6e9ef;--suave:#9aa3b2;--borde:#2f3541}}
*{box-sizing:border-box}body{margin:0;font:15px/1.5 "Segoe UI",system-ui,sans-serif;background:var(--fondo);color:var(--texto)}
main{max-width:1100px;margin:0 auto;padding:32px 20px 60px}
header{display:flex;gap:28px;align-items:center;flex-wrap:wrap;background:var(--carta);border:1px solid var(--borde);border-radius:14px;padding:24px 28px}
.nota{width:118px;height:118px;border-radius:50%;display:grid;place-items:center;color:#fff;background:$color;flex:none}
.nota b{font-size:46px;line-height:1}.nota small{display:block;text-align:center;font-size:13px;opacity:.9}
h1{margin:0 0 4px;font-size:24px}.sub{color:var(--suave)}
.res{display:flex;gap:10px;flex-wrap:wrap;margin-top:12px}.res span{border:1px solid var(--borde);border-radius:8px;padding:4px 10px;font-size:13px}
h2{margin:34px 0 10px;font-size:18px}
table{width:100%;border-collapse:collapse;background:var(--carta);border:1px solid var(--borde);border-radius:12px;overflow:hidden}
th,td{text-align:left;padding:10px 14px;border-bottom:1px solid var(--borde);vertical-align:top}th{font-size:12px;text-transform:uppercase;letter-spacing:.04em;color:var(--suave)}
tr:last-child td{border-bottom:0}td:first-child{width:110px}td:nth-child(2){width:42%}
.b{display:inline-block;font-size:12px;font-weight:600;border-radius:999px;padding:2px 10px;color:#fff}
.Cumple{background:#1f9d55}.NoCumple{background:#c0392b}.Aviso{background:#d68910}.Info{background:#5b6b82}.NoAplica{background:#8a919c}.Error{background:#7d3c98}
.niv{font-size:11px;color:var(--suave);border:1px solid var(--borde);border-radius:6px;padding:0 6px;margin-left:6px}
.det{color:var(--suave);font-size:13px;word-break:break-word}.rec{font-size:13px;margin-top:4px}
footer{margin-top:30px;color:var(--suave);font-size:13px}
</style></head><body><main>
<header><div class="nota"><div><b>$nota</b><small>$puntos/100</small></div></div>
<div><h1>Auditoría de seguridad de $equipo</h1>
<div class="sub">$(ConvertTo-Html5Texto $fecha.ToString('dddd, dd \de MMMM \de yyyy, HH:mm'))</div>
<div class="res"><span>Correctas: $($cuenta['Cumple'])</span><span>A corregir: $($cuenta['NoCumple'])</span><span>Revisar: $($cuenta['Aviso'])</span><span>No aplica: $($cuenta['NoAplica'])</span></div></div></header>
$($sb.ToString())
<footer>Generado por Guardián de Seguridad. Las medidas marcadas "Corregir" con nivel Básico/Recomendado/Estricto se aplican desde la opción "Endurecer el sistema", que guarda un respaldo para poder deshacerlas.</footer>
</main></body></html>
"@
[IO.File]::WriteAllText($rutaHtml, $html, (New-Object Text.UTF8Encoding $true))

[pscustomobject]@{
    Fecha      = $fecha.ToString('o')
    Equipo     = $env:COMPUTERNAME
    Puntuacion = $puntos
    Nota       = $nota
    Resultados = $resultados
} | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $rutaJson -Encoding UTF8

Write-RegistroGuardian "Auditoría completada: $puntos/100 ($nota). Informe: $rutaHtml"

if (-not $Silencioso) { Write-Host ''; Write-Estado -Tipo Info -Texto "Informe guardado en $rutaHtml" }
if (-not $SinAbrir -and -not (Test-EsSistema)) { Start-Process $rutaHtml }

[pscustomobject]@{ Puntuacion = $puntos; Nota = $nota; Informe = $rutaHtml }
