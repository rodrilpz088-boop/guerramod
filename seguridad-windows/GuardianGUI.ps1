#Requires -Version 5.1
<#
.SYNOPSIS
    Guardián de Seguridad para Windows - interfaz gráfica.
.DESCRIPTION
    Ventana WPF que usa los mismos módulos que el menú de consola. Las tareas largas se ejecutan en
    segundo plano (runspaces) para que la ventana no se congele, y su salida se muestra en el panel
    "Actividad".
    Ábrela con GuardianGUI.bat o con:
        powershell -STA -ExecutionPolicy Bypass -File .\GuardianGUI.ps1
#>
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName PresentationFramework, PresentationCore, WindowsBase, System.Data

# ---------------------------------------------------------------------------
#  Permisos de administrador e hilo STA (WPF los necesita)
# ---------------------------------------------------------------------------
$esAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
$esSta = [Threading.Thread]::CurrentThread.GetApartmentState() -eq 'STA'
if (-not $esAdmin -or -not $esSta) {
    $exe = (Get-Process -Id $PID).Path
    $argumentos = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-STA', '-WindowStyle', 'Hidden', '-File', "`"$PSCommandPath`"")
    try { Start-Process -FilePath $exe -ArgumentList $argumentos -Verb RunAs }
    catch {
        [System.Windows.MessageBox]::Show('Guardián necesita permisos de administrador para revisar y proteger el equipo.', 'Guardián de Seguridad', 'OK', 'Warning') | Out-Null
    }
    return
}

$raiz = $PSScriptRoot
$modulos = Join-Path $raiz 'modulos'
Get-ChildItem -LiteralPath $raiz -Recurse -File -ErrorAction SilentlyContinue | Unblock-File -ErrorAction SilentlyContinue
Import-Module (Join-Path $modulos 'Comun.psm1') -Force -DisableNameChecking
$datos = Get-GuardianDatos
$carpetaInformes = Join-Path $datos 'informes'
$rutaAlertas = Join-Path $datos 'registros\alertas.log'
$rutaInstalada = Join-Path $env:ProgramFiles 'GuardianSeguridad'

# ---------------------------------------------------------------------------
#  Ventana
# ---------------------------------------------------------------------------
[xml]$xaml = Get-Content -LiteralPath (Join-Path $raiz 'interfaz\Principal.xaml') -Raw -Encoding UTF8
$ventana = [Windows.Markup.XamlReader]::Load((New-Object System.Xml.XmlNodeReader $xaml))
$ui = @{}
foreach ($n in $xaml.SelectNodes("//*[@*[local-name()='Name']]")) {
    $nombre = $n.Attributes | Where-Object { $_.LocalName -eq 'Name' } | Select-Object -First 1 -ExpandProperty Value
    if ($nombre -and -not $ui.ContainsKey($nombre)) { $ui[$nombre] = $ventana.FindName($nombre) }
}
$script:ParrafoActividad = $ui.TextoActividad.Document.Blocks.FirstBlock

$conversor = New-Object System.Windows.Media.BrushConverter
function Get-Pincel([string]$Color) { return $conversor.ConvertFromString($Color) }

$coloresConsola = @{
    Green = '#4ADE80'; DarkGreen = '#22C55E'; Yellow = '#FACC15'; DarkYellow = '#EAB308'; Red = '#F87171'; DarkRed = '#EF4444'
    Cyan = '#22D3EE'; DarkCyan = '#06B6D4'; Gray = '#CBD5E1'; DarkGray = '#64748B'; White = '#F8FAFC'; Magenta = '#E879F9'
    Blue = '#60A5FA'; DarkBlue = '#3B82F6'; DarkMagenta = '#C084FC'; Black = '#94A3B8'
}
$nombresNivel = @{ Basico = 'Básico'; Recomendado = 'Recomendado'; Estricto = 'Estricto' }
$clavesNivel = @('Basico', 'Recomendado', 'Estricto')

# ---------------------------------------------------------------------------
#  Utilidades de interfaz
# ---------------------------------------------------------------------------
function Show-Mensaje {
    param([string]$Texto, [string]$Icono = 'Information')
    [System.Windows.MessageBox]::Show($ventana, $Texto, 'Guardián de Seguridad', 'OK', $Icono) | Out-Null
}

function Confirm-Accion {
    param([string]$Texto, [string]$Icono = 'Question')
    return ([System.Windows.MessageBox]::Show($ventana, $Texto, 'Guardián de Seguridad', 'YesNo', $Icono) -eq 'Yes')
}

function Set-Estado([string]$Texto) { $ui.TxtEstado.Text = $Texto }

function Add-TextoActividad {
    param([string]$Texto, [string]$Color, [bool]$SaltoDeLinea = $true)
    $run = New-Object System.Windows.Documents.Run
    $run.Text = $Texto
    if ($Color -and $coloresConsola.ContainsKey($Color)) { $run.Foreground = Get-Pincel $coloresConsola[$Color] }
    $script:ParrafoActividad.Inlines.Add($run)
    if ($SaltoDeLinea) { $script:ParrafoActividad.Inlines.Add((New-Object System.Windows.Documents.LineBreak)) }
    $ui.TextoActividad.ScrollToEnd()
}

function Clear-Actividad { $script:ParrafoActividad.Inlines.Clear() }

function Open-Ruta([string]$Ruta) {
    if ($Ruta -and (Test-Path -LiteralPath $Ruta)) { Start-Process -FilePath $Ruta }
    else { Show-Mensaje 'Todavía no existe ese informe.' }
}

function Format-FiltroLike([string]$Texto) {
    $t = $Texto -replace "'", "''"
    return ($t -replace '([\[\]\*%])', '[$1]')
}

# ---------------------------------------------------------------------------
#  Trabajos en segundo plano
# ---------------------------------------------------------------------------
$script:Trabajos = New-Object System.Collections.ArrayList
$script:Ocupado = $false

function Start-Trabajo {
    <#
        Ejecuta $Codigo en otro hilo. La salida de Write-Host aparece en el panel Actividad.
        $AlTerminar recibe (resultado, error) en el hilo de la interfaz.
        -Fondo: tarea silenciosa que no bloquea los botones ni escribe en Actividad.
    #>
    param(
        [Parameter(Mandatory)][string]$Nombre,
        [Parameter(Mandatory)][scriptblock]$Codigo,
        [object[]]$Argumentos = @(),
        [scriptblock]$AlTerminar,
        [switch]$Fondo
    )
    if (-not $Fondo) {
        if ($script:Ocupado) { Show-Mensaje "Espera a que termine la tarea en curso: $($script:TrabajoActual)."; return }
        $script:Ocupado = $true
        $script:TrabajoActual = $Nombre
        Clear-Actividad
        Add-TextoActividad "▶ $Nombre  ($((Get-Date).ToString('HH:mm:ss')))" 'Cyan'
        $ui.Actividad.IsExpanded = $true
        $ui.Progreso.Visibility = 'Visible'
        $ui.BtnCancelar.Visibility = 'Visible'
        Set-Estado "$Nombre..."
    }
    $iss = [System.Management.Automation.Runspaces.InitialSessionState]::CreateDefault()
    try { $iss.ExecutionPolicy = 'Bypass' } catch { }
    $rs = [runspacefactory]::CreateRunspace($iss)
    $rs.ApartmentState = 'STA'
    $rs.ThreadOptions = 'ReuseThread'
    $rs.Open()
    $ps = [powershell]::Create()
    $ps.Runspace = $rs
    [void]$ps.AddScript($Codigo.ToString())
    foreach ($a in $Argumentos) { [void]$ps.AddArgument($a) }
    $t = [pscustomobject]@{
        Nombre = $Nombre; PS = $ps; RS = $rs; Handle = $null; Leidos = 0; LeidosError = 0
        AlTerminar = $AlTerminar; Fondo = [bool]$Fondo; Inicio = Get-Date
    }
    $t.Handle = $ps.BeginInvoke()
    [void]$script:Trabajos.Add($t)
}

