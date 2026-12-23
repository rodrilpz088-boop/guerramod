#Requires -Version 5.1
<#
.SYNOPSIS
    Aplica (o deshace) las medidas de seguridad del catálogo de Guardián.
.DESCRIPTION
    Antes de cambiar nada:
      1. comprueba qué medidas faltan,
      2. muestra el plan y pide confirmación,
      3. crea un punto de restauración del sistema,
      4. guarda el valor anterior de cada ajuste en un respaldo JSON.
    Con -Restaurar se deshacen los cambios a partir de ese respaldo.
.PARAMETER Nivel
    Basico, Recomendado o Estricto. Cada nivel incluye los anteriores. Por defecto, el de config.json.
.PARAMETER Ids
    Aplica solo estas medidas (identificadores del catálogo), sin tener en cuenta el nivel ni Excluir.
.PARAMETER Simular
    Solo muestra lo que se cambiaría.
.PARAMETER Restaurar
    Deshace los cambios del respaldo indicado en -Respaldo (o del más reciente).
.PARAMETER SinConfirmar
    No pide confirmación.
.EXAMPLE
    .\Endurecimiento.ps1 -Nivel Recomendado -Simular
.EXAMPLE
    .\Endurecimiento.ps1 -Restaurar
#>
[CmdletBinding()]
param(
    [ValidateSet('Basico', 'Recomendado', 'Estricto')][string]$Nivel,
    [string[]]$Ids,
    [switch]$Simular,
    [switch]$Restaurar,
    [string]$Respaldo,
    [switch]$SinConfirmar
)

$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'Comun.psm1') -Force -DisableNameChecking
Assert-Administrador

$cfg = Get-GuardianConfig
if (-not $Nivel) { $Nivel = "$($cfg.Nivel)" }
if ($Nivel -notin @('Basico', 'Recomendado', 'Estricto')) { $Nivel = 'Recomendado' }
$datos = Get-GuardianDatos
$carpetaRespaldos = Join-Path $datos 'respaldos'
$catalogo = Get-CatalogoGuardian -Config $cfg
$porId = @{}
foreach ($a in $catalogo) { $porId[$a.Id] = $a }

function Confirm-Guardian {
    param([string]$Pregunta)
    if ($SinConfirmar) { return $true }
    $r = Read-Host "$Pregunta (S/N)"
    return ($r -match '^\s*[sSyY]')
}

# ---------------------------------------------------------------------------
#  Restaurar
# ---------------------------------------------------------------------------
if ($Restaurar) {
    Write-Estado -Tipo Titulo -Texto 'Restaurar configuración'
    if (-not $Respaldo) {
        $archivos = @(Get-ChildItem -LiteralPath $carpetaRespaldos -Filter 'respaldo_*.json' -ErrorAction SilentlyContinue | Sort-Object Name -Descending)
        if ($archivos.Count -eq 0) { Write-Estado -Tipo Aviso -Texto 'No hay respaldos guardados.'; return }
        if (-not $SinConfirmar -and $archivos.Count -gt 1) {
            for ($i = 0; $i -lt [Math]::Min($archivos.Count, 10); $i++) { Write-Host ("  {0}. {1}" -f ($i + 1), $archivos[$i].Name) }
            $sel = Read-Host 'Número del respaldo a restaurar [1]'
            $n = 1
            if ($sel -and -not [int]::TryParse($sel, [ref]$n)) { $n = 1 }
            if ($n -lt 1 -or $n -gt $archivos.Count) { $n = 1 }
            $Respaldo = $archivos[$n - 1].FullName
        } else { $Respaldo = $archivos[0].FullName }
    }
    $r = Get-Content -LiteralPath $Respaldo -Raw -Encoding UTF8 | ConvertFrom-Json
    $entradas = @($r.Entradas)
    Write-Estado "Respaldo del $($r.Fecha) (nivel $($r.Nivel)) con $($entradas.Count) cambios."
    if (-not (Confirm-Guardian '¿Deshacer estos cambios?')) { Write-Estado 'Cancelado.'; return }

    $ok = 0; $fallos = 0
    [array]::Reverse($entradas)
    foreach ($e in $entradas) {
        $a = $porId[$e.Id]
        if (-not $a) { Write-Estado -Tipo Aviso -Texto "Medida desconocida en el respaldo: $($e.Id)"; $fallos++; continue }
        try {
            Restore-AccionGuardian -Accion $a -Datos $e.Datos
            Write-Estado -Tipo OK -Texto "Restaurado: $($a.Descripcion)"
            Write-RegistroGuardian "Restaurado $($a.Id) desde $Respaldo"
            $ok++
        } catch {
            Write-Estado -Tipo Riesgo -Texto "No se pudo restaurar $($a.Id): $($_.Exception.Message)"
            Write-RegistroGuardian "ERROR restaurando $($a.Id): $($_.Exception.Message)"
            $fallos++
        }
    }
    Write-Host ''
    Write-Estado "Restauradas $ok medidas, $fallos con problemas. Reinicia el equipo para que todo surta efecto."
    return
}

