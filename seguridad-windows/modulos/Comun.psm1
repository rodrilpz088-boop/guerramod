#Requires -Version 5.1
<#
    Guardián de Seguridad para Windows
    Módulo común: utilidades, inventario del sistema y catálogo de medidas de seguridad.

    Cada medida del catálogo sabe:
      - comprobar si el equipo ya la cumple,
      - guardar el estado actual (respaldo),
      - aplicarse,
      - deshacerse a partir del respaldo.
    Así la auditoría y el endurecimiento usan exactamente las mismas reglas.
#>

$script:Raiz = Split-Path -Parent $PSScriptRoot
$script:CacheFirmas = @{}

# ---------------------------------------------------------------------------
#  Utilidades generales
# ---------------------------------------------------------------------------

function Get-GuardianRaiz { return $script:Raiz }

function Get-GuardianDatos {
    $d = Join-Path $env:ProgramData 'GuardianSeguridad'
    foreach ($s in @('informes', 'registros', 'respaldos')) {
        $p = Join-Path $d $s
        if (-not (Test-Path -LiteralPath $p)) { New-Item -ItemType Directory -Path $p -Force | Out-Null }
    }
    return $d
}

function Test-EsAdministrador {
    $id = [Security.Principal.WindowsIdentity]::GetCurrent()
    return (New-Object Security.Principal.WindowsPrincipal $id).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}

function Test-EsSistema {
    return [Security.Principal.WindowsIdentity]::GetCurrent().IsSystem
}

function Assert-Administrador {
    if (-not (Test-EsAdministrador)) {
        throw 'Esta función necesita permisos de administrador. Usa Iniciar.bat o abre PowerShell con "Ejecutar como administrador".'
    }
}

function Get-GuardianConfig {
    $ruta = Join-Path $script:Raiz 'config.json'
    $cfg = $null
    if (Test-Path -LiteralPath $ruta) {
        try { $cfg = Get-Content -LiteralPath $ruta -Raw -Encoding UTF8 | ConvertFrom-Json }
        catch { Write-Warning "config.json no es válido ($($_.Exception.Message)). Se usan valores por defecto." }
    }
    if (-not $cfg) { $cfg = [pscustomobject]@{} }
    $defecto = @{
        Nivel   = 'Recomendado'
        ModoASR = 'Bloquear'
        Excluir = @()
        Monitor = [pscustomobject]@{
            IntervaloSegundos        = 60
            UmbralInicioFallido      = 5
            VentanaMinutos           = 5
            Notificaciones           = $true
            SeveridadMinimaNotificar = 'Media'
            Webhook                  = ''
        }
    }
    foreach ($k in $defecto.Keys) {
        if (-not $cfg.PSObject.Properties[$k]) { $cfg | Add-Member -NotePropertyName $k -NotePropertyValue $defecto[$k] }
    }
    foreach ($p in $defecto.Monitor.PSObject.Properties) {
        if (-not $cfg.Monitor.PSObject.Properties[$p.Name]) { $cfg.Monitor | Add-Member -NotePropertyName $p.Name -NotePropertyValue $p.Value }
    }
    if ($null -eq $cfg.Excluir) { $cfg.Excluir = @() }
    return $cfg
}

function Write-Estado {
    param(
        [Parameter(Mandatory)][AllowEmptyString()][string]$Texto,
        [ValidateSet('OK', 'Aviso', 'Riesgo', 'Info', 'Titulo', 'NoAplica')][string]$Tipo = 'Info'
    )
    switch ($Tipo) {
        'OK'       { Write-Host '  [ OK ] ' -ForegroundColor Green -NoNewline; Write-Host $Texto }
        'Aviso'    { Write-Host '  [ !! ] ' -ForegroundColor Yellow -NoNewline; Write-Host $Texto }
        'Riesgo'   { Write-Host '  [ XX ] ' -ForegroundColor Red -NoNewline; Write-Host $Texto }
        'NoAplica' { Write-Host '  [ -- ] ' -ForegroundColor DarkGray -NoNewline; Write-Host $Texto -ForegroundColor DarkGray }
        'Titulo'   { Write-Host ''; Write-Host "=== $Texto ===" -ForegroundColor Cyan }
        default    { Write-Host '  [ .. ] ' -ForegroundColor Gray -NoNewline; Write-Host $Texto }
    }
}

function Write-RegistroGuardian {
    param([Parameter(Mandatory)][string]$Mensaje, [string]$Archivo = 'guardian.log')
    try {
        $ruta = Join-Path (Join-Path (Get-GuardianDatos) 'registros') $Archivo
        Add-Content -LiteralPath $ruta -Value ('{0:yyyy-MM-dd HH:mm:ss}  {1}' -f (Get-Date), $Mensaje) -Encoding UTF8
    } catch { }
}

function ConvertTo-Html5Texto {
    param([AllowNull()]$Texto)
    if ($null -eq $Texto) { return '' }
    return [System.Net.WebUtility]::HtmlEncode([string]$Texto)
}

# ---------------------------------------------------------------------------
#  Registro de Windows
# ---------------------------------------------------------------------------

function Get-ValorRegistro {
    param([Parameter(Mandatory)][string]$Ruta, [Parameter(Mandatory)][string]$Nombre)
    try {
        if (-not (Test-Path -LiteralPath $Ruta)) { return $null }
        $k = Get-Item -LiteralPath $Ruta -ErrorAction Stop
        if ($k.GetValueNames() -notcontains $Nombre) { return $null }
        return $k.GetValue($Nombre, $null, 'DoNotExpandEnvironmentNames')
    } catch { return $null }
}

function Set-ValorRegistro {
    param([Parameter(Mandatory)][string]$Ruta, [Parameter(Mandatory)][string]$Nombre, $Valor, [string]$Tipo = 'DWord')
    if (-not (Test-Path -LiteralPath $Ruta)) { New-Item -Path $Ruta -Force | Out-Null }
    New-ItemProperty -LiteralPath $Ruta -Name $Nombre -Value $Valor -PropertyType $Tipo -Force | Out-Null
}

# ---------------------------------------------------------------------------
#  Microsoft Defender
# ---------------------------------------------------------------------------

$script:MapaDefender = @{
    PUAProtection                = @('Disabled', 'Enabled', 'AuditMode')
    MAPSReporting                = @('Disabled', 'Basic', 'Advanced')
    SubmitSamplesConsent         = @('AlwaysPrompt', 'SendSafeSamples', 'NeverSend', 'SendAllSamples')
    EnableNetworkProtection      = @('Disabled', 'Enabled', 'AuditMode')
    EnableControlledFolderAccess = @('Disabled', 'Enabled', 'AuditMode', 'BlockDiskModificationOnly', 'AuditDiskModificationOnly')
}
$script:MapaAccionASR = @{ 0 = 'Disabled'; 1 = 'Enabled'; 2 = 'AuditMode'; 6 = 'Warn' }