function Read-SalidaTrabajo($t) {
    $info = $t.PS.Streams.Information
    while ($t.Leidos -lt $info.Count) {
        $r = $info[$t.Leidos]; $t.Leidos++
        $m = $r.MessageData
        if ($m -is [System.Management.Automation.HostInformationMessage]) {
            $color = $null
            if ($null -ne $m.ForegroundColor) { $color = "$($m.ForegroundColor)" }
            Add-TextoActividad -Texto $m.Message -Color $color -SaltoDeLinea (-not $m.NoNewline)
        } else { Add-TextoActividad -Texto "$m" }
    }
    $err = $t.PS.Streams.Error
    while ($t.LeidosError -lt $err.Count) {
        Add-TextoActividad -Texto ("ERROR: " + $err[$t.LeidosError].ToString()) -Color 'Red'
        $t.LeidosError++
    }
}

function Update-Trabajos {
    foreach ($t in @($script:Trabajos)) {
        $terminado = $t.Handle.IsCompleted
        if (-not $t.Fondo) { Read-SalidaTrabajo $t }
        if (-not $terminado) { continue }

        $resultado = $null; $fallo = $null
        try { $resultado = $t.PS.EndInvoke($t.Handle) }
        catch {
            $fallo = $_.Exception
            while ($fallo.InnerException) { $fallo = $fallo.InnerException }
        }
        if (-not $t.Fondo) { Read-SalidaTrabajo $t }
        $script:Trabajos.Remove($t)
        try { $t.PS.Dispose(); $t.RS.Dispose() } catch { }

        if (-not $t.Fondo) {
            $script:Ocupado = $false
            $ui.Progreso.Visibility = 'Collapsed'
            $ui.BtnCancelar.Visibility = 'Collapsed'
            $seg = [int]((Get-Date) - $t.Inicio).TotalSeconds
            if ($fallo -is [System.Management.Automation.PipelineStoppedException]) {
                Add-TextoActividad '■ Cancelado.' 'Yellow'; Set-Estado "$($t.Nombre): cancelado"
            } elseif ($fallo) {
                Add-TextoActividad "■ Error: $($fallo.Message)" 'Red'; Set-Estado "$($t.Nombre): error"
            } else {
                Add-TextoActividad "■ Terminado en $seg s." 'Cyan'; Set-Estado "$($t.Nombre): terminado ($((Get-Date).ToString('HH:mm')))"
            }
        }
        if ($t.AlTerminar -and -not ($fallo -is [System.Management.Automation.PipelineStoppedException])) {
            try { & $t.AlTerminar $resultado $fallo }
            catch { Add-TextoActividad "Error al mostrar los resultados: $($_.Exception.Message)" 'Red' }
        }
    }
}

# ---------------------------------------------------------------------------
#  Panel
# ---------------------------------------------------------------------------
$consejos = @(
    'Haz copias de seguridad de tus archivos en un disco que desconectes después: es la mejor defensa contra el ransomware.'
    'Usa una cuenta estándar para el día a día y la de administrador solo para instalar programas.'
    'Activa la verificación en dos pasos en tu correo: quien controla tu correo puede recuperar todas tus contraseñas.'
    'Un gestor de contraseñas te permite usar una contraseña distinta y larga en cada web.'
    'Desconfía de correos urgentes con adjuntos o enlaces, aunque parezcan de tu banco o de una empresa conocida.'
    'Mantén actualizados el navegador y los programas, no solo Windows: el botón «Actualizar antivirus y aplicaciones» lo hace con winget.'
    'Nadie de Microsoft te llamará para «arreglar un virus». Si te lo piden, cuelga y no instales nada.'
)

function Get-UltimoInforme([string]$Prefijo) {
    $f = Get-ChildItem -LiteralPath $carpetaInformes -Filter "${Prefijo}_*.json" -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | Select-Object -First 1
    if (-not $f) { return $null }
    try {
        $j = Get-Content -LiteralPath $f.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
        $j | Add-Member -NotePropertyName ArchivoJson -NotePropertyValue $f.FullName -Force
        $j | Add-Member -NotePropertyName ArchivoHtml -NotePropertyValue ($f.FullName -replace '\.json$', '.html') -Force
        $j | Add-Member -NotePropertyName FechaArchivo -NotePropertyValue $f.LastWriteTime -Force
        return $j
    } catch { return $null }
}

function Update-PanelAuditoria {
    $a = Get-UltimoInforme 'auditoria'
    $script:UltimaAuditoria = $a
    if (-not $a) { return }
    $colores = @{ A = '#15803D'; B = '#4D7C0F'; C = '#CA8A04'; D = '#EA580C'; F = '#B91C1C' }
    $ui.TxtNota.Text = "$($a.Nota)"
    $ui.TxtPuntos.Text = "$($a.Puntuacion)/100"
    $c = $colores["$($a.Nota)"]; if (-not $c) { $c = '#64748B' }
    $ui.CirculoNota.Fill = Get-Pincel $c
    $res = @($a.Resultados)
    $mal = @($res | Where-Object { $_.Estado -eq 'NoCumple' }).Count
    $aviso = @($res | Where-Object { $_.Estado -eq 'Aviso' }).Count
    $bien = @($res | Where-Object { $_.Estado -eq 'Cumple' }).Count
    $titulo = switch ("$($a.Nota)") {
        'A' { 'El equipo está muy bien protegido' } 'B' { 'Buena protección, con margen de mejora' }
        'C' { 'Protección aceptable, pero hay puntos importantes' } 'D' { 'El equipo tiene carencias de seguridad' }
        default { 'El equipo está poco protegido' }
    }
    $ui.TxtResumenTitulo.Text = $titulo
    $texto = "$bien puntos correctos, $mal a corregir y $aviso para revisar. Auditado el $($a.FechaArchivo.ToString('dd/MM/yyyy')) a las $($a.FechaArchivo.ToString('HH:mm'))."
    $criticos = @($res | Where-Object { $_.Estado -eq 'NoCumple' } | Sort-Object { -[int]$_.Peso } | Select-Object -First 3 | ForEach-Object { $_.Descripcion })
    if ($criticos.Count) { $texto += "`nLo más importante: " + ($criticos -join ' · ') }
    $ui.TxtResumen.Text = $texto
}

