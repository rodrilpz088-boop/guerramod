package es.guerramod.ciudad.mapa;

/** Fuente de datos de una ciudad: dice qué hay en cada columna del mundo. */
public interface Mapa {
    /** Rellena {@code c} con lo que hay en (x, z); deja {@code c.activa = false} si allí no hay ciudad. */
    void columna(int x, int z, Columna c);

    /** Texto del rótulo que va sobre la puerta de (x, z), o null. */
    default String rotulo(int x, int z) {
        return null;
    }
}
