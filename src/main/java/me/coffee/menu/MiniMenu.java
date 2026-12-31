package me.coffee.menu;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.*;

public final class MiniMenu extends JavaPlugin implements Listener {
    private static final double DIST = 2.0;   // 畫面距離眼睛幾格
    private final Map<UUID, Session> sessions = new HashMap<>();

    private static final class Session {
        ArmorStand seat;
        TextDisplay title, button, cursor;
        Location eye, back;
        double x, y;
        boolean hover;
    }

    @Override public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
    }

    @Override public void onDisable() {
        new ArrayList<>(sessions.keySet()).forEach(id -> close(Bukkit.getPlayer(id)));
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (sender instanceof Player p && !sessions.containsKey(p.getUniqueId()) && p.getVehicle() == null) open(p);
        return true;
    }

    private void open(Player p) {
        Session s = new Session();
        s.back = p.getLocation();
        Location base = s.back.clone();
        base.setYaw(0);
        base.setPitch(0);
        p.teleport(base);
        s.seat = p.getWorld().spawn(base, ArmorStand.class, a -> {
            a.setVisible(false);
            a.setMarker(true);
            a.setGravity(false);
            a.setPersistent(false);
        });
        s.seat.addPassenger(p);
        sessions.put(p.getUniqueId(), s);

        // 等坐好再取眼睛位置
        getServer().getScheduler().runTaskLater(this, () -> {
            if (sessions.get(p.getUniqueId()) != s) return;
            s.eye = p.getEyeLocation();
            s.title = text(p, s, 0, 0.45, 0, "  寶箱大廳  ", 0.8f, Color.fromARGB(220, 20, 24, 32));
            s.button = text(p, s, 0, -0.45, 0, "    開啟寶箱    ", 0.5f, Color.fromARGB(230, 90, 90, 100));
            s.cursor = text(p, s, 0, 0, 0.1, "➤", 0.35f, Color.fromARGB(0, 0, 0, 0));
            p.sendActionBar(Component.text("移動視角控制游標，左鍵點擊，Shift 關閉"));
        }, 3L);
    }

    /** x 向右、y 向上，單位為格；closer 是往玩家靠近多少 */
    private Location at(Session s, double x, double y, double closer) {
        double k = (DIST - closer) / DIST;
        Location l = s.eye.clone().add(-x * k, y * k, DIST - closer);
        l.setYaw(180);
        l.setPitch(0);
        return l;
    }

    private TextDisplay text(Player p, Session s, double x, double y, double closer, String str, float scale, Color bg) {
        TextDisplay d = s.eye.getWorld().spawn(at(s, x, y, closer), TextDisplay.class, t -> {
            t.text(Component.text(str));
            t.setBackgroundColor(bg);
            t.setSeeThrough(true);
            t.setBrightness(new Display.Brightness(15, 15));
            t.setTeleportDuration(1);
            t.setPersistent(false);
            t.setVisibleByDefault(false);
            t.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(scale), new AxisAngle4f()));
        });
        p.showEntity(this, d);
        return d;
    }

    private void tick() {
        sessions.forEach((id, s) -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null || s.cursor == null) return;
            float yaw = Math.max(-35, Math.min(35, Location.normalizeYaw(p.getYaw())));
            float pitch = Math.max(-25, Math.min(25, p.getPitch()));
            s.x = Math.tan(Math.toRadians(yaw)) * DIST;
            s.y = -Math.tan(Math.toRadians(pitch)) * DIST;
            s.cursor.teleport(at(s, s.x, s.y, 0.1));

            boolean hover = Math.abs(s.x) <= 0.42 && s.y >= -0.45 && s.y <= -0.32;
            if (hover != s.hover) {
                s.hover = hover;
                s.button.setBackgroundColor(hover ? Color.fromARGB(255, 214, 160, 50) : Color.fromARGB(230, 90, 90, 100));
                if (hover) p.playSound(p, Sound.UI_BUTTON_CLICK, 0.3f, 1.8f);
            }
        });
    }

    @EventHandler public void onClick(PlayerAnimationEvent e) {
        Session s = sessions.get(e.getPlayer().getUniqueId());
        if (s == null || e.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        e.setCancelled(true);
        if (s.hover) {
            e.getPlayer().playSound(e.getPlayer(), Sound.BLOCK_CHEST_OPEN, 1f, 1f);
            e.getPlayer().sendMessage("你按了「開啟寶箱」！");
        }
    }

    @EventHandler public void onDismount(EntityDismountEvent e) {
        if (e.getEntity() instanceof Player p && sessions.containsKey(p.getUniqueId())) {
            getServer().getScheduler().runTask(this, () -> close(p));
        }
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) { close(e.getPlayer()); }

    @EventHandler public void onDeath(org.bukkit.event.entity.PlayerDeathEvent e) { close(e.getPlayer()); }

    private void close(Player p) {
        if (p == null) return;
        Session s = sessions.remove(p.getUniqueId());
        if (s == null) return;
        for (Entity d : new Entity[]{s.title, s.button, s.cursor}) if (d != null) d.remove();
        s.seat.remove();
        if (!p.isDead()) p.teleport(s.back);
    }
}