function Update-PanelAlertas {
    $lista = @(Get-Alertas)
    $recientes = @($lista | Where-Object { $_.FechaReal -gt (Get-Date).AddHours(-24) })
    $graves = @($recientes | Where-Object { $_.Estado -in @('Critica', 'Alta') })
    $ui.TxtAlertas.Text = "$($recientes.Count)"
    if ($recientes.Count -eq 0) {
        $ui.TxtAlertasSub.Text = 'Sin actividad sospechosa'
        $ui.PuntoAlertas.Fill = Get-Pincel '#16A34A'
    } else {
        $ultima = "$($recientes[0].Texto)"
        if ($ultima.Length -gt 90) { $ultima = $ultima.Substring(0, 87) + '...' }
        $ui.TxtAlertasSub.Text = "$($graves.Count) graves · última: $ultima"
        $ui.PuntoAlertas.Fill = Get-Pincel $(if ($graves.Count) { '#DC2626' } else { '#D97706' })
    }
}

$codigoEstado = {
    param($m)
    Import-Module (Join-Path $m 'Comun.psm1') -DisableNameChecking
    $r = [ordered]@{ DefenderActivo = $false; TiempoReal = $false; Firmas = $null; Tamper = $null; OtroAV = ''; FirewallActivos = 0; FirewallTotal = 0; Instalado = $false; MonitorEstado = ''; Ruta = '' }
    try {
        $s = Get-MpComputerStatus -ErrorAction Stop
        $r.DefenderActivo = [bool](Test-DefenderActivo)
        $r.TiempoReal = [bool]$s.RealTimeProtectionEnabled
        $r.Firmas = [int]$s.AntivirusSignatureAge
        if ($s.PSObject.Properties['IsTamperProtected']) { $r.Tamper = [bool]$s.IsTamperProtected }
    } catch { }
    if (-not $r.DefenderActivo) {
        $av = @(Get-CimInstance -Namespace 'root/SecurityCenter2' -ClassName AntiVirusProduct -ErrorAction SilentlyContinue |
                Where-Object { $_.displayName -notmatch 'Defender' -and ('{0:X6}' -f [int]$_.productState).Substring(2, 2) -in @('10', '11') })
        if ($av.Count) { $r.OtroAV = ($av.displayName -join ', ') }
    }
    try {
        $p = @(Get-NetFirewallProfile -ErrorAction Stop)
        $r.FirewallTotal = $p.Count
        $r.FirewallActivos = @($p | Where-Object { "$($_.Enabled)" -eq 'True' }).Count
    } catch { }
    $tarea = Get-ScheduledTask -TaskPath '\GuardianSeguridad\' -TaskName 'Monitor' -ErrorAction SilentlyContinue
    if ($tarea) { $r.Instalado = $true; $r.MonitorEstado = "$($tarea.State)"; $r.Ruta = "$($tarea.Actions[0].Arguments)" }
    [pscustomobject]$r
}

function Update-Estado {
    Start-Trabajo -Nombre 'Estado' -Fondo -Codigo $codigoEstado -Argumentos @($modulos) -AlTerminar {
        param($res, $err)
        if ($err -or -not $res) { return }
        $e = @($res)[0]
        $verde = '#16A34A'; $ambar = '#D97706'; $rojo = '#DC2626'

        if ($e.DefenderActivo) {
            if ($e.TiempoReal) { $ui.TxtAntivirus.Text = 'Defender activo'; $ui.PuntoAntivirus.Fill = Get-Pincel $verde }
            else { $ui.TxtAntivirus.Text = 'Tiempo real apagado'; $ui.PuntoAntivirus.Fill = Get-Pincel $rojo }
            $sub = "Firmas de hace $($e.Firmas) días"
            if ($e.Firmas -gt 3) { $ui.PuntoAntivirus.Fill = Get-Pincel $ambar }
            if ($e.Tamper -eq $false) { $sub += ' · protección contra alteraciones desactivada' }
            $ui.TxtAntivirusSub.Text = $sub
        } elseif ($e.OtroAV) {
            $ui.TxtAntivirus.Text = $e.OtroAV; $ui.TxtAntivirusSub.Text = 'Antivirus de terceros'; $ui.PuntoAntivirus.Fill = Get-Pincel $verde
        } else {
            $ui.TxtAntivirus.Text = 'Sin antivirus activo'; $ui.TxtAntivirusSub.Text = 'Activa Microsoft Defender cuanto antes'; $ui.PuntoAntivirus.Fill = Get-Pincel $rojo
        }

        if ($e.FirewallTotal -gt 0 -and $e.FirewallActivos -eq $e.FirewallTotal) {
            $ui.TxtFirewall.Text = 'Activo'; $ui.TxtFirewallSub.Text = "En los $($e.FirewallTotal) perfiles de red"; $ui.PuntoFirewall.Fill = Get-Pincel $verde
        } elseif ($e.FirewallTotal -gt 0) {
            $ui.TxtFirewall.Text = 'Parcialmente apagado'; $ui.TxtFirewallSub.Text = "Activo en $($e.FirewallActivos) de $($e.FirewallTotal) perfiles"; $ui.PuntoFirewall.Fill = Get-Pincel $rojo
        } else {
            $ui.TxtFirewall.Text = 'Desconocido'; $ui.TxtFirewallSub.Text = 'No se pudo consultar'; $ui.PuntoFirewall.Fill = Get-Pincel $ambar
        }

        $script:EstadoMonitor = $e
        if ($e.Instalado) {
            $enMarcha = $e.MonitorEstado -eq 'Running'
            $ui.TxtProteccion.Text = 'Instalada'
            $ui.TxtProteccionSub.Text = $(if ($enMarcha) { 'Monitor vigilando en segundo plano' } else { 'Monitor detenido: arráncalo en «Monitor y alertas»' })
            $ui.PuntoProteccion.Fill = Get-Pincel $(if ($enMarcha) { $verde } else { $ambar })
            $ui.TxtMonitorEstado.Text = $(if ($enMarcha) { 'Vigilando en segundo plano' } else { 'Instalado, pero detenido' })
            $ui.TxtMonitorSub.Text = 'Arranca solo al iniciar sesión. Auditoría automática los domingos a las 11:00.'
            $ui.PuntoMonitor.Fill = Get-Pincel $(if ($enMarcha) { $verde } else { $ambar })
        } else {
            $ui.TxtProteccion.Text = 'No instalada'
            $ui.TxtProteccionSub.Text = 'Instálala para recibir alertas sin tener Guardián abierto'
            $ui.PuntoProteccion.Fill = Get-Pincel $ambar
            $ui.TxtMonitorEstado.Text = 'No instalado'
            $ui.TxtMonitorSub.Text = 'Pulsa «Instalar protección permanente» para que el monitor arranque solo y se haga una auditoría cada semana.'
            $ui.PuntoMonitor.Fill = Get-Pincel '#94A3B8'
        }
        $ui.BtnInstalar.Content = $(if ($e.Instalado) { 'Reinstalar / actualizar' } else { 'Instalar protección permanente' })
        $ui.BtnIniciarMonitor.IsEnabled = $e.Instalado -and $e.MonitorEstado -ne 'Running'
        $ui.BtnDetenerMonitor.IsEnabled = $e.Instalado -and $e.MonitorEstado -eq 'Running'
        $ui.BtnDesinstalar.IsEnabled = $e.Instalado
    }
    Update-PanelAlertas
}