$script:ReglasASR = [ordered]@{
    'BE9BA2D9-53EA-4CDC-84E5-9B1EEEE46550' = 'Bloquear ejecutables recibidos por correo y webmail'
    'D4F940AB-401B-4EFC-AADC-AD5F3C50688A' = 'Impedir que Office cree procesos hijos'
    '3B576869-A4EC-4529-8536-B80A7769E899' = 'Impedir que Office cree contenido ejecutable'
    '75668C1F-73B5-4CF0-BB93-3ECF5CB7CC84' = 'Impedir que Office inyecte código en otros procesos'
    '26190899-1602-49E8-8B27-EB1D0A1CE869' = 'Impedir que Outlook cree procesos hijos'
    '92E97FA1-2EDF-4476-BDD6-9DD0B4DDDC7B' = 'Bloquear llamadas a la API Win32 desde macros'
    'D3E037E1-3EB8-44C8-A917-57927947596D' = 'Impedir que JavaScript/VBScript lancen ejecutables descargados'
    '5BEB7EFE-FD9A-4556-801D-275E5FFC04CC' = 'Bloquear scripts ofuscados'
    '9E6C4E1F-7D60-472F-BA1A-A39EF669E4B2' = 'Bloquear el robo de credenciales de LSASS'
    'E6DB77E5-3DF2-4CF1-B95A-636979351E5B' = 'Bloquear persistencia mediante suscripciones WMI'
    'B2B3F03D-6A65-4F7B-A9C7-1C7EF74A9BA4' = 'Bloquear procesos sin firma que se ejecutan desde USB'
    'C1DB55AB-C21A-4637-BB3F-A12568109D35' = 'Protección avanzada contra ransomware'
    '56A863A9-875E-4185-98A7-B882C64B5CE5' = 'Bloquear controladores firmados vulnerables'
    '7674BA52-37EB-4A4F-A9A1-F0F9A1619A2C' = 'Impedir que Adobe Reader cree procesos hijos'
}

function Get-ReglasASR { return $script:ReglasASR }

function Test-DefenderActivo {
    try { $s = Get-MpComputerStatus -ErrorAction Stop } catch { return $false }
    if ($s.PSObject.Properties['AMRunningMode'] -and $s.AMRunningMode) { return ($s.AMRunningMode -eq 'Normal') }
    return [bool]$s.AntivirusEnabled
}

function Set-PreferenciaDefender {
    param([Parameter(Mandatory)][string]$Propiedad, [Parameter(Mandatory)]$Valor)
    $v = $Valor
    if ($script:MapaDefender.ContainsKey($Propiedad)) { $v = $script:MapaDefender[$Propiedad][[int]$Valor] }
    elseif ($Propiedad -like 'Disable*') { $v = [bool][int]$Valor }
    $p = @{ $Propiedad = $v; ErrorAction = 'Stop' }
    Set-MpPreference @p
}

# ---------------------------------------------------------------------------
#  Inventario: inicio automático, tareas, puertos, administradores, firmas
# ---------------------------------------------------------------------------

function Resolve-RutaComando {
    param([AllowNull()][string]$Comando)
    if ([string]::IsNullOrWhiteSpace($Comando)) { return $null }
    $c = [Environment]::ExpandEnvironmentVariables($Comando.Trim())
    $c = $c -replace '^\\\?\?\\', ''
    if ($c -match '^\\SystemRoot\\') { $c = $c -replace '^\\SystemRoot', $env:SystemRoot }
    elseif ($c -match '^(System32|SysWOW64)\\') { $c = "$env:SystemRoot\$c" }

    if ($c -match '^"([^"]+)"') { $r = $Matches[1] }
    elseif ($c -match '^(.+?\.(exe|com|bat|cmd|ps1|vbs|vbe|js|jse|wsf|hta|dll|scr|cpl|msc|lnk|sys))(\s|,|$)') { $r = $Matches[1] }
    else { $r = ($c -split '\s+')[0] }

    if ($r -and $r -notmatch '\\') {
        $cmd = Get-Command $r -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($cmd) { $r = $cmd.Source }
    }
    return $r
}

function Test-RutaUsuario {
    param([AllowNull()][string]$Ruta)
    if (-not $Ruta) { return $false }
    return ($Ruta -match '\\AppData\\|\\Temp\\|\\Users\\Public\\|\\Downloads\\|\\Descargas\\|\\\$Recycle\.Bin\\|^[A-Z]:\\ProgramData\\[^\\]+$|^[A-Z]:\\Users\\[^\\]+\\[^\\]+$')
}

function Test-ComandoSospechoso {
    <# Devuelve un motivo legible si el comando parece malicioso, o $null. #>
    param([AllowNull()][string]$Comando)
    if ([string]::IsNullOrWhiteSpace($Comando)) { return $null }
    $c = $Comando
    $reglas = @(
        @{ P = '(powershell|pwsh).*\s-(e|ec|en|enc|enco|encodedcommand)\s+[A-Za-z0-9+/=]{20,}'; M = 'PowerShell con comando codificado (Base64)' }
        @{ P = '(powershell|pwsh).*(downloadstring|downloadfile|downloaddata|invoke-webrequest|\biwr\b|start-bitstransfer|net\.webclient)'; M = 'PowerShell que descarga contenido de Internet' }
        @{ P = '(powershell|pwsh).*(\biex\b|invoke-expression|frombase64string)'; M = 'PowerShell que ejecuta código dinámico' }
        @{ P = '(powershell|pwsh).*-w(indowstyle)?\s+h(idden)?\b.*-(nop|noprofile)'; M = 'PowerShell oculto y sin perfil' }
        @{ P = 'mshta(\.exe)?["\s]+(https?:|javascript:|vbscript:)'; M = 'mshta ejecutando código remoto o embebido' }
        @{ P = 'regsvr32.*/i:\s*https?:'; M = 'regsvr32 cargando un script remoto' }
        @{ P = 'rundll32.*(javascript:|https?:|mshtml,RunHTMLApplication)'; M = 'rundll32 ejecutando script o URL' }
        @{ P = 'certutil.*(-urlcache|-decode|-decodehex)'; M = 'certutil usado para descargar o decodificar' }
        @{ P = 'bitsadmin.*(/transfer|/addfile)'; M = 'bitsadmin descargando archivos' }
        @{ P = '(wscript|cscript)(\.exe)?.*\\(AppData|Temp|Users\\Public)\\'; M = 'Script de Windows en carpeta de usuario o temporal' }
        @{ P = '\\(AppData\\Local\\Temp|Windows\\Temp)\\[^\\]+\.(exe|dll|scr|bat|cmd|ps1|vbs|js)'; M = 'Se ejecuta desde una carpeta temporal' }
        @{ P = 'cmd(\.exe)?\s+/[ck].*(https?://|powershell)'; M = 'cmd lanzando PowerShell o una URL' }
    )
    foreach ($r in $reglas) { if ($c -match $r.P) { return $r.M } }
    return $null
}

function Get-FirmaArchivo {
    param([AllowNull()][string]$Ruta)
    if (-not $Ruta) { return [pscustomobject]@{ Existe = $false; Firmado = $false; Estado = 'SinRuta'; Firmante = '' } }
    if ($script:CacheFirmas.ContainsKey($Ruta)) { return $script:CacheFirmas[$Ruta] }
    $r = [pscustomobject]@{ Existe = $false; Firmado = $false; Estado = 'NoExiste'; Firmante = '' }
    if (Test-Path -LiteralPath $Ruta -PathType Leaf) {
        $r.Existe = $true
        try {
            $s = Get-AuthenticodeSignature -LiteralPath $Ruta -ErrorAction Stop
            $r.Estado = "$($s.Status)"
            $r.Firmado = ($s.Status -eq 'Valid')
            if ($s.SignerCertificate) {
                $sub = $s.SignerCertificate.Subject
                if ($sub -match 'CN="?([^,"]+)') { $r.Firmante = $Matches[1] } else { $r.Firmante = $sub }
            }
        } catch { $r.Estado = 'Error' }
    }
    $script:CacheFirmas[$Ruta] = $r
    return $r
}

