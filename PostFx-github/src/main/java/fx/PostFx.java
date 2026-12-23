package fx;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class PostFx extends JavaPlugin implements Listener {
    private record State(GameMode mode, org.bukkit.Location location, LivingEntity camera) {}
    private final Map<UUID, State> active = new HashMap<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        try {
            createPack();
        } catch (IOException e) {
            getLogger().severe("Не удалось создать ресурспак: " + e.getMessage());
        }
    }

    @Override
    public void onDisable() {
        for (UUID id : new ArrayList<>(active.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) clear(p);
        }
    }

    private void createPack() throws IOException {
        Files.createDirectories(getDataFolder().toPath());
        Path zip = getDataFolder().toPath().resolve("postfx-pack.zip");
        try (OutputStream os = Files.newOutputStream(zip);
             ZipOutputStream out = new ZipOutputStream(os)) {
            add(out, "pack.mcmeta",
                "{\"pack\":{\"description\":\"PostFx blur\",\"min_format\":75,\"max_format\":75}}");
            // Эффект камеры крипера заменяется на блюр
            add(out, "assets/minecraft/post_effect/creeper.json",
                "{\"targets\":{\"swap\":{}},\"passes\":["
                + pass("minecraft:main", "swap", "1.0,0.0") + ","
                + pass("swap", "minecraft:main", "0.0,1.0") + "]}");
        }
        getLogger().info("Ресурспак создан: " + zip);
    }

    private static String pass(String in, String output, String dir) {
        return "{\"vertex_shader\":\"minecraft:core/screenquad\","
            + "\"fragment_shader\":\"minecraft:post/box_blur\","
            + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"" + in + "\",\"bilinear\":true}],"
            + "\"output\":\"" + output + "\","
            + "\"uniforms\":{\"BlurConfig\":["
            + "{\"name\":\"BlurDir\",\"type\":\"vec2\",\"value\":[" + dir + "]},"
            + "{\"name\":\"Radius\",\"type\":\"float\",\"value\":12.0}]}}";
    }

    private static void add(ZipOutputStream out, String name, String text) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) return false;
        Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1])
                : sender instanceof Player p ? p : null;
        if (target == null) {
            sender.sendMessage("Игрок не найден");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "blur" -> apply(target, EntityType.CREEPER);
            case "invert" -> apply(target, EntityType.ENDERMAN);
            case "clear" -> clear(target);
            default -> { return false; }
        }
        return true;
    }

    private void apply(Player p, EntityType type) {
        clear(p);
        var location = p.getLocation();
        LivingEntity camera = (LivingEntity) p.getWorld().spawnEntity(location, type);
        camera.setAI(false);
        camera.setGravity(false);
        camera.setSilent(true);
        camera.setInvisible(true);
        camera.setInvulnerable(true);
        camera.setPersistent(false);
        active.put(p.getUniqueId(), new State(p.getGameMode(), location, camera));
        p.setGameMode(GameMode.SPECTATOR);
        // Ждём, пока клиент получит сущность
        Bukkit.getScheduler().runTaskLater(this, () -> {
            State s = active.get(p.getUniqueId());
            if (s != null && s.camera().equals(camera) && camera.isValid()) p.setSpectatorTarget(camera);
        }, 3L);
    }

    private void clear(Player p) {
        State s = active.remove(p.getUniqueId());
        if (s == null) return;
        p.setSpectatorTarget(null);
        s.camera().remove();
        p.teleport(s.location());
        p.setGameMode(s.mode());
    }

    // Shift не должен снимать эффект
    @EventHandler
    public void onStop(PlayerStopSpectatingEntityEvent e) {
        State s = active.get(e.getPlayer().getUniqueId());
        if (s != null && s.camera().equals(e.getSpectatorTarget()) && s.camera().isValid()) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        clear(e.getPlayer());
    }
}
