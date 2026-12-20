package es.guerramod.cliente.movil;

import com.mojang.blaze3d.platform.NativeImage;
import es.guerramod.clima.TiempoCliente;
import es.guerramod.cliente.CuerpoCliente;
import es.guerramod.cuerpo.ClienteCuerpoDatos;
import es.guerramod.cuerpo.Cuerpo;
import es.guerramod.red.Red;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;

/** El móvil: pantalla de inicio con apps (TokTik, Instaclic, Asistente IA, Mapa, Tiempo, Noticias, Salud, Llamadas). */
public class MovilScreen extends Screen {
    private static final int W = 184, H = 330;
    private static String ultimaApp = "inicio";
    private static final List<String[]> CHAT = new ArrayList<>();
    private static final Map<String, String> RESPUESTAS = new HashMap<>();
    private static final Set<Integer> ME_GUSTA = new HashSet<>();
    private static boolean pensando;
    static boolean hacerFoto;

    private String app;
    private int x0, y0, sx0, sy0, sx1, sy1;
    private EditBox entrada;
    private int scrollChat, toktik;
    private float desliz;
    private int scrollInsta;
    private final List<Foto> fotos = new ArrayList<>();

    private record Foto(ResourceLocation tex, DynamicTexture din, int w, int h, String nombre) {}

    private record App(String id, String nombre, String icono, int color) {}

    private static final App[] APPS = {
            new App("toktik", "TokTik", "♪", 0xFF111111), new App("insta", "Instaclic", "◎", 0xFFD6336C),
            new App("ia", "Asistente IA", "✦", 0xFFD97757), new App("mapa", "Mapa", "⌖", 0xFF2F9E44),
            new App("tiempo", "Tiempo", "☀", 0xFF1C7ED6), new App("noticias", "Noticias", "≡", 0xFFE03131),
            new App("salud", "Salud", "♥", 0xFFF76707), new App("llamadas", "Llamadas", "☎", 0xFF37B24D),
            new App("camara", "Cámara", "◉", 0xFF495057)};

    public MovilScreen(String app) {
        super(Component.literal("Móvil"));
        this.app = app;
    }

    public static void abrir() {
        Minecraft.getInstance().setScreen(new MovilScreen(ultimaApp));
    }

    public static void respuesta(String app, String texto) {
        if (app.equals("ia")) {
            CHAT.add(new String[]{"ia", texto});
            pensando = false;
        } else {
            RESPUESTAS.put(app, texto);
        }
    }

    @Override
    protected void init() {
        x0 = (width - W) / 2;
        y0 = (height - H) / 2;
        sx0 = x0 + 8;
        sy0 = y0 + 20;
        sx1 = x0 + W - 8;
        sy1 = y0 + H - 26;
        entrada = new EditBox(font, sx0 + 4, sy1 - 18, sx1 - sx0 - 8, 14, Component.literal("Pregunta"));
        entrada.setMaxLength(240);
        entrada.setHint(Component.literal("Escribe tu pregunta..."));
        addRenderableWidget(entrada);
        abrirApp(app);
    }

    private void abrirApp(String a) {
        if (a.equals("camara")) a = "insta";
        app = a;
        ultimaApp = a;
        entrada.visible = a.equals("ia");
        entrada.setFocused(a.equals("ia"));
        if (a.equals("ia")) setFocused(entrada);
        if (a.equals("mapa") || a.equals("noticias")) Red.CANAL.sendToServer(new Red.PeticionMovil(a, ""));
        if (a.equals("ia") && CHAT.isEmpty()) {
            CHAT.add(new String[]{"ia", "¡Hola! Soy tu asistente. Pregúntame por el tiempo, dónde estás, recetas («cómo hago una cama»), "
                    + "tu forma física, los pueblos o haz cuentas. Escribe «ayuda» para ver todo."});
        }
        if (a.equals("insta")) cargarFotos();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        for (Foto f : fotos) minecraft.getTextureManager().release(f.tex);
        fotos.clear();
    }