function Get-ElementosInicio {
    $res = New-Object System.Collections.Generic.List[object]
    $claves = @(
        'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Run'
        'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\RunOnce'
        'HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Run'
        'HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\RunOnce'
    )
    $sids = Get-ChildItem -Path 'Registry::HKEY_USERS' -ErrorAction SilentlyContinue |
        Where-Object { $_.PSChildName -match '^S-1-5-21-[\d-]+$' } | ForEach-Object { $_.PSChildName }
    foreach ($sid in @($sids)) {
        $claves += "Registry::HKEY_USERS\$sid\Software\Microsoft\Windows\CurrentVersion\Run"
        $claves += "Registry::HKEY_USERS\$sid\Software\Microsoft\Windows\CurrentVersion\RunOnce"
    }
    foreach ($k in $claves) {
        if (-not (Test-Path -LiteralPath $k)) { continue }
        $item = Get-Item -LiteralPath $k -ErrorAction SilentlyContinue
        if (-not $item) { continue }
        foreach ($n in $item.GetValueNames()) {
            if (-not $n) { continue }
            $v = "$($item.GetValue($n))"
            $res.Add([pscustomobject]@{
                    Ubicacion = ($k -replace '^Registry::', '')
                    Nombre    = $n
                    Comando   = $v
                    Ruta      = (Resolve-RutaComando $v)
                })
        }
    }

    $carpetas = @(Join-Path $env:ProgramData 'Microsoft\Windows\Start Menu\Programs\StartUp')
    Get-ChildItem -Path (Join-Path $env:SystemDrive 'Users') -Directory -ErrorAction SilentlyContinue | ForEach-Object {
        $carpetas += Join-Path $_.FullName 'AppData\Roaming\Microsoft\Windows\Start Menu\Programs\Startup'
    }
    $shell = $null
    try { $shell = New-Object -ComObject WScript.Shell } catch { }
    foreach ($c in $carpetas) {
        if (-not (Test-Path -LiteralPath $c)) { continue }
        Get-ChildItem -LiteralPath $c -File -Force -ErrorAction SilentlyContinue | Where-Object { $_.Name -ne 'desktop.ini' } | ForEach-Object {
            $destino = $_.FullName
            if ($_.Extension -eq '.lnk' -and $shell) {
                try { $l = $shell.CreateShortcut($_.FullName); $destino = ("$($l.TargetPath) $($l.Arguments)").Trim() } catch { }
            }
            $res.Add([pscustomobject]@{ Ubicacion = $c; Nombre = $_.Name; Comando = $destino; Ruta = (Resolve-RutaComando $destino) })
        }
    }
    return $res
}

function Get-TareasProgramadas {
    param([switch]$IncluirMicrosoft)
    Get-ScheduledTask -ErrorAction SilentlyContinue |
        Where-Object { $IncluirMicrosoft -or $_.TaskPath -notlike '\Microsoft\*' } |
        ForEach-Object {
            $t = $_
            foreach ($ac in @($t.Actions)) {
                if ($ac -and $ac.PSObject.Properties['Execute'] -and $ac.Execute) {
                    [pscustomobject]@{
                        Tarea   = "$($t.TaskPath)$($t.TaskName)"
                        Estado  = "$($t.State)"
                        Comando = ("$($ac.Execute) $($ac.Arguments)").Trim()
                        Ruta    = (Resolve-RutaComando $ac.Execute)
                        Autor   = $t.Author
                    }
                }
            }
        }
}

function Get-PuertosEscucha {
    param([switch]$SoloExpuestos)
    $procs = @{}
    Get-Process -ErrorAction SilentlyContinue | ForEach-Object { $procs[[int]$_.Id] = $_.ProcessName }
    $r = Get-NetTCPConnection -State Listen -ErrorAction SilentlyContinue | ForEach-Object {
        [pscustomobject]@{
            Direccion = $_.LocalAddress
            Puerto    = [int]$_.LocalPort
            PID       = [int]$_.OwningProcess
            Proceso   = $procs[[int]$_.OwningProcess]
        }
    } | Sort-Object Puerto, Direccion -Unique
    if ($SoloExpuestos) { $r = $r | Where-Object { $_.Direccion -notmatch '^(127\.|::1$)' } }
    return $r
}

function Get-MiembrosAdministradores {
    try {
        return @(Get-LocalGroupMember -SID 'S-1-5-32-544' -ErrorAction Stop | ForEach-Object { "$($_.Name)" })
    } catch { }
    try {
        $nombre = (New-Object Security.Principal.SecurityIdentifier 'S-1-5-32-544').Translate([Security.Principal.NTAccount]).Value.Split('\')[-1]
        $g = [ADSI]"WinNT://$env:COMPUTERNAME/$nombre,group"
        return @($g.Invoke('Members') | ForEach-Object {
                ($_.GetType().InvokeMember('ADsPath', 'GetProperty', $null, $_, $null)) -replace '^WinNT://', '' -replace '/', '\'
            })
    } catch { return @() }
}

function Get-PoliticaSeguridad {
    <# Exporta la política de seguridad local (secedit) y devuelve un diccionario clave=valor. #>
    $h = @{}
    $tmp = Join-Path $env:TEMP ('guardian_sec_{0}.inf' -f [guid]::NewGuid())
    try {
        & secedit.exe /export /cfg $tmp /areas SECURITYPOLICY /quiet | Out-Null
        if (Test-Path -LiteralPath $tmp) {
            foreach ($l in Get-Content -LiteralPath $tmp) {
                if ($l -match '^\s*([A-Za-z]+)\s*=\s*(.*)$') { $h[$Matches[1]] = $Matches[2].Trim() }
            }
        }
    } finally { Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue }
    return $h
}

function Get-EstadoAuditoria {
    <# Devuelve el respaldo de auditpol: bytes del CSV (Base64) y un diccionario GUID -> valor (0 nada, 1 éxito, 2 error, 3 ambos). #>
    $tmp = Join-Path $env:TEMP ('guardian_audit_{0}.csv' -f [guid]::NewGuid())
    $mapa = @{}
    $b64 = $null
    try {
        & auditpol.exe /backup "/file:$tmp" | Out-Null
        if (Test-Path -LiteralPath $tmp) {
            $b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($tmp))
            foreach ($l in Get-Content -LiteralPath $tmp) {
                if ($l -match '\{([0-9A-Fa-f-]{36})\}') {
                    $g = $Matches[1].ToUpper()
                    $v = ($l -split ',')[-1].Trim()
                    $n = 0
                    if ([int]::TryParse($v, [ref]$n)) { $mapa[$g] = $n }
                }
            }
        }
    } finally { Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue }
    return [pscustomobject]@{ Base64 = $b64; Valores = $mapa }
}

# ---------------------------------------------------------------------------
#  Catálogo de medidas
# ---------------------------------------------------------------------------

