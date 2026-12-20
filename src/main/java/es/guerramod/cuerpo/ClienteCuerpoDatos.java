package es.guerramod.cuerpo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Grasa, músculo, calorías y entreno de los jugadores que ve el cliente (llegan con Red.SyncCuerpo). */
public final class ClienteCuerpoDatos {
    private ClienteCuerpoDatos() {}

    private static final Map<Integer, float[]> DATOS = new ConcurrentHashMap<>();

    public static void poner(int id, float grasa, float musculo, float kcal, float entreno) {
        DATOS.put(id, new float[]{grasa, musculo, kcal, entreno});
    }

    public static float[] de(int id) {
        return DATOS.getOrDefault(id, new float[]{18, 8, 0, 0});
    }

    public static float grasa(int id) {
        return de(id)[0];
    }

    public static float musculo(int id) {
        return de(id)[1];
    }
}