# ---------------------------------------------------------------------------
#  Auditoría
# ---------------------------------------------------------------------------
$tablaAuditoria = New-Object System.Data.DataTable
foreach ($c in 'Estado', 'EstadoTexto', 'Categoria', 'Descripcion', 'Texto') { [void]$tablaAuditoria.Columns.Add($c, [string]) }
[void]$tablaAuditoria.Columns.Add('Orden', [int])
$ui.GridAuditoria.ItemsSource = $tablaAuditoria.DefaultView

function Show-Auditoria {
    $tablaAuditoria.Rows.Clear()
    $a = $script:UltimaAuditoria
    if (-not $a) { $ui.VacioAuditoria.Visibility = 'Visible'; return }
    $etq = @{ Cumple = 'Correcto'; NoCumple = 'Corregir'; Aviso = 'Revisar'; Info = 'Info'; NoAplica = 'No aplica'; Error = 'Error' }
    $orden = @{ NoCumple = 0; Aviso = 1; Error = 2; Cumple = 3; Info = 4; NoAplica = 5 }
    foreach ($r in @($a.Resultados)) {
        $partes = @()
        if ($r.Detalle) { $partes += "$($r.Detalle)" }
        if ($r.Recomendacion) { $partes += "→ $($r.Recomendacion)" }
        $desc = "$($r.Descripcion)"
        if ($r.Nivel) { $desc += "  [$($nombresNivel["$($r.Nivel)"])]" }
        [void]$tablaAuditoria.Rows.Add("$($r.Estado)", $etq["$($r.Estado)"], "$($r.Categoria)", $desc, ($partes -join "`n"), [int]$orden["$($r.Estado)"])
    }
    $tablaAuditoria.DefaultView.Sort = 'Orden ASC, Categoria ASC'
    $ui.VacioAuditoria.Visibility = 'Collapsed'
    Update-FiltroAuditoria
}

function Update-FiltroAuditoria {
    $f = @()
    switch ($ui.CmbFiltroAuditoria.SelectedIndex) {
        1 { $f += "Estado IN ('NoCumple','Aviso','Error')" }
        2 { $f += "Estado = 'Cumple'" }
    }
    $b = $ui.TxtBuscarAuditoria.Text
    if ($b) {
        $x = Format-FiltroLike $b
        $f += "(Descripcion LIKE '%$x%' OR Categoria LIKE '%$x%' OR Texto LIKE '%$x%')"
    }
    $tablaAuditoria.DefaultView.RowFilter = ($f -join ' AND ')
    $a = $script:UltimaAuditoria
    if ($a) { $ui.TxtResumenAuditoria.Text = "Nota $($a.Nota) · $($a.Puntuacion)/100 · mostrando $($tablaAuditoria.DefaultView.Count) de $($tablaAuditoria.Rows.Count)" }
}

function Start-Auditoria {
    Start-Trabajo -Nombre 'Auditoría de seguridad' -Argumentos @($modulos) -Codigo {
        param($m)
        & (Join-Path $m 'Auditoria.ps1') -SinAbrir | Out-Null
    } -AlTerminar {
        param($res, $err)
        Update-PanelAuditoria
        Show-Auditoria
        Update-Estado
    }
}

# ---------------------------------------------------------------------------
#  Endurecimiento
# ---------------------------------------------------------------------------
$tablaMedidas = New-Object System.Data.DataTable
[void]$tablaMedidas.Columns.Add('Aplicar', [bool])
[void]$tablaMedidas.Columns.Add('Marcable', [bool])
foreach ($c in 'Estado', 'EstadoTexto', 'Nivel', 'NivelTexto', 'Categoria', 'Descripcion', 'Nota', 'Id') { [void]$tablaMedidas.Columns.Add($c, [string]) }
[void]$tablaMedidas.Columns.Add('NivelOrden', [int])
[void]$tablaMedidas.Columns.Add('Excluida', [bool])
$ui.GridMedidas.ItemsSource = $tablaMedidas.DefaultView

function Update-ResumenMedidas {
    $total = $tablaMedidas.Rows.Count
    if (-not $total) { $ui.TxtResumenMedidas.Text = ''; return }
    $cumple = @($tablaMedidas.Rows | Where-Object { $_['Estado'] -eq 'Cumple' }).Count
    $pend = @($tablaMedidas.Rows | Where-Object { $_['Estado'] -eq 'NoCumple' }).Count
    $marcadas = @($tablaMedidas.DefaultView | Where-Object { $_['Aplicar'] -eq $true }).Count
    $ui.TxtResumenMedidas.Text = "$cumple de $total cumplidas · $pend pendientes · $marcadas marcadas"
}

function Set-MarcasNivel {
    $limite = $ui.CmbNivel.SelectedIndex + 1
    foreach ($v in $tablaMedidas.DefaultView) {
        $v['Aplicar'] = ([bool]$v['Marcable'] -and [int]$v['NivelOrden'] -le $limite -and -not [bool]$v['Excluida'])
        $v.EndEdit()
    }
    Update-ResumenMedidas
}

function Start-ComprobarMedidas {
    Start-Trabajo -Nombre 'Comprobando medidas de seguridad' -Argumentos @($modulos) -Codigo {
        param($m)
        Import-Module (Join-Path $m 'Comun.psm1') -DisableNameChecking
        $cfg = Get-GuardianConfig
        $cat = @(Get-CatalogoGuardian -Config $cfg)
        $i = 0
        foreach ($a in $cat) {
            $i++
            Write-Host ("[{0,2}/{1}] {2}" -f $i, $cat.Count, $a.Descripcion) -ForegroundColor DarkGray
            [pscustomobject]@{
                Id = $a.Id; Nivel = $a.Nivel; Categoria = $a.Categoria; Descripcion = $a.Descripcion; Nota = $a.Nota
                Estado = (Test-AccionGuardian -Accion $a); Excluida = ($cfg.Excluir -contains $a.Id); Reinicio = [bool]$a.Reinicio
            }
        }
    } -AlTerminar {
        param($res, $err)
        if ($err) { return }
        $tablaMedidas.Rows.Clear()
        $etq = @{ Cumple = 'Cumple'; NoCumple = 'Pendiente'; NoAplica = 'No aplica'; Error = 'Error' }
        foreach ($r in @($res)) {
            $nota = "$($r.Nota)"
            if ($r.Reinicio) { $nota = ("$nota Requiere reiniciar.").Trim() }
            if ($r.Excluida) { $nota = ("Excluida en Ajustes. $nota").Trim() }
            $orden = [array]::IndexOf($clavesNivel, "$($r.Nivel)") + 1
            $marcable = $r.Estado -in @('NoCumple', 'Error')
            [void]$tablaMedidas.Rows.Add($false, $marcable, "$($r.Estado)", $etq["$($r.Estado)"], "$($r.Nivel)", $nombresNivel["$($r.Nivel)"],
                "$($r.Categoria)", "$($r.Descripcion)", $nota, "$($r.Id)", $orden, [bool]$r.Excluida)
        }
        $tablaMedidas.DefaultView.Sort = 'NivelOrden ASC, Categoria ASC'
        $ui.VacioMedidas.Visibility = $(if ($tablaMedidas.Rows.Count) { 'Collapsed' } else { 'Visible' })
        Set-MarcasNivel
    }
}