function New-Accion {
    param([Parameter(Mandatory)][hashtable]$Definicion)
    $o = [ordered]@{
        Id = ''; Nivel = 'Recomendado'; Categoria = ''; Descripcion = ''; Nota = ''
        Tipo = 'Personalizada'; Ruta = $null; Nombre = $null; Valor = $null; ValorTipo = 'DWord'; PorDefecto = $null
        Ambito = 'Equipo'; Peso = $null; Reinicio = $false; Datos = $null
        Comprobar = $null; Respaldar = $null; Aplicar = $null; Restaurar = $null
    }
    foreach ($k in $Definicion.Keys) { $o[$k] = $Definicion[$k] }
    if ($null -eq $o.Peso) {
        $o.Peso = switch ($o.Nivel) { 'Basico' { 3 } 'Recomendado' { 2 } default { 1 } }
    }
    return [pscustomobject]$o
}

function New-AccionRegistro {
    param(
        [string]$Id, [string]$Nivel, [string]$Categoria, [string]$Descripcion,
        [string]$Ruta, [string]$Nombre, $Valor, [string]$ValorTipo = 'DWord',
        $PorDefecto = $null, [string]$Nota = '', [string]$Ambito = 'Equipo', [switch]$Reinicio, $Peso = $null
    )
    return New-Accion @{
        Id = $Id; Nivel = $Nivel; Categoria = $Categoria; Descripcion = $Descripcion; Tipo = 'Registro'
        Ruta = $Ruta; Nombre = $Nombre; Valor = $Valor; ValorTipo = $ValorTipo; PorDefecto = $PorDefecto
        Nota = $Nota; Ambito = $Ambito; Reinicio = [bool]$Reinicio; Peso = $Peso
    }
}

function New-AccionDefender {
    param([string]$Id, [string]$Nivel, [string]$Descripcion, [string]$Propiedad, $Valor, [string]$Nota = '', $Peso = $null)
    return New-Accion @{
        Id = $Id; Nivel = $Nivel; Categoria = 'Antivirus'; Descripcion = $Descripcion; Nota = $Nota; Peso = $Peso
        Datos = @{ Propiedad = $Propiedad; Valor = $Valor }
        Comprobar = {
            param($a)
            if (-not (Test-DefenderActivo)) { return $null }
            $v = (Get-MpPreference -ErrorAction Stop).($a.Datos.Propiedad)
            return ([int]$v -eq [int]$a.Datos.Valor)
        }
        Respaldar = { param($a) [int](Get-MpPreference -ErrorAction Stop).($a.Datos.Propiedad) }
        Aplicar   = { param($a) Set-PreferenciaDefender -Propiedad $a.Datos.Propiedad -Valor $a.Datos.Valor }
        Restaurar = { param($a, $d) Set-PreferenciaDefender -Propiedad $a.Datos.Propiedad -Valor $d }
    }
}

function New-AccionCaracteristica {
    param([string]$Id, [string]$Nivel, [string]$Categoria, [string]$Descripcion, [string]$Caracteristica, [string]$Nota = '')
    return New-Accion @{
        Id = $Id; Nivel = $Nivel; Categoria = $Categoria; Descripcion = $Descripcion; Nota = $Nota; Reinicio = $true
        Datos = @{ Caracteristica = $Caracteristica }
        Comprobar = {
            param($a)
            $f = Get-WindowsOptionalFeature -Online -FeatureName $a.Datos.Caracteristica -ErrorAction SilentlyContinue
            if (-not $f) { return $null }
            return ("$($f.State)" -notin @('Enabled', 'EnablePending'))
        }
        Respaldar = { param($a) "$((Get-WindowsOptionalFeature -Online -FeatureName $a.Datos.Caracteristica -ErrorAction Stop).State)" }
        Aplicar   = { param($a) Disable-WindowsOptionalFeature -Online -FeatureName $a.Datos.Caracteristica -NoRestart -ErrorAction Stop | Out-Null }
        Restaurar = {
            param($a, $d)
            if ($d -in @('Enabled', 'EnablePending')) {
                Enable-WindowsOptionalFeature -Online -FeatureName $a.Datos.Caracteristica -All -NoRestart -ErrorAction Stop | Out-Null
            }
        }
    }
}

function New-AccionServicio {
    param([string]$Id, [string]$Nivel, [string]$Categoria, [string]$Descripcion, [string]$Servicio, [string]$Nota = '')
    return New-Accion @{
        Id = $Id; Nivel = $Nivel; Categoria = $Categoria; Descripcion = $Descripcion; Nota = $Nota
        Datos = @{ Servicio = $Servicio }
        Comprobar = {
            param($a)
            $s = Get-Service -Name $a.Datos.Servicio -ErrorAction SilentlyContinue
            if (-not $s) { return $null }
            return ("$($s.StartType)" -eq 'Disabled')
        }
        Respaldar = { param($a) "$((Get-Service -Name $a.Datos.Servicio -ErrorAction Stop).StartType)" }
        Aplicar   = {
            param($a)
            Stop-Service -Name $a.Datos.Servicio -Force -ErrorAction SilentlyContinue
            Set-Service -Name $a.Datos.Servicio -StartupType Disabled -ErrorAction Stop
        }
        Restaurar = {
            param($a, $d)
            if ($d -in @('Automatic', 'Manual', 'Disabled')) { Set-Service -Name $a.Datos.Servicio -StartupType $d -ErrorAction Stop }
        }
    }
}

