# Guardián de Seguridad para Windows

Kit de ciberseguridad para Windows 10 y 11 escrito en PowerShell, sin instalar nada de terceros.
Usa lo que ya trae Windows (Defender, firewall, auditoría, registro de eventos) y lo configura, vigila y explica en español.

| Módulo | Qué hace | ¿Cambia el sistema? |
|---|---|---|
| **Auditoría** | Revisa más de 60 puntos y da una puntuación de 0 a 100 con informe HTML | No |
| **Endurecimiento** | Aplica 44 medidas de seguridad en 3 niveles, con respaldo para deshacerlas | Sí, tras confirmar |
| **Análisis** | Examen de Defender + procesos sospechosos + persistencia (lo que arranca solo) | No |
| **Monitor** | Vigila en tiempo real y avisa con notificaciones | No |
| **Protección permanente** | Deja el monitor y una auditoría semanal funcionando solos | Crea 2 tareas programadas |

## Cómo empezar

1. Descarga la carpeta `seguridad-windows` en el PC.
2. Haz doble clic en **`GuardianGUI.bat`** (interfaz gráfica) o en **`Iniciar.bat`** (menú de consola) y acepta el aviso de permisos de administrador.
3. Orden recomendado la primera vez:
   1. **Opción 1 – Auditoría**: mira tu nota de partida.
   2. **Opción 2 – Endurecer** con nivel *Recomendado*. Primero se muestra la lista de cambios y se pide confirmación.
   3. Reinicia el equipo.
   4. **Opción 1** otra vez para ver la mejora.
   5. **Opción 3 – Buscar malware**.
   6. **Opción 5 – Protección permanente**.

También se pueden usar los módulos sueltos desde PowerShell como administrador:

```powershell
powershell -ExecutionPolicy Bypass -File .\modulos\Auditoria.ps1
powershell -ExecutionPolicy Bypass -File .\modulos\Endurecimiento.ps1 -Nivel Recomendado -Simular
powershell -ExecutionPolicy Bypass -File .\modulos\Endurecimiento.ps1 -Restaurar
powershell -ExecutionPolicy Bypass -File .\modulos\Analisis.ps1 -Escaneo Completo
powershell -ExecutionPolicy Bypass -File .\modulos\Monitor.ps1 -UnaVez
powershell -ExecutionPolicy Bypass -File .\modulos\Tareas.ps1 -Instalar
```

