package es.guerramod.ciudad.mapa;

import es.guerramod.GuerraMod;
import net.minecraftforge.fml.ModList;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;

/**
 * Ávila real a escala 1:1 (1 bloque = 1 metro), sacada de OpenStreetMap y del relieve del terreno.
 * Los datos van dentro del mod en data/guerramod/avila/ (teselas de 256x256 columnas, 6 bytes por columna).
 * El bloque (0, 0) es la Plaza del Mercado Chico; +x es el este y +z el sur.
 */
public final class MapaAvila implements Mapa {
    public static final MapaAvila INSTANCIA = new MapaAvila();
    public static final int BASE_Y = 62;
    private static final int T = 256, P = T * T;
    private static final byte[] VACIA = new byte[0];

    private volatile boolean leido;
    private boolean hay;
    private int x0, z0, ancho, alto, planos = 6;
    private final Map<Long, String> rotulos = new java.util.HashMap<>();
    private final Map<Long, byte[]> teselas = new ConcurrentHashMap<>();

    private MapaAvila() {}

    /** ¿Lleva el mod los datos del mapa de Ávila? */
    public boolean disponible() {
        leerInfo();
        return hay;
    }

    private void leerInfo() {
        if (!leido) leerInfoBloqueando();
    }

    private synchronized void leerInfoBloqueando() {
        if (leido) return;
        try (InputStream in = abrir("info.txt")) {
            if (in != null) {
                String[] p = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim().split("\\s+");
                x0 = Integer.parseInt(p[0]);
                z0 = Integer.parseInt(p[1]);
                ancho = Integer.parseInt(p[2]);
                alto = Integer.parseInt(p[3]);
                if (p.length > 5) planos = Integer.parseInt(p[5]);
                hay = true;
            }
        } catch (Exception e) {
            GuerraMod.LOGGER.warn("No se pudo leer el mapa de Ávila: {}", e.toString());
        }
        try (InputStream in = abrir("nombres.txt")) {
            if (in != null) {
                for (String l : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                    int bar = l.indexOf('|');
                    if (bar < 0) continue;
                    String[] p = l.substring(0, bar).trim().split(" ");
                    rotulos.put(clave(Integer.parseInt(p[0]), Integer.parseInt(p[1])), l.substring(bar + 1).trim());
                }
            }
        } catch (Exception e) {
            GuerraMod.LOGGER.warn("No se pudieron leer los rótulos de Ávila: {}", e.toString());
        }
        leido = true;
    }

    private static long clave(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    @Override
    public String rotulo(int x, int z) {
        leerInfo();
        return rotulos.get(clave(x, z));
    }

    private static InputStream abrir(String nombre) throws IOException {
        try {
            var archivo = ModList.get().getModFileById(GuerraMod.MODID).getFile();
            Path p = archivo.findResource("data", GuerraMod.MODID, "avila", nombre);
            if (Files.exists(p)) return Files.newInputStream(p);
        } catch (Exception ignorada) {
            // sin ModList (pruebas): se usa el cargador de clases
        }
        return MapaAvila.class.getResourceAsStream("/data/guerramod/avila/" + nombre);
    }

    private byte[] tesela(int tx, int tz) {
        long clave = ((long) tx << 32) ^ (tz & 0xffffffffL);
        byte[] t = teselas.get(clave);
        if (t != null) return t;
        if (teselas.size() > 160) teselas.clear();
        t = cargar(tx, tz);
        teselas.put(clave, t);
        return t;
    }

    private byte[] cargar(int tx, int tz) {
        try (InputStream in = abrir("t_" + tx + "_" + tz + ".bin")) {
            if (in == null) return VACIA;
            ByteArrayOutputStream buf = new ByteArrayOutputStream(planos * P);
            try (GZIPInputStream gz = new GZIPInputStream(in, 65536)) {
                gz.transferTo(buf);
            }
            byte[] d = buf.toByteArray();
            if (d.length < planos * P) return VACIA;
            for (int f = 0; f < T; f++) { // la altura viene codificada como diferencias a lo largo de cada fila
                int i = f * T, v = d[i] & 255;
                for (int c = 1; c < T; c++) {
                    v = (v + d[i + c]) & 255;
                    d[i + c] = (byte) v;
                }
            }
            return d;
        } catch (IOException e) {
            GuerraMod.LOGGER.warn("Tesela de Ávila {} {} dañada: {}", tx, tz, e.toString());
            return VACIA;
        }
    }

    @Override
    public void columna(int x, int z, Columna c) {
        c.limpiar();
        c.activa = true;
        leerInfo();
        if (!hay) {
            c.y = BASE_Y + 40;
            return;
        }
        int cx = Math.max(x0, Math.min(x0 + ancho - 1, x));
        int cz = Math.max(z0, Math.min(z0 + alto - 1, z));
        byte[] t = tesela(Math.floorDiv(cx, T), Math.floorDiv(cz, T));
        if (t.length == 0) {
            c.y = BASE_Y + 40;
            return;
        }
        int i = Math.floorMod(cz, T) * T + Math.floorMod(cx, T);
        c.y = BASE_Y + (t[i] & 255);
        if (cx != x || cz != z) return; // fuera del mapa: campo abulense
        c.suelo = t[P + i] & 255;
        c.alto = t[2 * P + i] & 255;
        int m = t[3 * P + i] & 255;
        c.mat = m & 15;
        c.teja = ((m >> 4) & 3) == 1;
        c.nave = ((m >> 6) & 1) != 0;
        c.borde = (m >> 7) != 0;
        int tj = t[4 * P + i] & 255;
        c.tejado = tj & 15;
        c.sube = (tj >> 4) & 3;
        c.escalon = (tj & 0x40) != 0;
        int o = t[5 * P + i] & 255;
        c.obj = o & 15;
        c.dir = (o >> 4) & 3;
        if (planos >= 11) {
            int f = t[10 * P + i] & 255;
            c.medio = (f & 1) != 0;
            c.dirF = (f >> 1) & 3;
            c.aCalle = (f & 8) != 0;
            c.comercial = (f & 16) != 0;
            c.chimenea = (f & 32) != 0;
        }
        if (planos >= 10) {
            int tv = t[6 * P + i] & 255, pv = t[8 * P + i] & 255;
            if (tv > 0) {
                c.tunel = BASE_Y + tv - 1;
                c.tunelTipo = t[7 * P + i] & 255;
            }
            if (pv > 0) {
                c.puente = BASE_Y + pv - 1;
                c.puenteTipo = t[9 * P + i] & 255;
            }
        }
    }
}