function Update-Respaldos {
    $lista = @(Get-ChildItem -LiteralPath (Join-Path $datos 'respaldos') -Filter 'respaldo_*.json' -ErrorAction SilentlyContinue |
            Sort-Object Name -Descending | ForEach-Object {
                $n = '?'; $nivel = ''
                try { $j = Get-Content -LiteralPath $_.FullName -Raw -Encoding UTF8 | ConvertFrom-Json; $n = @($j.Entradas).Count; $nivel = "$($j.Nivel)" } catch { }
                [pscustomobject]@{ Ruta = $_.FullName; Texto = "$($_.LastWriteTime.ToString('dd/MM/yyyy HH:mm')) · nivel $nivel · $n cambios" }
            })
    $ui.CmbRespaldos.ItemsSource = $lista
    if ($lista.Count) { $ui.CmbRespaldos.SelectedIndex = 0; $ui.BtnDeshacer.IsEnabled = $true }
    else { $ui.BtnDeshacer.IsEnabled = $false }
}

function Start-Aplicar {
    $ui.GridMedidas.CommitEdit() | Out-Null
    $filas = @($tablaMedidas.DefaultView | Where-Object { $_['Aplicar'] -eq $true })
    if ($filas.Count -eq 0) { Show-Mensaje 'No hay ninguna medida marcada. Usa «Marcar pendientes del nivel» o marca las casillas.'; return }
    $notas = @($filas | Where-Object { $_['Nota'] } | ForEach-Object { "• $($_['Descripcion']): $($_['Nota'])" } | Select-Object -First 8)
    $txt = "Se aplicarán $($filas.Count) medidas de seguridad.`n`nAntes se creará un punto de restauración y un respaldo para poder deshacerlo."
    if ($notas.Count) { $txt += "`n`nA tener en cuenta:`n" + ($notas -join "`n") }
    $txt += "`n`n¿Continuar?"
    if (-not (Confirm-Accion $txt)) { return }
    $ids = [string[]]@($filas | ForEach-Object { "$($_['Id'])" })
    Start-Trabajo -Nombre 'Aplicando medidas de seguridad' -Argumentos @($modulos, $ids) -Codigo {
        param($m, $ids)
        & (Join-Path $m 'Endurecimiento.ps1') -Ids $ids -SinConfirmar
    } -AlTerminar {
        param($res, $err)
        Update-Respaldos
        if (-not $err) {
            $reinicio = @($tablaMedidas.DefaultView | Where-Object { $_['Aplicar'] -eq $true -and "$($_['Nota'])" -like '*Requiere reiniciar*' }).Count
            $msg = 'Medidas aplicadas. El detalle está en el panel Actividad.'
            if ($reinicio) { $msg += "`n`nAlgunos cambios necesitan reiniciar el equipo para surtir efecto." }
            Show-Mensaje $msg
        }
        Start-ComprobarMedidas
    }
}

function Start-Deshacer {
    $r = $ui.CmbRespaldos.SelectedItem
    if (-not $r) { return }
    if (-not (Confirm-Accion "¿Deshacer los cambios del respaldo del $($r.Texto)?`n`nSe restaurarán los valores que había antes de aplicarlos." 'Warning')) { return }
    Start-Trabajo -Nombre 'Deshaciendo cambios' -Argumentos @($modulos, $r.Ruta) -Codigo {
        param($m, $f)
        & (Join-Path $m 'Endurecimiento.ps1') -Restaurar -Respaldo $f -SinConfirmar
    } -AlTerminar {
        param($res, $err)
        if (-not $err) { Show-Mensaje 'Cambios deshechos. Reinicia el equipo para que todo vuelva a su estado anterior.' }
        Start-ComprobarMedidas
    }
}

# ---------------------------------------------------------------------------
#  Análisis
# ---------------------------------------------------------------------------
$tablaAnalisis = New-Object System.Data.DataTable
foreach ($c in 'Tipo', 'Nombre', 'Motivo', 'Ruta', 'Comando', 'Firmante', 'SHA256') { [void]$tablaAnalisis.Columns.Add($c, [string]) }
$ui.GridAnalisis.ItemsSource = $tablaAnalisis.DefaultView

function Show-Analisis {
    $tablaAnalisis.Rows.Clear()
    $a = Get-UltimoInforme 'analisis'
    $script:UltimoAnalisis = $a
    if (-not $a) { $ui.VacioAnalisis.Visibility = 'Visible'; $ui.TxtResumenAnalisis.Text = ''; return }
    foreach ($h in @($a.Hallazgos)) {
        if (-not $h) { continue }
        $f = "$($h.Firmante)"; if (-not $f -and $h.Tipo -ne 'Defender') { $f = 'sin firma' }
        [void]$tablaAnalisis.Rows.Add("$($h.Tipo)", "$($h.Nombre)", "$($h.Motivo)", "$($h.Ruta)", "$($h.Comando)", $f, "$($h.SHA256)")
    }
    $n = $tablaAnalisis.Rows.Count
    $ui.TxtResumenAnalisis.Text = "$($a.FechaArchivo.ToString('dd/MM/yyyy HH:mm')) · $n elementos para revisar"
    if ($n -eq 0) {
        $ui.VacioAnalisis.Text = "Último análisis ($($a.FechaArchivo.ToString('dd/MM/yyyy HH:mm'))): no se encontró nada sospechoso."
        $ui.VacioAnalisis.Visibility = 'Visible'
    } else { $ui.VacioAnalisis.Visibility = 'Collapsed' }
}

function Start-Analisis {
    param([string]$Escaneo)
    if ($Escaneo -eq 'SinConexion') {
        if (-not (Confirm-Accion "El examen sin conexión REINICIA el equipo ahora y tarda unos 15 minutos.`nGuarda tu trabajo antes de continuar.`n`n¿Reiniciar y examinar?" 'Warning')) { return }
        Start-Trabajo -Nombre 'Programando examen sin conexión' -Codigo { Start-MpWDOScan }
        return
    }
    $sinProc = -not [bool]$ui.ChkProcesos.IsChecked
    $sinPer = -not [bool]$ui.ChkPersistencia.IsChecked
    Start-Trabajo -Nombre 'Buscando malware' -Argumentos @($modulos, $Escaneo, $sinProc, $sinPer) -Codigo {
        param($m, $e, $sp, $sper)
        & (Join-Path $m 'Analisis.ps1') -Escaneo $e -SinProcesos:$sp -SinPersistencia:$sper -SinAbrir
    } -AlTerminar {
        param($res, $err)
        Show-Analisis
        if (-not $err) {
            $n = $tablaAnalisis.Rows.Count
            if ($n) { Show-Mensaje "El análisis encontró $n elementos para revisar.`n`nQue aparezcan no significa que sean malware: comprueba si reconoces cada programa y consulta su huella en VirusTotal." 'Warning' }
            else { Show-Mensaje 'Análisis terminado: no se encontró nada sospechoso.' }
        }
    }
}