function Get-CatalogoGuardian {
    param($Config = (Get-GuardianConfig))

    $c = New-Object System.Collections.Generic.List[object]
    $sys = 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Policies\System'
    $exp = 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Policies\Explorer'
    $lsa = 'HKLM:\SYSTEM\CurrentControlSet\Control\Lsa'
    $srv = 'HKLM:\SYSTEM\CurrentControlSet\Services\LanmanServer\Parameters'
    $wks = 'HKLM:\SYSTEM\CurrentControlSet\Services\LanmanWorkstation\Parameters'
    $ts  = 'HKLM:\SYSTEM\CurrentControlSet\Control\Terminal Server'

    # --- Control de cuentas de usuario -----------------------------------
    $c.Add((New-AccionRegistro -Id 'UAC.Activo' -Nivel Basico -Categoria 'Cuentas' -Peso 5 `
        -Descripcion 'Control de cuentas de usuario (UAC) activado' -Ruta $sys -Nombre 'EnableLUA' -Valor 1 -PorDefecto 1 -Reinicio))
    $c.Add((New-AccionRegistro -Id 'UAC.EscritorioSeguro' -Nivel Basico -Categoria 'Cuentas' `
        -Descripcion 'Las peticiones de UAC se muestran en el escritorio seguro' -Ruta $sys -Nombre 'PromptOnSecureDesktop' -Valor 1 -PorDefecto 1))
    $c.Add((New-AccionRegistro -Id 'UAC.ConsentimientoAdmin' -Nivel Estricto -Categoria 'Cuentas' `
        -Descripcion 'UAC pide confirmación para cualquier elevación (no solo para programas que no son de Windows)' `
        -Ruta $sys -Nombre 'ConsentPromptBehaviorAdmin' -Valor 2 -PorDefecto 5 -Nota 'Más avisos de UAC al cambiar ajustes de Windows.'))
    $c.Add((New-AccionRegistro -Id 'Sesion.BloqueoInactividad' -Nivel Recomendado -Categoria 'Cuentas' `
        -Descripcion 'Bloquear la sesión tras 15 minutos de inactividad' -Ruta $sys -Nombre 'InactivityTimeoutSecs' -Valor 900))

    $c.Add((New-Accion @{
        Id = 'Cuentas.InvitadoDesactivado'; Nivel = 'Basico'; Categoria = 'Cuentas'; Descripcion = 'Cuenta Invitado desactivada'
        Comprobar = {
            param($a)
            $g = Get-LocalUser -ErrorAction Stop | Where-Object { $_.SID.Value -like 'S-1-5-21-*-501' } | Select-Object -First 1
            if (-not $g) { return $null }
            return (-not $g.Enabled)
        }
        Respaldar = { param($a) [bool](Get-LocalUser | Where-Object { $_.SID.Value -like 'S-1-5-21-*-501' } | Select-Object -First 1).Enabled }
        Aplicar   = { param($a) Get-LocalUser | Where-Object { $_.SID.Value -like 'S-1-5-21-*-501' } | Disable-LocalUser -ErrorAction Stop }
        Restaurar = { param($a, $d) if ($d) { Get-LocalUser | Where-Object { $_.SID.Value -like 'S-1-5-21-*-501' } | Enable-LocalUser } }
    }))

    $c.Add((New-Accion @{
        Id = 'Cuentas.BloqueoPorIntentos'; Nivel = 'Recomendado'; Categoria = 'Cuentas'
        Descripcion = 'Bloquear la cuenta 15 minutos tras 10 contraseñas erróneas'
        Nota = 'Frena los ataques de fuerza bruta contra cuentas locales.'
        Comprobar = {
            param($a)
            $h = Get-PoliticaSeguridad
            if (-not $h.ContainsKey('LockoutBadCount')) { return $null }
            $n = [int]$h['LockoutBadCount']
            return ($n -ge 1 -and $n -le 10)
        }
        Respaldar = {
            param($a)
            $h = Get-PoliticaSeguridad
            @{ Umbral = [int]$h['LockoutBadCount']; Ventana = $h['ResetLockoutCount']; Duracion = $h['LockoutDuration'] }
        }
        Aplicar = {
            param($a)
            & net.exe accounts /lockoutthreshold:10 | Out-Null
            & net.exe accounts /lockoutduration:15 | Out-Null
            & net.exe accounts /lockoutwindow:15 | Out-Null
            if ($LASTEXITCODE -ne 0) { throw "net accounts devolvió el código $LASTEXITCODE" }
        }
        Restaurar = {
            param($a, $d)
            & net.exe accounts "/lockoutthreshold:$([int]$d.Umbral)" | Out-Null
            if ([int]$d.Umbral -gt 0 -and $d.Duracion -and $d.Ventana) {
                & net.exe accounts "/lockoutduration:$($d.Duracion)" | Out-Null
                & net.exe accounts "/lockoutwindow:$($d.Ventana)" | Out-Null
            }
        }
    }))

    $c.Add((New-Accion @{
        Id = 'Cuentas.LongitudContrasena'; Nivel = 'Estricto'; Categoria = 'Cuentas'
        Descripcion = 'Longitud mínima de 12 caracteres para contraseñas de cuentas locales'
        Nota = 'Se exige en el próximo cambio de contraseña. No afecta a cuentas Microsoft ni al PIN de Windows Hello.'
        Comprobar = { param($a) $h = Get-PoliticaSeguridad; if (-not $h.ContainsKey('MinimumPasswordLength')) { return $null }; [int]$h['MinimumPasswordLength'] -ge 12 }
        Respaldar = { param($a) [int](Get-PoliticaSeguridad)['MinimumPasswordLength'] }
        Aplicar   = { param($a) & net.exe accounts /minpwlen:12 | Out-Null }
        Restaurar = { param($a, $d) & net.exe accounts "/minpwlen:$([int]$d)" | Out-Null }
    }))

    $c.Add((New-AccionRegistro -Id 'Instalador.SinElevacionAutomatica' -Nivel Basico -Categoria 'Cuentas' `
        -Descripcion 'Windows Installer no instala siempre con privilegios elevados (AlwaysInstallElevated)' `
        -Ruta 'HKLM:\SOFTWARE\Policies\Microsoft\Windows\Installer' -Nombre 'AlwaysInstallElevated' -Valor 0 -PorDefecto 0))

    # --- Credenciales y autenticación de red ------------------------------
    $c.Add((New-AccionRegistro -Id 'Credenciales.WDigest' -Nivel Basico -Categoria 'Credenciales' `
        -Descripcion 'WDigest no guarda contraseñas en texto claro en memoria' `
        -Ruta 'HKLM:\SYSTEM\CurrentControlSet\Control\SecurityProviders\WDigest' -Nombre 'UseLogonCredential' -Valor 0 -PorDefecto 0))
    $c.Add((New-AccionRegistro -Id 'Credenciales.LSAProtegido' -Nivel Recomendado -Categoria 'Credenciales' -Reinicio `
        -Descripcion 'Protección de LSA (RunAsPPL) contra el volcado de credenciales' -Ruta $lsa -Nombre 'RunAsPPL' -Valor 1 `
        -Nota 'Algún software antiguo que inyecta en LSASS (lectores de tarjetas, VPN muy viejas) puede dejar de funcionar.'))
    $c.Add((New-AccionRegistro -Id 'Credenciales.SinHashLM' -Nivel Basico -Categoria 'Credenciales' `
        -Descripcion 'No almacenar hashes LM de las contraseñas' -Ruta $lsa -Nombre 'NoLMHash' -Valor 1 -PorDefecto 1))
    $c.Add((New-AccionRegistro -Id 'Credenciales.SoloNTLMv2' -Nivel Estricto -Categoria 'Credenciales' `
        -Descripcion 'Usar solo NTLMv2 y rechazar LM/NTLM' -Ruta $lsa -Nombre 'LmCompatibilityLevel' -Valor 5 `
        -Nota 'Algunos NAS o impresoras muy antiguos pueden dejar de aceptar la conexión.'))
    $c.Add((New-AccionRegistro -Id 'Credenciales.SinEnumeracionAnonima' -Nivel Recomendado -Categoria 'Credenciales' `
        -Descripcion 'Impedir la enumeración anónima de cuentas y recursos compartidos' -Ruta $lsa -Nombre 'RestrictAnonymous' -Valor 1))
    $c.Add((New-AccionRegistro -Id 'Credenciales.SinEnumeracionSAM' -Nivel Basico -Categoria 'Credenciales' `
        -Descripcion 'Impedir la enumeración anónima de cuentas SAM' -Ruta $lsa -Nombre 'RestrictAnonymousSAM' -Valor 1 -PorDefecto 1))

    # --- Red ---------------------------------------------------------------
    $c.Add((New-AccionRegistro -Id 'Red.SMB1ServidorDesactivado' -Nivel Basico -Categoria 'Red' -Peso 4 -Reinicio `
        -Descripcion 'Servidor SMBv1 desactivado (vector de WannaCry/NotPetya)' -Ruta $srv -Nombre 'SMB1' -Valor 0 -PorDefecto 0))
    $c.Add((New-AccionCaracteristica -Id 'Red.SMB1Desinstalado' -Nivel Basico -Categoria 'Red' `
        -Descripcion 'Componente SMB 1.0/CIFS desinstalado' -Caracteristica 'SMB1Protocol' `
        -Nota 'Solo lo necesitan dispositivos de red muy antiguos.'))
    $c.Add((New-AccionRegistro -Id 'Red.FirmaSMBServidor' -Nivel Estricto -Categoria 'Red' `
        -Descripcion 'Exigir firma SMB en el servidor' -Ruta $srv -Nombre 'RequireSecuritySignature' -Valor 1 `
        -Nota 'Reduce algo el rendimiento al compartir archivos.'))
    $c.Add((New-AccionRegistro -Id 'Red.FirmaSMBCliente' -Nivel Estricto -Categoria 'Red' `
        -Descripcion 'Exigir firma SMB como cliente' -Ruta $wks -Nombre 'RequireSecuritySignature' -Valor 1 `
        -Nota 'Algunos NAS domésticos no admiten firma SMB.'))
    $c.Add((New-AccionRegistro -Id 'Red.LLMNRDesactivado' -Nivel Recomendado -Categoria 'Red' `
        -Descripcion 'LLMNR desactivado (evita el robo de hashes con herramientas tipo Responder)' `
        -Ruta 'HKLM:\SOFTWARE\Policies\Microsoft\Windows NT\DNSClient' -Nombre 'EnableMulticast' -Valor 0))
    $c.Add((New-AccionRegistro -Id 'Red.ImpresionSoloAdmin' -Nivel Recomendado -Categoria 'Red' `
        -Descripcion 'Solo los administradores pueden instalar controladores de impresora (PrintNightmare)' `
        -Ruta 'HKLM:\SOFTWARE\Policies\Microsoft\Windows NT\Printers\PointAndPrint' -Nombre 'RestrictDriverInstallationToAdministrators' -Valor 1 -PorDefecto 1))
    $c.Add((New-AccionServicio -Id 'Red.RegistroRemotoDesactivado' -Nivel Recomendado -Categoria 'Red' `
        -Descripcion 'Servicio de Registro remoto desactivado' -Servicio 'RemoteRegistry'))

    # --- Acceso remoto -----------------------------------------------------
    $c.Add((New-AccionRegistro -Id 'Remoto.RDPConNLA' -Nivel Basico -Categoria 'Acceso remoto' `
        -Descripcion 'Escritorio remoto exige autenticación a nivel de red (NLA)' `
        -Ruta "$ts\WinStations\RDP-Tcp" -Nombre 'UserAuthentication' -Valor 1 -PorDefecto 1))
    $c.Add((New-AccionRegistro -Id 'Remoto.RDPDesactivado' -Nivel Recomendado -Categoria 'Acceso remoto' `
        -Descripcion 'Escritorio remoto desactivado' -Ruta $ts -Nombre 'fDenyTSConnections' -Valor 1 -PorDefecto 1 `
        -Nota 'Si te conectas a este PC por Escritorio remoto, añade "Remoto.RDPDesactivado" a Excluir en config.json.'))
    $c.Add((New-AccionRegistro -Id 'Remoto.AsistenciaDesactivada' -Nivel Basico -Categoria 'Acceso remoto' `
        -Descripcion 'Asistencia remota desactivada (usada en estafas de "soporte técnico")' `
        -Ruta 'HKLM:\SYSTEM\CurrentControlSet\Control\Remote Assistance' -Nombre 'fAllowToGetHelp' -Valor 0))

    # --- Firewall ----------------------------------------------------------
    $c.Add((New-Accion @{
        Id = 'Firewall.Activo'; Nivel = 'Basico'; Categoria = 'Firewall'; Peso = 5
        Descripcion = 'Firewall activado en todos los perfiles y bloqueo de conexiones entrantes no solicitadas'
        Comprobar = {
            param($a)
            $p = @(Get-NetFirewallProfile -ErrorAction Stop)
            return (@($p | Where-Object { "$($_.Enabled)" -ne 'True' -or "$($_.DefaultInboundAction)" -eq 'Allow' }).Count -eq 0)
        }
        Respaldar = {
            param($a)
            @(Get-NetFirewallProfile -ErrorAction Stop | ForEach-Object {
                    [pscustomobject]@{ Nombre = $_.Name; Activo = "$($_.Enabled)"; Entrada = "$($_.DefaultInboundAction)" } })
        }
        Aplicar   = { param($a) Set-NetFirewallProfile -All -Enabled True -DefaultInboundAction Block -ErrorAction Stop }
        Restaurar = {
            param($a, $d)
            foreach ($p in @($d)) { Set-NetFirewallProfile -Name $p.Nombre -Enabled $p.Activo -DefaultInboundAction $p.Entrada -ErrorAction Stop }
        }
    }))
    $c.Add((New-Accion @{
        Id = 'Firewall.Registro'; Nivel = 'Recomendado'; Categoria = 'Firewall'
        Descripcion = 'El firewall registra las conexiones bloqueadas (16 MB por perfil)'
        Comprobar = {
            param($a)
            $p = @(Get-NetFirewallProfile -ErrorAction Stop)
            return (@($p | Where-Object { "$($_.LogBlocked)" -ne 'True' -or [int]$_.LogMaxSizeKilobytes -lt 16384 }).Count -eq 0)
        }
        Respaldar = {
            param($a)
            @(Get-NetFirewallProfile -ErrorAction Stop | ForEach-Object {
                    [pscustomobject]@{ Nombre = $_.Name; Bloqueadas = "$($_.LogBlocked)"; Tamano = [int]$_.LogMaxSizeKilobytes } })
        }
        Aplicar   = { param($a) Set-NetFirewallProfile -All -LogBlocked True -LogMaxSizeKilobytes 16384 -ErrorAction Stop }
        Restaurar = {
            param($a, $d)
            foreach ($p in @($d)) { Set-NetFirewallProfile -Name $p.Nombre -LogBlocked $p.Bloqueadas -LogMaxSizeKilobytes $p.Tamano -ErrorAction Stop }
        }
    }))

    # --- Antivirus (Microsoft Defender) -----------------------------------
    $c.Add((New-AccionDefender -Id 'Defender.TiempoReal' -Nivel Basico -Peso 5 -Descripcion 'Protección en tiempo real de Defender activada' `
        -Propiedad 'DisableRealtimeMonitoring' -Valor 0))
    $c.Add((New-AccionDefender -Id 'Defender.ProgramasNoDeseados' -Nivel Basico -Descripcion 'Bloqueo de aplicaciones potencialmente no deseadas (PUA)' `
        -Propiedad 'PUAProtection' -Valor 1))
    $c.Add((New-AccionDefender -Id 'Defender.ProteccionNube' -Nivel Basico -Descripcion 'Protección en la nube avanzada (MAPS)' `
        -Propiedad 'MAPSReporting' -Valor 2))
    $c.Add((New-AccionDefender -Id 'Defender.EnvioMuestras' -Nivel Basico -Descripcion 'Envío automático de muestras seguras' `
        -Propiedad 'SubmitSamplesConsent' -Valor 1 -Nota 'Solo se envían archivos ejecutables, nunca documentos personales.'))
    $c.Add((New-AccionDefender -Id 'Defender.ProteccionRed' -Nivel Recomendado -Descripcion 'Protección de red (bloquea dominios maliciosos en todas las aplicaciones)' `
        -Propiedad 'EnableNetworkProtection' -Valor 1))
    $c.Add((New-AccionDefender -Id 'Defender.CarpetasControladas' -Nivel Estricto -Descripcion 'Acceso controlado a carpetas (anti-ransomware)' `
        -Propiedad 'EnableControlledFolderAccess' -Valor 1 `
        -Nota 'Algunos programas no podrán guardar en Documentos/Imágenes hasta que los permitas en Seguridad de Windows.'))

    $accionASR = 1
    if ("$($Config.ModoASR)" -eq 'Auditar') { $accionASR = 2 }
    $c.Add((New-Accion @{
        Id = 'Defender.ReglasASR'; Nivel = 'Recomendado'; Categoria = 'Antivirus'; Peso = 3
        Descripcion = "Reglas de reducción de la superficie de ataque (ASR) en modo $($script:MapaAccionASR[$accionASR])"
        Nota = 'Bloquean macros de Office maliciosas, scripts ofuscados, robo de credenciales y más. Con "ModoASR": "Auditar" solo registran.'
        Datos = @{ Reglas = @($script:ReglasASR.Keys); Accion = $accionASR }
        Comprobar = {
            param($a)
            if (-not (Test-DefenderActivo)) { return $null }
            $pref = Get-MpPreference -ErrorAction Stop
            $ids = @($pref.AttackSurfaceReductionRules_Ids); $acts = @($pref.AttackSurfaceReductionRules_Actions)
            foreach ($r in $a.Datos.Reglas) {
                $ok = $false
                for ($i = 0; $i -lt $ids.Count; $i++) {
                    if ("$($ids[$i])" -eq $r -and $i -lt $acts.Count -and [int]$acts[$i] -eq $a.Datos.Accion) { $ok = $true; break }
                }
                if (-not $ok) { return $false }
            }
            return $true
        }
        Respaldar = {
            param($a)
            $pref = Get-MpPreference -ErrorAction Stop
            $ids = @($pref.AttackSurfaceReductionRules_Ids); $acts = @($pref.AttackSurfaceReductionRules_Actions)
            @(foreach ($r in $a.Datos.Reglas) {
                    $prev = $null
                    for ($i = 0; $i -lt $ids.Count; $i++) { if ("$($ids[$i])" -eq $r -and $i -lt $acts.Count) { $prev = [int]$acts[$i] } }
                    [pscustomobject]@{ Id = $r; Accion = $prev }
                })
        }
        Aplicar = {
            param($a)
            $nombre = $script:MapaAccionASR[[int]$a.Datos.Accion]
            $acciones = @($a.Datos.Reglas | ForEach-Object { $nombre })
            Add-MpPreference -AttackSurfaceReductionRules_Ids $a.Datos.Reglas -AttackSurfaceReductionRules_Actions $acciones -ErrorAction Stop
        }
        Restaurar = {
            param($a, $d)
            foreach ($r in @($d)) {
                if ($null -eq $r.Accion) { Remove-MpPreference -AttackSurfaceReductionRules_Ids $r.Id -ErrorAction SilentlyContinue }
                else { Add-MpPreference -AttackSurfaceReductionRules_Ids $r.Id -AttackSurfaceReductionRules_Actions $script:MapaAccionASR[[int]$r.Accion] -ErrorAction Stop }
            }
        }
    }))

    $c.Add((New-AccionRegistro -Id 'SmartScreen.Activo' -Nivel Recomendado -Categoria 'Antivirus' `
        -Descripcion 'SmartScreen comprueba los programas descargados antes de ejecutarlos' `
        -Ruta 'HKLM:\SOFTWARE\Policies\Microsoft\Windows\System' -Nombre 'EnableSmartScreen' -Valor 1))

    # --- Ejecución de código ----------------------------------------------
    $c.Add((New-AccionRegistro -Id 'Ejecucion.SinAutorun' -Nivel Basico -Categoria 'Ejecución' `
        -Descripcion 'Reproducción automática desactivada en todas las unidades (USB, CD...)' -Ruta $exp -Nombre 'NoDriveTypeAutoRun' -Valor 255))
    $c.Add((New-AccionRegistro -Id 'Ejecucion.SinAutorunInf' -Nivel Basico -Categoria 'Ejecución' `
        -Descripcion 'Ignorar los archivos autorun.inf' -Ruta $exp -Nombre 'NoAutorun' -Valor 1))
    $c.Add((New-AccionRegistro -Id 'Ejecucion.ExtensionesVisibles' -Nivel Basico -Categoria 'Ejecución' -Ambito 'Usuario' `
        -Descripcion 'Mostrar las extensiones de archivo (evita trampas como factura.pdf.exe)' `
        -Ruta 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Explorer\Advanced' -Nombre 'HideFileExt' -Valor 0 -PorDefecto 1))
    $c.Add((New-AccionCaracteristica -Id 'Ejecucion.SinPowerShell2' -Nivel Recomendado -Categoria 'Ejecución' `
        -Descripcion 'PowerShell 2.0 eliminado (permite saltarse el registro y AMSI)' -Caracteristica 'MicrosoftWindowsPowerShellV2Root'))
    $c.Add((New-AccionRegistro -Id 'Ejecucion.SinWindowsScriptHost' -Nivel Estricto -Categoria 'Ejecución' `
        -Descripcion 'Windows Script Host desactivado (.vbs/.js, muy usados por el malware de correo)' `
        -Ruta 'HKLM:\SOFTWARE\Microsoft\Windows Script Host\Settings' -Nombre 'Enabled' -Valor 0 `
        -Nota 'Algunos instaladores antiguos o scripts de empresa usan .vbs.'))

    # --- Registro de eventos y auditoría ------------------------------------
    $c.Add((New-AccionRegistro -Id 'Registro.BloquesScriptPowerShell' -Nivel Recomendado -Categoria 'Registro y auditoría' `
        -Descripcion 'Registrar los bloques de script de PowerShell (evento 4104)' `
        -Ruta 'HKLM:\SOFTWARE\Policies\Microsoft\Windows\PowerShell\ScriptBlockLogging' -Nombre 'EnableScriptBlockLogging' -Valor 1))
    $c.Add((New-AccionRegistro -Id 'Registro.LineaComandos' -Nivel Recomendado -Categoria 'Registro y auditoría' `
        -Descripcion 'Incluir la línea de comandos en los eventos de creación de procesos (4688)' `
        -Ruta "$sys\Audit" -Nombre 'ProcessCreationIncludeCmdLine_Enabled' -Valor 1))
    $c.Add((New-AccionRegistro -Id 'Registro.SubcategoriasAuditoria' -Nivel Recomendado -Categoria 'Registro y auditoría' `
        -Descripcion 'La política de auditoría avanzada tiene prioridad sobre la clásica' -Ruta $lsa -Nombre 'SCENoApplyLegacyAuditPolicy' -Valor 1))

    $subcategorias = [ordered]@{
        '0CCE923F-69AE-11D9-BED3-505054503030' = 'Validación de credenciales'
        '0CCE9215-69AE-11D9-BED3-505054503030' = 'Inicio de sesión'
        '0CCE9217-69AE-11D9-BED3-505054503030' = 'Bloqueo de cuenta'
        '0CCE921B-69AE-11D9-BED3-505054503030' = 'Inicio de sesión especial'
        '0CCE922B-69AE-11D9-BED3-505054503030' = 'Creación de procesos'
        '0CCE9235-69AE-11D9-BED3-505054503030' = 'Administración de cuentas de usuario'
        '0CCE9237-69AE-11D9-BED3-505054503030' = 'Administración de grupos de seguridad'
        '0CCE922F-69AE-11D9-BED3-505054503030' = 'Cambio de directiva de auditoría'
        '0CCE9227-69AE-11D9-BED3-505054503030' = 'Otros eventos de acceso a objetos (tareas programadas)'
        '0CCE9211-69AE-11D9-BED3-505054503030' = 'Extensión del sistema de seguridad (servicios nuevos)'
    }
    $c.Add((New-Accion @{
        Id = 'Registro.PoliticaAuditoria'; Nivel = 'Recomendado'; Categoria = 'Registro y auditoría'; Peso = 3
        Descripcion = 'Auditar inicios de sesión, cuentas, grupos, procesos, servicios y tareas (éxito y error)'
        Nota = 'Imprescindible para que el monitor detecte fuerza bruta, cuentas nuevas y tareas sospechosas.'
        Datos = @{ Subcategorias = $subcategorias }
        Comprobar = {
            param($a)
            $e = Get-EstadoAuditoria
            if ($e.Valores.Count -eq 0) { return $null }
            foreach ($g in $a.Datos.Subcategorias.Keys) { if ($e.Valores[$g] -ne 3) { return $false } }
            return $true
        }
        Respaldar = { param($a) (Get-EstadoAuditoria).Base64 }
        Aplicar = {
            param($a)
            foreach ($g in $a.Datos.Subcategorias.Keys) {
                & auditpol.exe /set "/subcategory:{$g}" /success:enable /failure:enable | Out-Null
                if ($LASTEXITCODE -ne 0) { throw "auditpol no pudo configurar $($a.Datos.Subcategorias[$g])" }
            }
        }
        Restaurar = {
            param($a, $d)
            if (-not $d) { return }
            $tmp = Join-Path $env:TEMP ('guardian_audit_rest_{0}.csv' -f [guid]::NewGuid())
            try {
                [IO.File]::WriteAllBytes($tmp, [Convert]::FromBase64String($d))
                & auditpol.exe /restore "/file:$tmp" | Out-Null
            } finally { Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue }
        }
    }))

    $c.Add((New-Accion @{
        Id = 'Registro.TamanoRegistros'; Nivel = 'Recomendado'; Categoria = 'Registro y auditoría'
        Descripcion = 'Registros de eventos más grandes para conservar el historial (Seguridad 192 MB, PowerShell 64 MB, Sistema 32 MB)'
        Datos = @{ Registros = [ordered]@{ 'Security' = 201326592; 'Microsoft-Windows-PowerShell/Operational' = 67108864; 'System' = 33554432 } }
        Comprobar = {
            param($a)
            foreach ($n in $a.Datos.Registros.Keys) {
                $l = Get-WinEvent -ListLog $n -ErrorAction SilentlyContinue
                if ($l -and $l.MaximumSizeInBytes -lt $a.Datos.Registros[$n]) { return $false }
            }
            return $true
        }
        Respaldar = {
            param($a)
            @(foreach ($n in $a.Datos.Registros.Keys) {
                    $l = Get-WinEvent -ListLog $n -ErrorAction SilentlyContinue
                    if ($l) { [pscustomobject]@{ Nombre = $n; Tamano = [long]$l.MaximumSizeInBytes } }
                })
        }
        Aplicar = {
            param($a)
            foreach ($n in $a.Datos.Registros.Keys) {
                $l = Get-WinEvent -ListLog $n -ErrorAction SilentlyContinue
                if ($l -and $l.MaximumSizeInBytes -lt $a.Datos.Registros[$n]) { $l.MaximumSizeInBytes = $a.Datos.Registros[$n]; $l.SaveChanges() }
            }
        }
        Restaurar = {
            param($a, $d)
            foreach ($r in @($d)) {
                $l = Get-WinEvent -ListLog $r.Nombre -ErrorAction SilentlyContinue
                if ($l) { $l.MaximumSizeInBytes = [long]$r.Tamano; $l.SaveChanges() }
            }
        }
    }))

    return $c
}

