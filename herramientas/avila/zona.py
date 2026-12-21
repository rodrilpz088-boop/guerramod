"""Zona de Ávila que se replica y su proyección a bloques (1 bloque = 1 metro)."""
import math

# Caja (sur, oeste, norte, este): unos 12,7 x 11 km alrededor de Ávila: casco, todos los barrios, polígonos
# (Las Hervencias, Vicolozano), Cuatro Postes, río Adaja, embalse de Fuentes Claras, A-50, AP-51, N-110 y N-501
S, W, N, E = 40.600, -4.765, 40.700, -4.615
if __import__("os").environ.get("AVILA_ZONA_PEQUENA"):  # solo para pruebas locales
    S, W, N, E = 40.634, -4.728, 40.676, -4.664

# El bloque (0, 0) del mundo es la Plaza del Mercado Chico
LAT0, LON0 = 40.65666, -4.69924

M_LON = 111320.0 * math.cos(math.radians(LAT0))  # metros por grado de longitud
M_LAT = 110574.0                                    # metros por grado de latitud

TESELA = 256


def a_bloque(lon, lat):
    """(lon, lat) -> (x, z) del mundo de Minecraft (x = este, z = sur)."""
    return (lon - LON0) * M_LON, -(lat - LAT0) * M_LAT


def a_lonlat(x, z):
    return LON0 + x / M_LON, LAT0 - z / M_LAT


def rejilla():
    """Origen y tamaño de la rejilla, alineados a teselas de 256 bloques."""
    xa, za = a_bloque(W, N)
    xb, zb = a_bloque(E, S)
    x0 = int(math.floor(xa / TESELA)) * TESELA
    z0 = int(math.floor(za / TESELA)) * TESELA
    x1 = int(math.ceil(xb / TESELA)) * TESELA
    z1 = int(math.ceil(zb / TESELA)) * TESELA
    return x0, z0, x1 - x0, z1 - z0