function Get-FilaAnalisis { return $ui.GridAnalisis.SelectedItem }

# ---------------------------------------------------------------------------
#  Monitor y alertas
# ---------------------------------------------------------------------------
$tablaAlertas = New-Object System.Data.DataTable
foreach ($c in 'Estado', 'EstadoTexto', 'Fecha', 'Texto') { [void]$tablaAlertas.Columns.Add($c, [string]) }
[void]$tablaAlertas.Columns.Add('Orden', [int])
$ui.GridAlertas.ItemsSource = $tablaAlertas.DefaultView

function Get-Alertas {
    if (-not (Test-Path -LiteralPath $rutaAlertas)) { return @() }
    $lineas = @(Get-Content -LiteralPath $rutaAlertas -Tail 300 -Encoding UTF8 -ErrorAction SilentlyContinue)
    [array]::Reverse($lineas)
    foreach ($l in $lineas) {
        if ($l -match '^\uFEFF?(\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2})\s+\[(\w+)\]\s+(.*)$') {
            $f = [datetime]::ParseExact($Matches[1], 'yyyy-MM-dd HH:mm:ss', $null)
            [pscustomobject]@{ FechaReal = $f; Estado = $Matches[2]; Texto = $Matches[3] }
        }
    }
}

function Show-Alertas {
    $tablaAlertas.Rows.Clear()
    $etq = @{ Critica = 'Crítica'; Alta = 'Alta'; Media = 'Media'; Baja = 'Baja' }
    $orden = @{ Critica = 0; Alta = 1; Media = 2; Baja = 3 }
    $lista = @(Get-Alertas)
    foreach ($a in $lista) {
        $e = "$($a.Estado)"
        $o = 4; if ($orden.ContainsKey($e)) { $o = $orden[$e] }
        $t = $e; if ($etq.ContainsKey($e)) { $t = $etq[$e] }
        [void]$tablaAlertas.Rows.Add($e, $t, $a.FechaReal.ToString('dd/MM/yyyy HH:mm:ss'), $a.Texto, $o)
    }
    $ui.VacioAlertas.Visibility = $(if ($lista.Count) { 'Collapsed' } else { 'Visible' })
    $ui.TxtResumenAlertas.Text = $(if ($lista.Count) { "$($lista.Count) alertas (las más recientes primero)" } else { '' })
    Update-PanelAlertas
}

function Start-Tareas {
    param([switch]$Desinstalar)
    if ($Desinstalar) {
        if (-not (Confirm-Accion "¿Desinstalar la protección permanente?`n`nSe eliminarán las tareas programadas y la copia de Program Files. Los informes se conservan." 'Warning')) { return }
        $codigo = { param($m) & (Join-Path $m 'Tareas.ps1') -Desinstalar -SinConfirmar }
        $nombre = 'Desinstalando protección permanente'
    } else {
        if (-not (Confirm-Accion "Se copiará Guardián a «$rutaInstalada» y se crearán dos tareas programadas:`n`n• Monitor: al iniciar sesión, en segundo plano.`n• Auditoría: los domingos a las 11:00.`n`nTambién se añadirá un acceso directo en el menú Inicio. ¿Continuar?")) { return }
        $codigo = { param($m) & (Join-Path $m 'Tareas.ps1') -Instalar -SinConfirmar }
        $nombre = 'Instalando protección permanente'
    }
    Start-Trabajo -Nombre $nombre -Argumentos @($modulos) -Codigo $codigo -AlTerminar { param($res, $err) Update-Estado }
}

# ---------------------------------------------------------------------------
#  Ajustes
# ---------------------------------------------------------------------------
$severidadesCfg = @('Baja', 'Media', 'Alta', 'Critica')

function Show-Ajustes {
    $cfg = Get-GuardianConfig
    $ui.TxtRutaConfig.Text = "Se guardan en $(Join-Path $raiz 'config.json')" +
        $(if ((Test-Path -LiteralPath (Join-Path $rutaInstalada 'config.json')) -and $raiz -ne $rutaInstalada) { ' y en la copia instalada en Program Files.' } else { '.' })
    $i = [array]::IndexOf($clavesNivel, "$($cfg.Nivel)"); if ($i -lt 0) { $i = 1 }
    $ui.CmbCfgNivel.SelectedIndex = $i
    $ui.CmbNivel.SelectedIndex = $i
    $ui.CmbCfgASR.SelectedIndex = $(if ("$($cfg.ModoASR)" -eq 'Auditar') { 1 } else { 0 })
    $ui.TxtCfgExcluir.Text = (@($cfg.Excluir) | Where-Object { $_ }) -join "`r`n"
    $ui.TxtCfgIntervalo.Text = "$($cfg.Monitor.IntervaloSegundos)"
    $ui.TxtCfgUmbral.Text = "$($cfg.Monitor.UmbralInicioFallido)"
    $ui.TxtCfgVentana.Text = "$($cfg.Monitor.VentanaMinutos)"
    $ui.ChkCfgNotificaciones.IsChecked = [bool]$cfg.Monitor.Notificaciones
    $s = [array]::IndexOf($severidadesCfg, "$($cfg.Monitor.SeveridadMinimaNotificar)"); if ($s -lt 0) { $s = 1 }
    $ui.CmbCfgSeveridad.SelectedIndex = $s
    $ui.TxtCfgWebhook.Text = "$($cfg.Monitor.Webhook)"
}