# ---------------------------------------------------------------------------
#  Motor de acciones
# ---------------------------------------------------------------------------

function Get-OrdenNivel {
    param([string]$Nivel)
    switch ($Nivel) { 'Basico' { 1 } 'Recomendado' { 2 } 'Estricto' { 3 } default { 2 } }
}

function Test-AccionGuardian {
    <# Devuelve 'Cumple', 'NoCumple', 'NoAplica' o 'Error'. #>
    param([Parameter(Mandatory)]$Accion)
    try {
        if ($Accion.Tipo -eq 'Registro') {
            if ($Accion.Ambito -eq 'Usuario' -and (Test-EsSistema)) { return 'NoAplica' }
            $v = Get-ValorRegistro -Ruta $Accion.Ruta -Nombre $Accion.Nombre
            if ($null -eq $v) { $v = $Accion.PorDefecto }
            if ($null -ne $v -and "$v" -eq "$($Accion.Valor)") { return 'Cumple' }
            return 'NoCumple'
        }
        $r = & $Accion.Comprobar $Accion
        if ($null -eq $r) { return 'NoAplica' }
        if ($r) { return 'Cumple' } else { return 'NoCumple' }
    } catch {
        Write-RegistroGuardian "Error comprobando $($Accion.Id): $($_.Exception.Message)"
        return 'Error'
    }
}

