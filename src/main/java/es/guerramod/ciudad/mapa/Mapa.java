package es.guerramod.ciudad.mapa;

/** Fuente de datos de una ciudad: dice qué hay en cada columna del mundo. */
public interface Mapa {
    /** Rellena {@code c} con lo que hay en (x, z); deja {@code c.activa = false} si allí no hay ciudad. */
    void columna(int x, int z, Columna c);
}