function Save-Ajustes {
    $num = @{}
    foreach ($par in @(@('TxtCfgIntervalo', 'Revisar cada', 10, 86400), @('TxtCfgUmbral', 'Contraseñas fallidas', 1, 1000), @('TxtCfgVentana', 'Ventana', 1, 1440))) {
        $v = 0
        if (-not [int]::TryParse($ui[$par[0]].Text.Trim(), [ref]$v) -or $v -lt $par[2] -or $v -gt $par[3]) {
            Show-Mensaje "«$($par[1])» debe ser un número entre $($par[2]) y $($par[3])." 'Warning'; return
        }
        $num[$par[0]] = $v
    }
    $web = $ui.TxtCfgWebhook.Text.Trim()
    if ($web -and $web -notmatch '^https://') { Show-Mensaje 'El webhook debe ser una dirección https://' 'Warning'; return }
    $excluir = @($ui.TxtCfgExcluir.Text -split "`r?`n" | ForEach-Object { $_.Trim() } | Where-Object { $_ })
    $cfg = [ordered]@{
        Nivel   = $clavesNivel[[Math]::Max(0, $ui.CmbCfgNivel.SelectedIndex)]
        ModoASR = $(if ($ui.CmbCfgASR.SelectedIndex -eq 1) { 'Auditar' } else { 'Bloquear' })
        Excluir = $excluir
        Monitor = [ordered]@{
            IntervaloSegundos        = $num['TxtCfgIntervalo']
            UmbralInicioFallido      = $num['TxtCfgUmbral']
            VentanaMinutos           = $num['TxtCfgVentana']
            Notificaciones           = [bool]$ui.ChkCfgNotificaciones.IsChecked
            SeveridadMinimaNotificar = $severidadesCfg[[Math]::Max(0, $ui.CmbCfgSeveridad.SelectedIndex)]
            Webhook                  = $web
        }
    }
    $json = [pscustomobject]$cfg | ConvertTo-Json -Depth 4
    $utf8 = New-Object System.Text.UTF8Encoding $false
    $destinos = @(Join-Path $raiz 'config.json')
    $instalada = Join-Path $rutaInstalada 'config.json'
    if ((Test-Path -LiteralPath $instalada) -and $raiz -ne $rutaInstalada) { $destinos += $instalada }
    foreach ($d in $destinos) { [IO.File]::WriteAllText($d, $json, $utf8) }
    $msg = 'Ajustes guardados.'
    if ($destinos.Count -gt 1 -or $raiz -eq $rutaInstalada) { $msg += "`n`nEl monitor instalado usará la nueva configuración la próxima vez que arranque (pulsa Detener e Iniciar en «Monitor y alertas» para aplicarla ya)." }
    Show-Mensaje $msg
    Set-Estado 'Ajustes guardados'
}

function Test-Webhook {
    $u = $ui.TxtCfgWebhook.Text.Trim()
    if (-not $u) { Show-Mensaje 'Escribe primero la URL del webhook.'; return }
    if ($u -notmatch '^https://') { Show-Mensaje 'El webhook debe ser una dirección https://' 'Warning'; return }
    Start-Trabajo -Nombre 'Probando webhook' -Argumentos @($u, $env:COMPUTERNAME) -Codigo {
        param($u, $equipo)
        $msg = "Guardián de Seguridad ($equipo): mensaje de prueba. Si lo ves, las alertas llegarán aquí."
        $cuerpo = @{ content = $msg; text = $msg } | ConvertTo-Json -Compress
        Invoke-RestMethod -Uri $u -Method Post -Body ([Text.Encoding]::UTF8.GetBytes($cuerpo)) -ContentType 'application/json; charset=utf-8' -TimeoutSec 15 | Out-Null
        Write-Host 'Mensaje de prueba enviado.' -ForegroundColor Green
    } -AlTerminar {
        param($res, $err)
        if ($err) { Show-Mensaje "No se pudo enviar: $($err.Message)" 'Warning' } else { Show-Mensaje 'Mensaje de prueba enviado. Comprueba que ha llegado.' }
    }
}

# ---------------------------------------------------------------------------
#  Navegación y eventos
# ---------------------------------------------------------------------------
$script:Visitadas = @{}
$manejadorNav = {
    param($s, $e)
    $i = [int]$s.Tag
    $ui.Paginas.SelectedIndex = $i
    if (-not $script:Visitadas[$i]) {
        $script:Visitadas[$i] = $true
        if ($i -eq 2 -and $tablaMedidas.Rows.Count -eq 0 -and -not $script:Ocupado) { Start-ComprobarMedidas }
    }
    if ($i -eq 4) { Show-Alertas }
    if ($i -eq 5) { Show-Ajustes }
}
foreach ($n in 'NavPanel', 'NavAuditoria', 'NavEndurecer', 'NavAnalisis', 'NavMonitor', 'NavAjustes') { $ui[$n].Add_Checked($manejadorNav) }

$script:Acciones = @{}
$manejadorClic = { param($s, $e) Invoke-AccionInterfaz $s.Name }
function Invoke-AccionInterfaz([string]$Nombre) {
    try { & $script:Acciones[$Nombre] }
    catch { Show-Mensaje "Ha ocurrido un error: $($_.Exception.Message)" 'Error' }
}
function Add-Clic([string]$Nombre, [scriptblock]$Accion) {
    $script:Acciones[$Nombre] = $Accion
    $ui[$Nombre].Add_Click($manejadorClic)
}

# Panel
Add-Clic 'BtnPanelAuditar' { Start-Auditoria }
Add-Clic 'BtnPanelInforme' { if ($script:UltimaAuditoria) { Open-Ruta $script:UltimaAuditoria.ArchivoHtml } else { Show-Mensaje 'Todavía no hay ninguna auditoría.' } }
Add-Clic 'BtnIrEndurecer' { $ui.NavEndurecer.IsChecked = $true }
Add-Clic 'BtnExamenRapido' { $ui.NavAnalisis.IsChecked = $true; $ui.CmbEscaneo.SelectedIndex = 0; Start-Analisis -Escaneo 'Rapido' }
Add-Clic 'BtnAbrirCarpeta' { Start-Process explorer.exe $datos }
Add-Clic 'BtnRefrescar' { Update-Estado; Update-PanelAuditoria; Set-Estado 'Estado actualizado' }
Add-Clic 'BtnActualizar' {
    Start-Trabajo -Nombre 'Actualizando antivirus' -Codigo {
        try { Update-MpSignature -ErrorAction Stop; Write-Host 'Firmas de Microsoft Defender actualizadas.' -ForegroundColor Green }
        catch { Write-Host "Defender: $($_.Exception.Message)" -ForegroundColor Yellow }
        [bool](Get-Command winget.exe -ErrorAction SilentlyContinue)
    } -AlTerminar {
        param($res, $err)
        Update-Estado
        if (@($res)[-1] -eq $true) {
            if (Confirm-Accion "Firmas del antivirus actualizadas.`n`n¿Actualizar también las aplicaciones instaladas con winget? Se abrirá una ventana con el progreso.") {
                Start-Process -FilePath (Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe') -ArgumentList @(
                    '-NoProfile', '-NoExit', '-Command',
                    'winget upgrade --all --include-unknown --accept-package-agreements --accept-source-agreements; Write-Host; Write-Host ''Terminado. Ya puedes cerrar esta ventana.'' -ForegroundColor Green')
            }
        } else { Show-Mensaje 'Firmas del antivirus actualizadas. winget no está disponible para actualizar las aplicaciones (instala «Instalador de aplicación» desde Microsoft Store).' }
    }
}

# Auditoría
Add-Clic 'BtnAuditar' { Start-Auditoria }
Add-Clic 'BtnInformeAuditoria' { if ($script:UltimaAuditoria) { Open-Ruta $script:UltimaAuditoria.ArchivoHtml } else { Show-Mensaje 'Todavía no hay ninguna auditoría.' } }
$ui.CmbFiltroAuditoria.Add_SelectionChanged({ Update-FiltroAuditoria })
$ui.TxtBuscarAuditoria.Add_TextChanged({ Update-FiltroAuditoria })