Informes, alertas y respaldos se guardan en `C:\ProgramData\GuardianSeguridad\` (carpetas `informes`, `registros` y `respaldos`).

## Interfaz gráfica

`GuardianGUI.bat` abre una ventana con barra lateral y seis secciones:

| Sección | Qué ofrece |
|---|---|
| **Panel** | Nota de la última auditoría con los 3 problemas más importantes, estado del antivirus, firewall, protección permanente y alertas de las últimas 24 h, acciones rápidas y un consejo de seguridad |
| **Auditoría** | Tabla con todos los resultados, filtro "solo problemas", buscador y enlace al informe HTML |
| **Endurecer** | Todas las medidas con su estado. Marca las que quieras (o "marcar pendientes del nivel") y pulsa *Aplicar marcadas*. Abajo, el selector de respaldos para deshacer |
| **Buscar malware** | Elige el tipo de examen y qué revisar. Al seleccionar un hallazgo ves ruta, comando y SHA-256, y puedes consultarlo en VirusTotal, abrir su carpeta o copiar la huella |
| **Monitor y alertas** | Instalar, iniciar, detener o desinstalar la protección permanente, y la lista de alertas, que se refresca sola |
| **Ajustes** | Todo `config.json` en un formulario, con botón para probar el webhook |

Las tareas largas se ejecutan en segundo plano: la ventana no se congela, el panel **Actividad** muestra en directo lo que va haciendo y el botón **Cancelar** las detiene.
La interfaz usa exactamente los mismos módulos que el menú de consola, así que los resultados son idénticos. Al instalar la protección permanente se crea además un acceso directo *Guardian de Seguridad* en el menú Inicio. Desde el menú de consola, la opción **G** también abre la interfaz.

## 1. Auditoría

Comprueba, entre otras cosas:

- **Antivirus**: Defender activo con todos sus componentes, firmas al día, protección contra alteraciones, exclusiones sospechosas, detecciones recientes. Si usas otro antivirus, lo reconoce.
- **Actualizaciones**: si tu versión de Windows sigue recibiendo parches (Windows 10 dejó de recibirlos el 14/10/2025), cuándo se instaló la última actualización y si hay un reinicio pendiente.
- **Hardware y cifrado**: BitLocker, Secure Boot, TPM, integridad de memoria (HVCI), Credential Guard.
- **Cuentas**: número de administradores, cuentas sin contraseña, inicio de sesión automático con la contraseña en texto claro, nivel de UAC, bloqueo por intentos fallidos.
- **Red**: puertos abiertos peligrosos (RDP, SSH, VNC, bases de datos...), carpetas compartidas con "Todos", archivo `hosts` modificado, proxy configurado, SMBv1, LLMNR, firewall.
- **Persistencia**: programas de inicio, tareas programadas y suscripciones WMI sospechosas.
- **Copias**: puntos de restauración recientes.
- Además, el estado de cada una de las 44 medidas del catálogo de endurecimiento.

Cada punto pesa según su importancia. Nota: A (≥90), B (≥80), C (≥65), D (≥50), F.

## 2. Endurecimiento

Tres niveles acumulativos:

- **Básico** (19 medidas): sin efectos secundarios. UAC, firewall, Defender en tiempo real con protección en la nube y bloqueo de programas no deseados, SMBv1 eliminado, WDigest, autorun desactivado, extensiones de archivo visibles, cuenta Invitado desactivada, asistencia remota desactivada...
- **Recomendado** (+18): reglas ASR de Defender (bloquean macros maliciosas, scripts ofuscados, robo de credenciales de LSASS, ransomware...), protección de red, protección de LSA, LLMNR desactivado, PowerShell 2.0 eliminado, Escritorio remoto desactivado, bloqueo de cuenta tras 10 intentos, política de auditoría completa, registro de scripts de PowerShell, registros de eventos más grandes, SmartScreen, bloqueo de pantalla por inactividad, protección contra PrintNightmare...
- **Estricto** (+7): acceso controlado a carpetas (anti-ransomware), firma SMB obligatoria, solo NTLMv2, Windows Script Host desactivado, UAC para cualquier elevación, contraseñas de 12 caracteres.

Antes de cambiar nada:

1. Comprueba qué medidas faltan y **solo toca esas**.
2. Muestra la lista con las posibles consecuencias y pide confirmación (`-Simular` solo muestra la lista).
3. Crea un **punto de restauración del sistema**.
4. Guarda el valor anterior de cada ajuste en `respaldos\respaldo_FECHA.json`.

**Para deshacer:** opción 7 del menú (o `Endurecimiento.ps1 -Restaurar`) y reiniciar.

### Excluir medidas

Si una medida te molesta (por ejemplo, usas Escritorio remoto), añade su identificador a `Excluir` en `config.json`. Los identificadores aparecen entre corchetes al endurecer y en la columna "Detalle" del informe de auditoría:

```json
"Excluir": ["Remoto.RDPDesactivado", "Ejecucion.SinWindowsScriptHost"]
```

## 3. Análisis de malware

- Actualiza las firmas y lanza un examen **rápido**, **completo** o **sin conexión** (reinicia y examina antes de que arranque Windows; útil contra rootkits).
- Revisa todos los procesos: firma digital, si se ejecutan desde carpetas temporales o de usuario, líneas de comandos típicas de malware (PowerShell codificado, `mshta`, `regsvr32`, `certutil`...), Office lanzando consolas, procesos que imitan a `svchost`/`lsass` desde otra carpeta y sus conexiones a Internet.
- Revisa la persistencia: claves Run/RunOnce de todos los usuarios, carpetas de Inicio, tareas programadas, servicios (incluidas rutas sin comillas que permiten escalar privilegios), WMI, Winlogon, IFEO y AppInit_DLLs.
- De cada elemento sospechoso calcula el SHA-256 y enlaza su búsqueda en VirusTotal. **No sube ningún archivo** ni borra nada: solo informa.

## 4. Monitor en tiempo real

Revisa cada 60 segundos y avisa de:

| Severidad | Evento |
|---|---|
| Crítica | Defender detecta malware · protección en tiempo real o firewall apagados · registro de seguridad borrado · nuevo administrador · programa de inicio o tarea con comando malicioso |
| Alta | Posible fuerza bruta (5 contraseñas fallidas en 5 min) · cuenta nueva · alguien añadido a un grupo · nueva exclusión en Defender · nuevo programa de inicio · `hosts` modificado · script de PowerShell sospechoso |
| Media | Servicio o tarea programada nuevos · nuevo puerto abierto a la red · bloqueo de una regla ASR o de carpetas controladas · cuenta bloqueada |

Las alertas se escriben en `registros\alertas.log` y en el Visor de eventos (registro *Aplicación*, origen *GuardianSeguridad*, eventos 3001-3004), y se muestran como notificación.
Si el monitor estaba parado, al arrancar compara con el último estado guardado y avisa de lo que cambió entretanto.

### Avisos en el móvil (opcional)

Pon en `Monitor.Webhook` la URL de un webhook de Discord, Slack, Teams o similar para recibir allí las alertas:

```json
"Webhook": "https://discord.com/api/webhooks/..."
```

## 5. Protección permanente

Copia Guardián a `C:\Program Files\GuardianSeguridad` (carpeta que solo pueden modificar los administradores; así un programa malicioso no puede alterar los scripts que se ejecutan con privilegios) y crea dos tareas en el Programador de tareas, carpeta *GuardianSeguridad*:

- **Monitor**: al iniciar sesión, oculto, con privilegios; se reinicia solo si falla.
- **Auditoría semanal**: domingos a las 11:00 como SYSTEM (o en cuanto se encienda el equipo si estaba apagado).

Tras instalar, la configuración que se usa es la de `C:\Program Files\GuardianSeguridad\config.json`.
La opción 8 lo desinstala (los informes se conservan).

## Configuración (`config.json`)

| Clave | Valores | Por defecto |
|---|---|---|
| `Nivel` | `Basico`, `Recomendado`, `Estricto` | `Recomendado` |
| `ModoASR` | `Bloquear` o `Auditar` (las reglas ASR solo registran, sin bloquear) | `Bloquear` |
| `Excluir` | Lista de identificadores de medidas que no se aplicarán | `[]` |
| `Monitor.IntervaloSegundos` | Cada cuánto revisa (mínimo 10) | `60` |
| `Monitor.UmbralInicioFallido` | Contraseñas fallidas para alertar de fuerza bruta | `5` |
| `Monitor.VentanaMinutos` | Ventana de tiempo para ese recuento | `5` |
| `Monitor.Notificaciones` | Mostrar notificaciones en el escritorio | `true` |
| `Monitor.SeveridadMinimaNotificar` | `Baja`, `Media`, `Alta`, `Critica` | `Media` |
| `Monitor.Webhook` | URL para enviar alertas | `""` |

## Requisitos y limitaciones

- Windows 10 o 11 con Windows PowerShell 5.1 (viene de serie). También funciona en PowerShell 7.
- Hay que ejecutarlo como administrador.
- Las medidas de Defender solo se aplican si Defender es el antivirus activo. Las reglas ASR y el acceso controlado a carpetas requieren Windows Pro o superior para funcionar plenamente.
- En equipos de empresa unidos a un dominio, las directivas de grupo pueden sobrescribir estos ajustes.
- La medida "extensiones de archivo visibles" afecta al usuario que ejecuta Guardián.
- Ninguna herramienta da seguridad total. Además de esto: mantén Windows y tus programas actualizados, usa un gestor de contraseñas y verificación en dos pasos, usa una cuenta estándar para el día a día y **haz copias de seguridad desconectadas** de tus archivos (la mejor defensa contra el ransomware).