function Backup-AccionGuardian {
    param([Parameter(Mandatory)]$Accion)
    if ($Accion.Tipo -eq 'Registro') {
        $existe = $false; $valor = $null; $tipo = $null
        if (Test-Path -LiteralPath $Accion.Ruta) {
            $k = Get-Item -LiteralPath $Accion.Ruta
            if ($k.GetValueNames() -contains $Accion.Nombre) {
                $existe = $true
                $valor = $k.GetValue($Accion.Nombre, $null, 'DoNotExpandEnvironmentNames')
                $tipo = "$($k.GetValueKind($Accion.Nombre))"
            }
        }
        return [pscustomobject]@{ Existia = $existe; Valor = $valor; Tipo = $tipo }
    }
    return (& $Accion.Respaldar $Accion)
}

function Invoke-AccionGuardian {
    param([Parameter(Mandatory)]$Accion)
    if ($Accion.Tipo -eq 'Registro') {
        Set-ValorRegistro -Ruta $Accion.Ruta -Nombre $Accion.Nombre -Valor $Accion.Valor -Tipo $Accion.ValorTipo
        return
    }
    & $Accion.Aplicar $Accion
}

function Restore-AccionGuardian {
    param([Parameter(Mandatory)]$Accion, $Datos)
    if ($Accion.Tipo -eq 'Registro') {
        if ($Datos.Existia) {
            Set-ValorRegistro -Ruta $Accion.Ruta -Nombre $Accion.Nombre -Valor $Datos.Valor -Tipo $Datos.Tipo
        } elseif (Test-Path -LiteralPath $Accion.Ruta) {
            Remove-ItemProperty -LiteralPath $Accion.Ruta -Name $Accion.Nombre -ErrorAction SilentlyContinue
        }
        return
    }
    & $Accion.Restaurar $Accion $Datos
}

Export-ModuleMember -Function *