# Endurecer
Add-Clic 'BtnComprobarMedidas' { Start-ComprobarMedidas }
Add-Clic 'BtnMarcarNivel' { Set-MarcasNivel }
Add-Clic 'BtnDesmarcar' { foreach ($v in $tablaMedidas.DefaultView) { $v['Aplicar'] = $false; $v.EndEdit() }; Update-ResumenMedidas }
Add-Clic 'BtnAplicar' { Start-Aplicar }
Add-Clic 'BtnDeshacer' { Start-Deshacer }
$tablaMedidas.Add_ColumnChanged({ param($s, $e) if ($e.Column.ColumnName -eq 'Aplicar') { Update-ResumenMedidas } })

# Análisis
Add-Clic 'BtnAnalizar' {
    $tipo = @('Rapido', 'Completo', 'SinConexion', 'Ninguno')[[Math]::Max(0, $ui.CmbEscaneo.SelectedIndex)]
    if ($tipo -eq 'Ninguno' -and -not $ui.ChkProcesos.IsChecked -and -not $ui.ChkPersistencia.IsChecked) { Show-Mensaje 'Elige al menos un tipo de revisión.'; return }
    Start-Analisis -Escaneo $tipo
}
Add-Clic 'BtnInformeAnalisis' { if ($script:UltimoAnalisis) { Open-Ruta $script:UltimoAnalisis.ArchivoHtml } else { Show-Mensaje 'Todavía no hay ningún análisis.' } }
$ui.GridAnalisis.Add_SelectionChanged({
        $f = Get-FilaAnalisis
        if (-not $f) { return }
        $t = @()
        if ($f['Ruta']) { $t += "Ruta:     $($f['Ruta'])" }
        if ($f['Comando']) { $t += "Comando:  $($f['Comando'])" }
        if ($f['SHA256']) { $t += "SHA-256:  $($f['SHA256'])" }
        $t += "Firmante: $($f['Firmante'])"
        $ui.TxtDetalleAnalisis.Text = $t -join "`r`n"
    })
Add-Clic 'BtnVirusTotal' {
    $f = Get-FilaAnalisis
    if (-not $f -or -not $f['SHA256']) { Show-Mensaje 'Selecciona un elemento con huella SHA-256.'; return }
    Start-Process "https://www.virustotal.com/gui/file/$($f['SHA256'])"
}
Add-Clic 'BtnAbrirUbicacion' {
    $f = Get-FilaAnalisis
    $r = $(if ($f) { "$($f['Ruta'])" } else { '' })
    if (-not $r -or -not (Test-Path -LiteralPath $r)) { Show-Mensaje 'El elemento seleccionado no tiene un archivo accesible.'; return }
    Start-Process explorer.exe "/select,`"$r`""
}
Add-Clic 'BtnCopiarHash' {
    $f = Get-FilaAnalisis
    if (-not $f -or -not $f['SHA256']) { Show-Mensaje 'Selecciona un elemento con huella SHA-256.'; return }
    [System.Windows.Clipboard]::SetText("$($f['SHA256'])")
    Set-Estado 'Huella SHA-256 copiada al portapapeles'
}

# Monitor
Add-Clic 'BtnInstalar' { Start-Tareas }
Add-Clic 'BtnDesinstalar' { Start-Tareas -Desinstalar }
Add-Clic 'BtnIniciarMonitor' { Start-ScheduledTask -TaskPath '\GuardianSeguridad\' -TaskName 'Monitor'; Start-Sleep -Milliseconds 800; Update-Estado }
Add-Clic 'BtnDetenerMonitor' { Stop-ScheduledTask -TaskPath '\GuardianSeguridad\' -TaskName 'Monitor'; Start-Sleep -Milliseconds 800; Update-Estado }
Add-Clic 'BtnMonitorConsola' {
    if ($script:EstadoMonitor -and $script:EstadoMonitor.MonitorEstado -eq 'Running') {
        Show-Mensaje 'El monitor ya se está ejecutando en segundo plano. Detenlo primero si quieres verlo en una consola.'; return
    }
    Start-Process -FilePath (Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe') `
        -ArgumentList @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-NoExit', '-File', "`"$(Join-Path $modulos 'Monitor.ps1')`"")
}
Add-Clic 'BtnRefrescarAlertas' { Show-Alertas; Update-Estado }
Add-Clic 'BtnAbrirAlertas' {
    if (Test-Path -LiteralPath $rutaAlertas) { Start-Process notepad.exe "`"$rutaAlertas`"" } else { Show-Mensaje 'Todavía no hay alertas registradas.' }
}

# Ajustes
Add-Clic 'BtnGuardarAjustes' { Save-Ajustes }
Add-Clic 'BtnRecargarAjustes' { Show-Ajustes; Set-Estado 'Cambios descartados' }
Add-Clic 'BtnProbarWebhook' { Test-Webhook }

# Cancelar
Add-Clic 'BtnCancelar' {
    foreach ($t in @($script:Trabajos | Where-Object { -not $_.Fondo })) { [void]$t.PS.BeginStop($null, $null) }
    Set-Estado 'Cancelando...'
}

# ---------------------------------------------------------------------------
#  Temporizadores y arranque
# ---------------------------------------------------------------------------
$temporizador = New-Object System.Windows.Threading.DispatcherTimer
$temporizador.Interval = [TimeSpan]::FromMilliseconds(200)
$temporizador.Add_Tick({ try { Update-Trabajos } catch { } })
$temporizador.Start()

$temporizadorAlertas = New-Object System.Windows.Threading.DispatcherTimer
$temporizadorAlertas.Interval = [TimeSpan]::FromSeconds(10)
$temporizadorAlertas.Add_Tick({
        try {
            if ($ui.Paginas.SelectedIndex -eq 4) { Show-Alertas } else { Update-PanelAlertas }
        } catch { }
    })
$temporizadorAlertas.Start()

$ventana.Add_Closing({
        param($s, $e)
        if ($script:Ocupado) {
            if (-not (Confirm-Accion "Hay una tarea en curso ($($script:TrabajoActual)). ¿Cerrar de todos modos?" 'Warning')) { $e.Cancel = $true; return }
        }
        $temporizador.Stop(); $temporizadorAlertas.Stop()
        foreach ($t in @($script:Trabajos)) { try { [void]$t.PS.BeginStop($null, $null) } catch { } }
    })

$cv = Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion' -ErrorAction SilentlyContinue
$ui.TxtEquipo.Text = $env:COMPUTERNAME
$ui.TxtSistema.Text = "$($cv.ProductName -replace 'Windows 10', $(if ([int]$cv.CurrentBuild -ge 22000) { 'Windows 11' } else { 'Windows 10' })) $($cv.DisplayVersion)"
$ui.TxtSubtitulo.Text = "Resumen del estado de protección de $env:COMPUTERNAME."
$ui.TxtConsejo.Text = $consejos[(Get-Random -Maximum $consejos.Count)]

Update-PanelAuditoria
Show-Auditoria
Show-Analisis
Update-Respaldos
Show-Ajustes
Update-Estado

$ventana.ShowDialog() | Out-Null
foreach ($t in @($script:Trabajos)) { try { $t.PS.Dispose(); $t.RS.Dispose() } catch { } }