# ---------------------------------------------------------------------------
#  Aplicar
# ---------------------------------------------------------------------------
$limite = Get-OrdenNivel $Nivel
if ($Ids) {
    $seleccion = @($catalogo | Where-Object { $Ids -contains $_.Id })
    $desconocidas = @($Ids | Where-Object { -not $porId.ContainsKey($_) })
    if ($desconocidas.Count) { Write-Estado -Tipo Aviso -Texto "Identificadores desconocidos: $($desconocidas -join ', ')" }
    $Nivel = 'Personalizado'
} else {
    $seleccion = @($catalogo | Where-Object { (Get-OrdenNivel $_.Nivel) -le $limite })
}

Write-Estado -Tipo Titulo -Texto "Endurecimiento - nivel $Nivel"
Write-Estado 'Comprobando el estado actual...'

$pendientes = New-Object System.Collections.Generic.List[object]
foreach ($a in $seleccion) {
    if (-not $Ids -and $cfg.Excluir -contains $a.Id) { Write-Estado -Tipo NoAplica -Texto "$($a.Descripcion) (excluida en config.json)"; continue }
    $e = Test-AccionGuardian -Accion $a
    switch ($e) {
        'Cumple'   { Write-Estado -Tipo OK -Texto $a.Descripcion }
        'NoAplica' { Write-Estado -Tipo NoAplica -Texto "$($a.Descripcion) (no aplica en este equipo)" }
        'Error'    { Write-Estado -Tipo Aviso -Texto "$($a.Descripcion) (no se pudo comprobar)" }
        default    { Write-Estado -Tipo Riesgo -Texto $a.Descripcion; $pendientes.Add($a) }
    }
}

if ($pendientes.Count -eq 0) {
    Write-Host ''
    Write-Estado -Tipo OK -Texto "El equipo ya cumple todas las medidas del nivel $Nivel."
    return
}

Write-Estado -Tipo Titulo -Texto "Se aplicarán $($pendientes.Count) cambios"
foreach ($a in $pendientes) {
    Write-Host "  - [$($a.Id)] $($a.Descripcion)"
    if ($a.Nota) { Write-Host "      Nota: $($a.Nota)" -ForegroundColor DarkYellow }
}

if ($Simular) { Write-Host ''; Write-Estado 'Simulación: no se ha cambiado nada.'; return }
Write-Host ''
if (-not (Confirm-Guardian '¿Aplicar estos cambios?')) { Write-Estado 'Cancelado.'; return }

# Punto de restauración del sistema (red de seguridad adicional al respaldo JSON)
try {
    Enable-ComputerRestore -Drive "$env:SystemDrive\" -ErrorAction SilentlyContinue
    Checkpoint-Computer -Description 'Guardian de Seguridad - antes de endurecer' -RestorePointType MODIFY_SETTINGS -ErrorAction Stop -WarningAction SilentlyContinue
    Write-Estado -Tipo OK -Texto 'Punto de restauración del sistema creado.'
} catch {
    Write-Estado -Tipo Aviso -Texto "No se pudo crear el punto de restauración ($($_.Exception.Message)). Se usará solo el respaldo de Guardián."
}

$sello = (Get-Date).ToString('yyyyMMdd_HHmmss')
$rutaRespaldo = Join-Path $carpetaRespaldos "respaldo_$sello.json"
$respaldoObj = [ordered]@{
    Fecha    = (Get-Date).ToString('yyyy-MM-dd HH:mm:ss')
    Equipo   = $env:COMPUTERNAME
    Usuario  = "$env:USERDOMAIN\$env:USERNAME"
    Nivel    = $Nivel
    Entradas = New-Object System.Collections.Generic.List[object]
}

$aplicadas = 0; $fallidas = 0; $reinicio = $false
foreach ($a in $pendientes) {
    try {
        $previo = Backup-AccionGuardian -Accion $a
        $respaldoObj.Entradas.Add([pscustomobject]@{ Id = $a.Id; Datos = $previo })
        # Se guarda tras cada medida: si algo se interrumpe, el respaldo sigue siendo válido.
        [pscustomobject]$respaldoObj | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $rutaRespaldo -Encoding UTF8

        Invoke-AccionGuardian -Accion $a
        $tras = Test-AccionGuardian -Accion $a
        if ($tras -eq 'Cumple' -or $a.Reinicio) {
            Write-Estado -Tipo OK -Texto $a.Descripcion
            $aplicadas++
            if ($a.Reinicio) { $reinicio = $true }
            Write-RegistroGuardian "Aplicado $($a.Id)"
        } else {
            Write-Estado -Tipo Aviso -Texto "$($a.Descripcion) (aplicado, pero la comprobación sigue fallando: puede que lo bloquee una directiva de grupo o la protección contra alteraciones)"
            $fallidas++
            Write-RegistroGuardian "Aplicado sin efecto $($a.Id)"
        }
    } catch {
        Write-Estado -Tipo Riesgo -Texto "$($a.Descripcion): $($_.Exception.Message)"
        Write-RegistroGuardian "ERROR aplicando $($a.Id): $($_.Exception.Message)"
        $fallidas++
    }
}

Write-Host ''
Write-Estado -Tipo Titulo -Texto 'Resumen'
Write-Estado -Tipo OK -Texto "$aplicadas medidas aplicadas"
if ($fallidas) { Write-Estado -Tipo Aviso -Texto "$fallidas medidas con problemas (detalles en $(Join-Path $datos 'registros\guardian.log'))" }
Write-Estado "Respaldo para deshacer: $rutaRespaldo"
if ($reinicio) { Write-Estado -Tipo Aviso -Texto 'Algunos cambios necesitan reiniciar el equipo.' }
