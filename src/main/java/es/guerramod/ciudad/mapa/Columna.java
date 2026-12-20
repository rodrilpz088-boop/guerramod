package es.guerramod.ciudad.mapa;

/** Lo que hay en una columna (x, z) de una ciudad: suelo, edificio, tejado y objeto. Los códigos coinciden con herramientas/avila/rasterizar.py. */
public final class Columna {
    // tipos de suelo
    public static final int CAMPO = 0, CALLE = 1, ACERA = 2, EMPEDRADO = 3, PLAZA = 4, PARQUE = 5, AGUA = 6, BOSQUE = 7,
            CULTIVO = 8, VIA = 9, APARCAMIENTO = 10, TIERRA = 11, DEPORTE = 12, MURALLA = 13, EDIFICIO = 14,
            INDUSTRIAL = 15, PATIO = 16, LINEA = 17, CEMENTERIO = 18, BICI = 19, ESCALONES = 20, MATORRAL = 21,
            ROCA = 22, PISTA = 23, CEBRA = 24;
    // objetos
    public static final int FAROLA = 1, ARBOL = 2, BANCO = 3, PUERTA = 4, ESCALERA = 5, ARCO = 6, CARRIL = 7, CATENARIA = 8;
    /** En los planos de túnel y puente: vía con carriles. */
    public static final int VIA_TREN = 25;
    // materiales de fachada
    public static final int GRANITO = 0, LADRILLO = 1, GOTELE = 2, HORMIGON = 3, TERRACOTA = 4, CRISTAL = 5,
            INDUS = 6, CALENA = 7, MADERA = 8;

    /** false: esta columna no es de ninguna ciudad y no se toca. */
    public boolean activa;
    /** Altura del suelo. */
    public int y;
    /** 0 = altura de la ciudad; 1 = altura natural del terreno (transición en el borde de las ciudades). */
    public float mezcla;
    public int suelo, alto, mat, tejado, obj, dir;
    public boolean teja, nave, borde, moderna;
    /** Suelo del túnel o tablero del puente (-1 = no hay) y su tipo (código de suelo; bit 0x40 = barandilla, 0x80 = pilar). */
    public int tunel, tunelTipo, puente, puenteTipo;

    public void limpiar() {
        activa = false;
        y = 64;
        mezcla = 0;
        suelo = CAMPO;
        alto = mat = tejado = obj = dir = 0;
        teja = nave = borde = moderna = false;
        tunel = puente = -1;
        tunelTipo = puenteTipo = 0;
    }
}
