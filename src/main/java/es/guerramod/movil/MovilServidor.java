package es.guerramod.movil;

import es.guerramod.cuerpo.Cuerpo;
import es.guerramod.incendios.Meteo;
import es.guerramod.pueblo.Dni;
import es.guerramod.pueblo.Pueblos;
import es.guerramod.pueblo.Rol;
import es.guerramod.pueblo.Trabajos;
import es.guerramod.red.Red;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/** Lo que el móvil pide al servidor: asistente, mapa, noticias y llamadas. */
public final class MovilServidor {
    private MovilServidor() {}

    public static void peticion(ServerPlayer p, String app, String texto) {
        String r = switch (app) {
            case "ia" -> Asistente.responder(p, texto);
            case "mapa" -> mapa(p);
            case "noticias" -> noticias(p);
            case "112" -> llamar(p, texto);
            default -> "";
        };
        Red.CANAL.send(PacketDistributor.PLAYER.with(() -> p), new Red.RespuestaMovil(app, r));
    }

    static String direccion(float yaw) {
        String[] d = {"sur", "suroeste", "oeste", "noroeste", "norte", "noreste", "este", "sureste"};
        return d[Math.floorMod(Math.round(yaw / 45f), 8)];
    }

    static Pueblos.Pueblo puebloCercano(ServerPlayer p) {
        ServerLevel l = p.serverLevel();
        return Pueblos.get(l).cercano(p.blockPosition(), 2000);
    }

    static String mapa(ServerPlayer p) {
        ServerLevel l = p.serverLevel();
        BlockPos b = p.blockPosition();
        String bioma = l.getBiome(b).unwrapKey().map(k -> k.location().getPath().replace('_', ' ')).orElse("?");
        StringBuilder s = new StringBuilder();
        s.append("📍 X ").append(b.getX()).append("  Y ").append(b.getY()).append("  Z ").append(b.getZ()).append('\n');
        s.append("🧭 Miras al ").append(direccion(p.getYRot())).append('\n');
        s.append("🌍 Bioma: ").append(bioma).append('\n');
        Pueblos.Pueblo pu = puebloCercano(p);
        if (pu != null) {
            int dist = (int) Math.sqrt(pu.centro.distSqr(b));
            s.append("🏘 ").append(pu.nombre).append(" a ").append(dist).append(" m (")
                    .append(Trabajos.censo(pu.id).todos.size()).append(" hab.)\n");
            s.append("   Centro: ").append(pu.centro.getX()).append(", ").append(pu.centro.getZ()).append('\n');
        } else {
            s.append("🏘 No hay pueblos en 2 km\n");
        }
        BlockPos spawn = l.getSharedSpawnPos();
        s.append("🏠 Punto de inicio a ").append((int) Math.sqrt(spawn.distSqr(b))).append(" m");
        return s.toString();
    }

    static int fuegos(ServerLevel l, BlockPos c, int r) {
        int n = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = -r; x <= r; x += 2) {
            for (int z = -r; z <= r; z += 2) {
                int top = l.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, c.getX() + x, c.getZ() + z);
                for (int y = top - 2; y <= top + 1; y++) {
                    if (l.getBlockState(m.set(c.getX() + x, y, c.getZ() + z)).is(BlockTags.FIRE)) n++;
                }
            }
        }
        return n;
    }

    static String noticias(ServerPlayer p) {
        ServerLevel l = p.serverLevel();
        List<String> n = new ArrayList<>();
        int dia = es.guerramod.clima.Estaciones.dia(l);
        n.add("📅 Día " + (dia % 200 + 1) + " de " + es.guerramod.clima.Estaciones.NOMBRES[dia / 200].toLowerCase()
                + (es.guerramod.clima.Estaciones.navidad(dia) ? " · 🎄 ¡Es Navidad!" : ""));
        Meteo m = Meteo.en(l, p.blockPosition());
        n.add(String.format("🌡 %.0f °C, humedad %.0f %%, viento %.0f km/h", m.temperatura(), m.humedad(), m.viento()));
        if (m.riesgo() >= 3) n.add("🔥 ALERTA: riesgo de incendio " + (m.riesgo() >= 4 ? "EXTREMO" : "alto") + " en la zona");
        if (m.temperatura() < -10) n.add("❄ AVISO: frío extremo. Abrígate y busca calor");
        if (l.isThundering()) n.add("⛈ Tormenta eléctrica sobre la zona");
        else if (l.isRaining()) n.add("🌧 Lluvia en la comarca");
        int f = fuegos(l, p.blockPosition(), 48);
        if (f > 0) n.add("🚒 Hay " + f + " focos de fuego a menos de 50 m. Llama al 112");
        Pueblos ps = Pueblos.get(l);
        for (Pueblos.Pueblo pu : ps.todos()) {
            if (pu.enemigo != null) {
                Pueblos.Pueblo en = ps.pueblo(pu.enemigo);
                if (en != null) n.add("⚔ " + pu.nombre + " está en guerra contra " + en.nombre);
            }
        }
        n.add("🏘 Hay " + ps.todos().size() + " pueblos y ciudades en el mundo");
        for (ServerPlayer o : l.players()) {
            if (o != p) n.add("👤 " + o.getName().getString() + " está conectado");
        }
        return String.join("\n", n);
    }

    static String llamar(ServerPlayer p, String quien) {
        ServerLevel l = p.serverLevel();
        CompoundTag c = Cuerpo.datos(p);
        long ahora = l.getGameTime();
        if (ahora - c.getLong("ultima112") < 1200) return "📵 Línea ocupada. Espera un minuto antes de volver a llamar.";
        c.putLong("ultima112", ahora);
        switch (quien) {
            case "bomberos" -> {
                llegan(p, Rol.BOMBERO, 3);
                return "🚒 112: «Bomberos en camino». Han llegado 3 bomberos con mangueras.";
            }
            case "policia" -> {
                llegan(p, Rol.POLICIA, 2);
                return "🚓 091: «Patrulla enviada». Han llegado 2 agentes de la Policía Nacional.";
            }
            default -> {
                p.heal(p.getMaxHealth());
                p.removeAllEffects();
                p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 1));
                p.getFoodData().eat(6, 0.6f);
                return "🚑 112: «Ambulancia en camino». Los sanitarios te han atendido: estás curado.";
            }
        }
    }

    private static void llegan(ServerPlayer p, Rol rol, int n) {
        ServerLevel l = p.serverLevel();
        for (int i = 0; i < n; i++) {
            Villager v = EntityType.VILLAGER.create(l);
            if (v == null) continue;
            double a = l.random.nextDouble() * Math.PI * 2;
            BlockPos b = l.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    p.blockPosition().offset((int) (Math.cos(a) * 4), 0, (int) (Math.sin(a) * 4)));
            v.moveTo(b.getX() + 0.5, b.getY(), b.getZ() + 0.5, l.random.nextFloat() * 360, 0);
            v.finalizeSpawn(l, l.getCurrentDifficultyAt(b), MobSpawnType.EVENT, null, null);
            l.addFreshEntity(v);
            Dni.asegurar(l, v);
            Trabajos.asignar(l, v, rol);
        }
    }
}