    // ------------------------------------------------------------------ dibujo
    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        // carcasa
        g.fill(x0 - 2, y0 - 2, x0 + W + 2, y0 + H + 2, 0xFF2B2B2E);
        g.fill(x0, y0, x0 + W, y0 + H, 0xFF0D0D0F);
        g.fill(x0 + W / 2 - 22, y0 + 6, x0 + W / 2 + 22, y0 + 12, 0xFF000000); // isla de la cámara
        g.fill(sx0, sy0, sx1, sy1, 0xFF000000);
        g.enableScissor(sx0, sy0, sx1, sy1);
        switch (app) {
            case "toktik" -> toktik(g, mx, my);
            case "insta" -> insta(g, mx, my);
            case "ia" -> ia(g);
            case "mapa" -> texto(g, "Mapa", 0xFF2F9E44, RESPUESTAS.getOrDefault("mapa", "Buscando señal GPS..."));
            case "noticias" -> texto(g, "Noticias", 0xFFE03131, RESPUESTAS.getOrDefault("noticias", "Cargando titulares..."));
            case "tiempo" -> tiempo(g);
            case "salud" -> salud(g);
            case "llamadas" -> llamadas(g, mx, my);
            default -> inicio(g, mx, my);
        }
        g.disableScissor();
        barraEstado(g);
        // botón de inicio
        int bx = x0 + W / 2, by = y0 + H - 13;
        boolean sobre = Math.abs(mx - bx) < 20 && Math.abs(my - by) < 8;
        g.fill(bx - 18, by - 2, bx + 18, by + 2, sobre ? 0xFFFFFFFF : 0xFF9A9A9A);
        super.render(g, mx, my, pt);
    }

    private void barraEstado(GuiGraphics g) {
        long t = minecraft.level == null ? 0 : minecraft.level.getDayTime() % 24000L;
        int h = (int) ((t / 1000 + 6) % 24), m = (int) (t % 1000 * 60 / 1000);
        g.drawString(font, String.format("%02d:%02d", h, m), x0 + 14, y0 + 6, 0xFFFFFFFF, false);
        g.drawString(font, "▂▄▆ 5G ▮", x0 + W - 58, y0 + 6, 0xFFFFFFFF, false);
    }

    private void cabecera(GuiGraphics g, String titulo, int color) {
        g.fill(sx0, sy0, sx1, sy0 + 18, color);
        g.drawString(font, "‹ " + titulo, sx0 + 5, sy0 + 5, 0xFFFFFFFF, false);
    }

    private void inicio(GuiGraphics g, int mx, int my) {
        // fondo degradado
        for (int i = 0; i < sy1 - sy0; i += 4) {
            float f = i / (float) (sy1 - sy0);
            int c = 0xFF000000 | (int) Mth.lerp(f, 40, 220) << 16 | (int) Mth.lerp(f, 60, 90) << 8 | (int) Mth.lerp(f, 160, 120);
            g.fill(sx0, sy0 + i, sx1, sy0 + i + 4, c);
        }
        g.pose().pushPose();
        g.pose().translate(sx0 + (sx1 - sx0) / 2f, sy0 + 20, 0);
        g.pose().scale(2.2f, 2.2f, 1);
        long t = minecraft.level == null ? 0 : minecraft.level.getDayTime() % 24000L;
        String hora = String.format("%02d:%02d", (int) ((t / 1000 + 6) % 24), (int) (t % 1000 * 60 / 1000));
        g.drawCenteredString(font, hora, 0, 0, 0xFFFFFFFF);
        g.pose().popPose();
        g.drawCenteredString(font, String.format("%.0f °C · %s", TiempoCliente.temperatura, TiempoCliente.zona),
                sx0 + (sx1 - sx0) / 2, sy0 + 44, 0xFFE0E0E0);
        for (int i = 0; i < APPS.length; i++) {
            App a = APPS[i];
            int ix = sx0 + 12 + (i % 3) * 54, iy = sy0 + 70 + (i / 3) * 62;
            boolean sobre = mx >= ix && mx < ix + 32 && my >= iy && my < iy + 32;
            g.fill(ix, iy, ix + 32, iy + 32, sobre ? brillo(a.color) : a.color);
            g.fill(ix, iy, ix + 32, iy + 1, 0x40FFFFFF);
            g.pose().pushPose();
            g.pose().translate(ix + 16, iy + 9, 0);
            g.pose().scale(2f, 2f, 1);
            g.drawCenteredString(font, a.icono, 0, 0, 0xFFFFFFFF);
            g.pose().popPose();
            g.drawCenteredString(font, a.nombre, ix + 16, iy + 36, 0xFFFFFFFF);
        }
    }

    private static int brillo(int c) {
        int r = Math.min(255, (c >> 16 & 255) + 40), gg = Math.min(255, (c >> 8 & 255) + 40), b = Math.min(255, (c & 255) + 40);
        return 0xFF000000 | r << 16 | gg << 8 | b;
    }

    private void texto(GuiGraphics g, String titulo, int color, String cuerpo) {
        g.fill(sx0, sy0, sx1, sy1, 0xFFF4F4F6);
        cabecera(g, titulo, color);
        int y = sy0 + 24;
        for (String linea : cuerpo.split("\n")) {
            for (FormattedCharSequence s : font.split(Component.literal(linea), sx1 - sx0 - 10)) {
                g.drawString(font, s, sx0 + 5, y, 0xFF222222, false);
                y += 10;
            }
            y += 4;
        }
    }

    // ------------------------------------------------------------------ asistente
    private void ia(GuiGraphics g) {
        g.fill(sx0, sy0, sx1, sy1, 0xFF1E1E22);
        cabecera(g, "Asistente IA", 0xFFD97757);
        int ancho = sx1 - sx0 - 34;
        List<int[]> alturas = new ArrayList<>();
        List<List<FormattedCharSequence>> lineas = new ArrayList<>();
        int total = 0;
        for (String[] m : CHAT) {
            List<FormattedCharSequence> l = font.split(Component.literal(m[1]), ancho);
            lineas.add(l);
            int h = l.size() * 10 + 8;
            alturas.add(new int[]{h});
            total += h + 4;
        }
        if (pensando) total += 22;
        int zonaAlto = sy1 - 22 - (sy0 + 20);
        int max = Math.max(0, total - zonaAlto);
        scrollChat = Mth.clamp(scrollChat, 0, max);
        int y = sy0 + 22 - (max - scrollChat);
        g.enableScissor(sx0, sy0 + 18, sx1, sy1 - 22);
        for (int i = 0; i < CHAT.size(); i++) {
            boolean yo = CHAT.get(i)[0].equals("yo");
            int h = alturas.get(i)[0];
            int w = 0;
            for (FormattedCharSequence s : lineas.get(i)) w = Math.max(w, font.width(s));
            int bx = yo ? sx1 - w - 12 : sx0 + 4;
            g.fill(bx, y, bx + w + 8, y + h, yo ? 0xFF3B5BDB : 0xFF34343A);
            int ly = y + 4;
            for (FormattedCharSequence s : lineas.get(i)) {
                g.drawString(font, s, bx + 4, ly, 0xFFFFFFFF, false);
                ly += 10;
            }
            y += h + 4;
        }
        if (pensando) {
            int n = (int) (Util.getMillis() / 300 % 4);
            g.fill(sx0 + 4, y, sx0 + 40, y + 16, 0xFF34343A);
            g.drawString(font, ".".repeat(n), sx0 + 10, y + 4, 0xFFFFFFFF, false);
        }
        g.disableScissor();
        g.fill(sx0, sy1 - 22, sx1, sy1, 0xFF2A2A30);
    }

    private void enviar() {
        String t = entrada.getValue().trim();
        if (t.isEmpty() || pensando) return;
        CHAT.add(new String[]{"yo", t});
        entrada.setValue("");
        pensando = true;
        scrollChat = Integer.MAX_VALUE;
        Red.CANAL.sendToServer(new Red.PeticionMovil("ia", t));
    }

    // ------------------------------------------------------------------ TokTik
    private static final String[][] VIDEOS = {
            {"POV: tu pueblo le declara la guerra al de al lado", "iron_sword"},
            {"Cuando el creeper te hace la cobra", "gunpowder"},
            {"Rutina de gimnasio: press de banca + dominadas. ¡A por el músculo!", "iron_ingot"},
            {"Me he comido tres hamburguesas y ya no puedo ni correr", "cooked_beef"},
            {"Tutorial: cómo apagar un incendio con la manguera", "water_bucket"},
            {"Día 37 construyendo mi casa de ladrillo caravista", "bricks"},
            {"La ventisca de hoy. Nadie sale de casa", "snowball"},
            {"La muralla de Ávila al atardecer. Sin filtro", "stone_bricks"},
            {"Receta: tortilla de patatas de la abuela", "baked_potato"},
            {"Mi vecino ha usado el elixir de juventud y ahora tiene 18 años", "potion"},
            {"Probando el metro de Madrid en el juego", "rail"},
            {"Así se cayó mi casa por no poner vigas", "oak_planks"},
            {"Los bomberos del pueblo en acción", "flint_and_steel"},
            {"Batido de proteínas: ¿funciona? Lo pruebo una semana", "milk_bucket"},
            {"Cuando suena la alarma de incendios a las 3 de la mañana", "bell"},
            {"Nuevo récord: 200 kg en press de banca", "anvil"},
            {"El abuelo del pueblo cumple 90 años", "cake"},
            {"Dato: el cristal no aguanta peso. Lo he comprobado", "glass"},
            {"Paseo por la ciudad nueva que ha salido en mi mundo", "lantern"},
            {"La Policía Nacional patrullando el barrio", "shield"},
    };
    private static final String[] NOMBRES = {"lucia_mtz", "pablo.gz", "elcanteroavila", "martaa_fit", "juanito_mc", "abuela_paqui",
            "bombero_dani", "geo_oficial", "chef_rocio", "elconstructor", "sergio.gym", "laura_viajes"};

    private void toktik(GuiGraphics g, int mx, int my) {
        int n = VIDEOS.length;
        int i = Math.floorMod(toktik, n);
        desliz *= 0.8f;
        float t = Util.getMillis() / 1000f;
        Random r = new Random(i * 7919L);
        float hue = (i * 0.137f + t * 0.03f) % 1f;
        int c1 = java.awt.Color.HSBtoRGB(hue, 0.6f, 0.45f) | 0xFF000000, c2 = java.awt.Color.HSBtoRGB((hue + 0.25f) % 1, 0.7f, 0.2f) | 0xFF000000;
        int oy = (int) desliz;
        g.fillGradient(sx0, sy0 + oy, sx1, sy1 + oy, c1, c2);
        // "vídeo": el objeto protagonista dando botes
        Item item = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new ResourceLocation(VIDEOS[i][1]));
        g.pose().pushPose();
        g.pose().translate(sx0 + (sx1 - sx0) / 2f, sy0 + 110 + oy + Mth.sin(t * 4) * 10, 100);
        g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(Mth.sin(t * 2.3f) * 15));
        g.pose().scale(4.5f, 4.5f, 1);
        g.renderItem(new ItemStack(item == null ? Items.DIAMOND : item), -8, -8);
        g.pose().popPose();
        for (int k = 0; k < 14; k++) { // confeti
            float px = sx0 + ((r.nextFloat() * (sx1 - sx0) + t * (20 + k * 3)) % (sx1 - sx0));
            float py = sy0 + ((r.nextFloat() * (sy1 - sy0) + t * 30 * (1 + k % 3)) % (sy1 - sy0));
            g.fill((int) px, (int) py + oy, (int) px + 2, (int) py + 2 + oy, 0x88FFFFFF);
        }
        // pie del vídeo
        g.drawString(font, "@" + NOMBRES[r.nextInt(NOMBRES.length)], sx0 + 6, sy1 - 62 + oy, 0xFFFFFFFF, true);
        int y = sy1 - 50 + oy;
        for (FormattedCharSequence s : font.split(Component.literal(VIDEOS[i][0]), sx1 - sx0 - 40)) {
            g.drawString(font, s, sx0 + 6, y, 0xFFFFFFFF, true);
            y += 10;
        }
        g.drawString(font, "♪ sonido original", sx0 + 6, sy1 - 12 + oy, 0xFFDDDDDD, true);
        // botones laterales
        int likes = 1200 + r.nextInt(250000) + (ME_GUSTA.contains(i) ? 1 : 0);
        int bx = sx1 - 20;
        g.drawCenteredString(font, "♥", bx, sy0 + 150 + oy, ME_GUSTA.contains(i) ? 0xFFFF3355 : 0xFFFFFFFF);
        g.drawCenteredString(font, compacto(likes), bx, sy0 + 162 + oy, 0xFFFFFFFF);
        g.drawCenteredString(font, "✉", bx, sy0 + 180 + oy, 0xFFFFFFFF);
        g.drawCenteredString(font, compacto(40 + r.nextInt(3000)), bx, sy0 + 192 + oy, 0xFFFFFFFF);
        g.drawCenteredString(font, "➦", bx, sy0 + 210 + oy, 0xFFFFFFFF);
        g.fill(sx0, sy0, sx1, sy0 + 14, 0x55000000);
        g.drawCenteredString(font, "Siguiendo  |  §lPara ti", sx0 + (sx1 - sx0) / 2, sy0 + 3, 0xFFFFFFFF);
        g.drawString(font, "‹", sx0 + 3, sy0 + 3, 0xFFFFFFFF, false);
        g.drawCenteredString(font, "§7rueda: siguiente vídeo", sx0 + (sx1 - sx0) / 2, sy0 + 16, 0xFFFFFFFF);
    }

    private static String compacto(int n) {
        return n >= 1_000_000 ? String.format("%.1fM", n / 1e6) : n >= 1000 ? String.format("%.1fK", n / 1e3) : String.valueOf(n);
    }

    // ------------------------------------------------------------------ Instaclic
    private void cargarFotos() {
        removed();
        Path dir = minecraft.gameDirectory.toPath().resolve("screenshots");
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> lista = s.filter(p -> p.toString().endsWith(".png"))
                    .sorted((a, b) -> b.getFileName().toString().compareTo(a.getFileName().toString())).limit(8).toList();
            int k = 0;
            for (Path p : lista) {
                try (InputStream in = Files.newInputStream(p)) {
                    NativeImage img = NativeImage.read(in);
                    DynamicTexture d = new DynamicTexture(img);
                    ResourceLocation rl = new ResourceLocation("guerramod", "movil/foto_" + k++);
                    minecraft.getTextureManager().register(rl, d);
                    fotos.add(new Foto(rl, d, img.getWidth(), img.getHeight(), p.getFileName().toString()));
                } catch (Exception ignorada) {
                    // foto dañada: se salta
                }
            }
        } catch (Exception ignorada) {
            // sin carpeta de capturas
        }
    }

    private void insta(GuiGraphics g, int mx, int my) {
        g.fill(sx0, sy0, sx1, sy1, 0xFFFFFFFF);
        g.fill(sx0, sy0, sx1, sy0 + 18, 0xFFFFFFFF);
        g.drawString(font, "‹ §lInstaclic", sx0 + 5, sy0 + 5, 0xFF111111, false);
        int bw = 52, bx = sx1 - bw - 4;
        g.fill(bx, sy0 + 3, bx + bw, sy0 + 15, 0xFFD6336C);
        g.drawCenteredString(font, "◉ Foto", bx + bw / 2, sy0 + 5, 0xFFFFFFFF);
        g.fill(sx0, sy0 + 18, sx1, sy0 + 19, 0xFFDDDDDD);
        if (fotos.isEmpty()) {
            int y = sy0 + 60;
            for (FormattedCharSequence s : font.split(Component.literal(
                    "Aún no tienes publicaciones. Pulsa «◉ Foto» para hacer una foto del juego y subirla."), sx1 - sx0 - 16)) {
                g.drawCenteredString(font, s, sx0 + (sx1 - sx0) / 2, y, 0xFF555555);
                y += 10;
            }
            return;
        }
        String yo = minecraft.player == null ? "yo" : minecraft.player.getName().getString();
        int y = sy0 + 22 - scrollInsta;
        int ancho = sx1 - sx0;
        for (Foto f : fotos) {
            Random r = new Random(f.nombre.hashCode());
            g.fill(sx0 + 4, y + 2, sx0 + 14, y + 12, 0xFFD6336C);
            g.drawString(font, "§l" + yo, sx0 + 18, y + 3, 0xFF111111, false);
            y += 16;
            int h = ancho * f.h / Math.max(1, f.w);
            g.blit(f.tex, sx0, y, ancho, h, 0, 0, f.w, f.h, f.w, f.h);
            y += h + 3;
            g.drawString(font, "♥  ✉  ➦", sx0 + 4, y, 0xFF111111, false);
            y += 11;
            g.drawString(font, "§l" + (12 + r.nextInt(4000)) + " Me gusta", sx0 + 4, y, 0xFF111111, false);
            y += 11;
            String[] com = {"¡Qué pasada!", "Brutal la foto", "¿Dónde es eso?", "Ese sitio lo conozco", "Top", "Qué envidia",
                    "Vaya construcción", "Me encanta"};
            for (int c = 0; c < 2; c++) {
                g.drawString(font, "§l" + NOMBRES[r.nextInt(NOMBRES.length)] + "§r " + com[r.nextInt(com.length)], sx0 + 4, y, 0xFF333333, false);
                y += 10;
            }
            y += 10;
        }
        scrollInsta = Mth.clamp(scrollInsta, 0, Math.max(0, y + scrollInsta - sy1));
    }

    // ------------------------------------------------------------------ tiempo, salud y llamadas
    private void tiempo(GuiGraphics g) {
        g.fillGradient(sx0, sy0, sx1, sy1, 0xFF1C7ED6, 0xFF0B3D91);
        g.drawString(font, "‹ Tiempo", sx0 + 5, sy0 + 5, 0xFFFFFFFF, false);
        int cx = sx0 + (sx1 - sx0) / 2;
        g.drawCenteredString(font, TiempoCliente.zona.isEmpty() ? "Tu zona" : TiempoCliente.zona, cx, sy0 + 26, 0xFFFFFFFF);
        g.pose().pushPose();
        g.pose().translate(cx, sy0 + 44, 0);
        g.pose().scale(4, 4, 1);
        g.drawCenteredString(font, String.format("%.0f°", TiempoCliente.temperatura), 0, 0, 0xFFFFFFFF);
        g.pose().popPose();
        String estado = TiempoCliente.ventisca > 0.3f ? "Ventisca ❄" : minecraft.level != null && minecraft.level.isThundering() ? "Tormenta ⛈"
                : minecraft.level != null && minecraft.level.isRaining() ? (TiempoCliente.temperatura < 1 ? "Nieve ❄" : "Lluvia ☂")
                : TiempoCliente.nubes > 0.6f ? "Nublado ☁" : "Despejado ☀";
        g.drawCenteredString(font, estado, cx, sy0 + 86, 0xFFFFFFFF);
        int y = sy0 + 110;
        String[][] filas = {
                {"Sensación térmica", String.format("%.0f °C", TiempoCliente.sensacion)},
                {"Humedad", String.format("%.0f %%", TiempoCliente.humedad)},
                {"Nubes", String.format("%.0f %%", TiempoCliente.nubes * 100)},
                {"Niebla", String.format("%.0f %%", TiempoCliente.niebla * 100)},
                {"Dentro de casa", Float.isNaN(TiempoCliente.interior) ? "—" : String.format("%.0f °C", TiempoCliente.interior)},
                {"Estación", es.guerramod.clima.Estaciones.NOMBRES[Mth.clamp(TiempoCliente.dia / 200, 0, 3)]},
                {"CO₂", String.format("%.0f ppm", TiempoCliente.co2)}};
        for (String[] f : filas) {
            g.fill(sx0 + 6, y - 2, sx1 - 6, y + 11, 0x33FFFFFF);
            g.drawString(font, f[0], sx0 + 10, y, 0xFFFFFFFF, false);
            g.drawString(font, f[1], sx1 - 10 - font.width(f[1]), y, 0xFFFFFFFF, false);
            y += 16;
        }
    }

    private void salud(GuiGraphics g, int... nada) {
        g.fill(sx0, sy0, sx1, sy1, 0xFFFFF7F0);
        cabecera(g, "Salud", 0xFFF76707);
        int id = minecraft.player == null ? 0 : minecraft.player.getId();
        float[] d = ClienteCuerpoDatos.de(id);
        float grasa = d[0], mus = d[1], kcal = d[2], ent = d[3];
        int cx = sx0 + (sx1 - sx0) / 2;
        // silueta
        float a = CuerpoCliente.anchura(grasa, mus);
        int tw = (int) (16 * a), y = sy0 + 26;
        g.fill(cx - 6, y, cx + 6, y + 12, 0xFFE8B48A);
        g.fill(cx - tw, y + 13, cx + tw, y + 43, 0xFF4C6EF5);
        g.fill(cx - tw - (int) (6 * a), y + 14, cx - tw, y + 38, 0xFFE8B48A);
        g.fill(cx + tw, y + 14, cx + tw + (int) (6 * a), y + 38, 0xFFE8B48A);
        g.fill(cx - (int) (9 * a), y + 44, cx - 1, y + 70, 0xFF343A40);
        g.fill(cx + 1, y + 44, cx + (int) (9 * a), y + 70, 0xFF343A40);
        y += 78;
        g.pose().pushPose();
        g.pose().translate(cx, y, 0);
        g.pose().scale(2, 2, 1);
        g.drawCenteredString(font, String.format("%.1f kg", Cuerpo.peso(grasa, mus)), 0, 0, 0xFF222222);
        g.pose().popPose();
        y += 22;
        y = barra(g, "Grasa corporal", grasa, grasa > 70 ? 0xFFE03131 : grasa > 45 ? 0xFFF59F00 : 0xFF37B24D, y);
        y = barra(g, "Músculo", mus, 0xFF4C6EF5, y);
        y = barra(g, "Entreno (para +1 músculo)", ent / Cuerpo.ENTRENO_POR_MUSCULO * 100, 0xFF7048E8, y);
        g.drawString(font, (kcal >= 0 ? "Superávit: +" : "Déficit: ") + (int) kcal + " kcal", sx0 + 8, y, 0xFF222222, false);
        y += 14;
        String consejo = grasa > 70 ? "Obesidad: te cuesta moverte. Cardio y comida sana."
                : grasa > 45 ? "Sobrepeso: menos comida basura y más cardio."
                : grasa < 8 ? "Muy delgado: come más o perderás músculo."
                : mus < 25 ? "En forma. Para ganar músculo: pesas y proteína." : "¡Gran estado físico! Sigue así.";
        for (FormattedCharSequence s : font.split(Component.literal(consejo), sx1 - sx0 - 16)) {
            g.drawString(font, s, sx0 + 8, y, 0xFF555555, false);
            y += 10;
        }
    }

    private int barra(GuiGraphics g, String nombre, float v, int color, int y) {
        g.drawString(font, nombre + ": " + (int) v + (nombre.startsWith("Grasa") ? " %" : ""), sx0 + 8, y, 0xFF222222, false);
        g.fill(sx0 + 8, y + 10, sx1 - 8, y + 15, 0xFFDDDDDD);
        g.fill(sx0 + 8, y + 10, sx0 + 8 + (int) ((sx1 - sx0 - 16) * Mth.clamp(v / 100f, 0, 1)), y + 15, color);
        return y + 21;
    }

    private static final String[][] LLAMADAS = {{"bomberos", "112 · Bomberos", "🚒"}, {"policia", "091 · Policía Nacional", "🚓"},
            {"ambulancia", "112 · Ambulancia", "🚑"}};

    private void llamadas(GuiGraphics g, int mx, int my) {
        g.fill(sx0, sy0, sx1, sy1, 0xFFF1F3F5);
        cabecera(g, "Llamadas", 0xFF37B24D);
        int y = sy0 + 28;
        for (String[] l : LLAMADAS) {
            boolean sobre = mx >= sx0 + 6 && mx < sx1 - 6 && my >= y && my < y + 30;
            g.fill(sx0 + 6, y, sx1 - 6, y + 30, sobre ? 0xFFD3F9D8 : 0xFFFFFFFF);
            g.drawString(font, "☎  " + l[1], sx0 + 12, y + 11, 0xFF222222, false);
            y += 36;
        }
        String r = RESPUESTAS.get("112");
        if (r != null) {
            y += 6;
            for (FormattedCharSequence s : font.split(Component.literal(r), sx1 - sx0 - 16)) {
                g.drawString(font, s, sx0 + 8, y, 0xFF2B8A3E, false);
                y += 10;
            }
        }
    }

    // ------------------------------------------------------------------ entrada
    @Override
    public boolean mouseClicked(double mx, double my, int boton) {
        if (Math.abs(mx - (x0 + W / 2)) < 20 && Math.abs(my - (y0 + H - 13)) < 8) {
            abrirApp("inicio");
            return true;
        }
        if (!app.equals("inicio") && my >= sy0 && my < sy0 + 18 && mx < sx0 + 50) {
            abrirApp("inicio");
            return true;
        }
        switch (app) {
            case "inicio" -> {
                for (int i = 0; i < APPS.length; i++) {
                    int ix = sx0 + 12 + (i % 3) * 54, iy = sy0 + 70 + (i / 3) * 62;
                    if (mx >= ix && mx < ix + 32 && my >= iy && my < iy + 32) {
                        if (APPS[i].id.equals("camara")) {
                            foto();
                        } else {
                            abrirApp(APPS[i].id);
                        }
                        return true;
                    }
                }
            }
            case "toktik" -> {
                int i = Math.floorMod(toktik, VIDEOS.length);
                if (mx > sx1 - 32 && my > sy0 + 140 && my < sy0 + 172) {
                    if (!ME_GUSTA.add(i)) ME_GUSTA.remove(i);
                    return true;
                }
            }
            case "insta" -> {
                if (mx >= sx1 - 56 && my >= sy0 + 3 && my < sy0 + 15) {
                    foto();
                    return true;
                }
            }
            case "llamadas" -> {
                int y = sy0 + 28;
                for (String[] l : LLAMADAS) {
                    if (mx >= sx0 + 6 && mx < sx1 - 6 && my >= y && my < y + 30) {
                        RESPUESTAS.put("112", "Llamando a " + l[1] + "...");
                        Red.CANAL.sendToServer(new Red.PeticionMovil("112", l[0]));
                        return true;
                    }
                    y += 36;
                }
            }
            default -> { }
        }
        return super.mouseClicked(mx, my, boton);
    }

    private void foto() {
        hacerFoto = true;
        ultimaApp = "insta";
        onClose();
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        switch (app) {
            case "toktik" -> {
                toktik += delta < 0 ? 1 : -1;
                desliz = delta < 0 ? 60 : -60;
            }
            case "ia" -> scrollChat -= (int) (delta * 12);
            case "insta" -> scrollInsta -= (int) (delta * 20);
            default -> { }
        }
        return true;
    }

    @Override
    public boolean keyPressed(int k, int sc, int mod) {
        if (app.equals("ia") && (k == GLFW.GLFW_KEY_ENTER || k == GLFW.GLFW_KEY_KP_ENTER)) {
            enviar();
            return true;
        }
        if (app.equals("toktik") && (k == GLFW.GLFW_KEY_DOWN || k == GLFW.GLFW_KEY_UP)) {
            toktik += k == GLFW.GLFW_KEY_DOWN ? 1 : -1;
            return true;
        }
        if (k == GLFW.GLFW_KEY_ESCAPE && !app.equals("inicio")) {
            abrirApp("inicio");
            return true;
        }
        if (entrada.isFocused() && entrada.visible) {
            return entrada.keyPressed(k, sc, mod) || entrada.canConsumeInput() || super.keyPressed(k, sc, mod);
        }
        return super.keyPressed(k, sc, mod);
    }
}
