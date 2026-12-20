#!/bin/bash
# Arranca un servidor Forge con el mod y el tipo de mundo indicado, mide cuánto tarda en preparar la zona de
# aparición y, si se atasca, vuelca los hilos de Java para ver dónde. Uso: probar_servidor.sh <tipo_de_mundo>
set -u
TIPO="${1:-guerramod:avila}"
mkdir -p run
echo "eula=true" > run/eula.txt
printf 'level-type=%s\nonline-mode=false\nspawn-protection=0\nlevel-name=prueba\nmax-tick-time=-1\n' "${TIPO/:/\\:}" > run/server.properties
rm -f /tmp/entrada && mkfifo /tmp/entrada
gradle runServer --no-daemon < /tmp/entrada > /tmp/servidor.log 2>&1 &
exec 3>/tmp/entrada
inicio=$(date +%s)
volcar() {
  for p in $(jps -q); do
    if jstack "$p" 2>/dev/null | grep -q '"Server thread"'; then
      echo "===== VOLCADO DE HILOS ($1) ====="
      jstack "$p" | grep -A40 -E '^"(Server thread|Worker-Main|main)' | head -400
    fi
  done
}
while true; do
  sleep 20
  t=$(( $(date +%s) - inicio ))
  echo "[$t s] $(grep -E 'Preparing spawn|Preparing start|Ciudad:' /tmp/servidor.log | tail -n 1 | cut -c1-200)"
  if grep -q "Done (" /tmp/servidor.log; then echo "SERVIDOR ARRANCADO a los $t s"; sleep 15; echo "stop" >&3; break; fi
  if grep -qE "Crash report|crash-reports|Failed to start" /tmp/servidor.log; then echo "EL SERVIDOR HA FALLADO"; break; fi
  if [ $t -gt 900 ] && [ ! -f /tmp/volcado1 ]; then volcar "15 min"; touch /tmp/volcado1; fi
  if [ $t -gt 1500 ]; then volcar "25 min"; echo "stop" >&3; sleep 20; break; fi
done
sleep 20
echo "===== LOG FILTRADO ====="
grep -nE "Preparing|Ciudad|guerramod|WARN|ERROR|Exception|Caused by|at es\.guerramod|Done \(" /tmp/servidor.log | grep -v "REGISTRIES" | head -300
pkill -f runServer || true
