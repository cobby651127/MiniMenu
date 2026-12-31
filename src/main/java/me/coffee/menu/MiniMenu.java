package me.coffee.menu;

import net.kyori.adventure.key.Key;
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

    private static final float PIX = 0.4f;   // 材質 1 像素 = 0.01 格
    private static final Key FONT = Key.key("coffee", "gui");
    private static final Map<String, Character> GLYPH = new HashMap<>();
    private static final Map<String, Integer> HEIGHT = new HashMap<>();
    static {
        String[] n = {"bg","title","card","btn","btn_hover","chest_gold","chest_iron","chest_void","left","right","close","cursor"};
        int[] h = {180,22,120,18,18,56,56,56,24,24,16,16};
        for (int i = 0; i < n.length; i++) { GLYPH.put(n[i], (char) (0xE001 + i)); HEIGHT.put(n[i], h[i]); }
    }

    private record Button(TextDisplay image, double x, double y, double w, double h, Runnable action) {}

    private static final class Session {
        ArmorStand seat;
        TextDisplay cursor;
        Location eye, back;
        final List<Entity> page = new ArrayList<>();
        final List<Button> buttons = new ArrayList<>();
        Button hover;
        int index;
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
    }

    @Override public void onDisable() {
        new ArrayList<>(sessions.keySet()).forEach(id -> close(Bukkit.getPlayer(id)));
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("minimenu.reload")) return true;
            new ArrayList<>(sessions.keySet()).forEach(id -> close(Bukkit.getPlayer(id)));
            reloadConfig();
            sender.sendMessage("MiniMenu 設定已重新載入");
            return true;
        }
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
            s.cursor = image(p, s, "cursor", 0, 0, 0.14);
            render(p, s);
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

    private TextDisplay spawn(Player p, Session s, Component c, double x, double y, double closer, float scale, double centerPx) {
        TextDisplay d = s.eye.getWorld().spawn(at(s, x, y - centerPx * 0.025 * scale, closer), TextDisplay.class, t -> {
            t.text(c);
            t.setLineWidth(10000);
            t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            t.setBrightness(new Display.Brightness(15, 15));
            t.setTeleportDuration(1);
            t.setPersistent(false);
            t.setVisibleByDefault(false);
            t.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(scale), new AxisAngle4f()));
        });
        p.showEntity(this, d);
        return d;
    }

    private static Component glyph(String name) {
        return Component.text(String.valueOf(GLYPH.get(name))).font(FONT);
    }

    private TextDisplay image(Player p, Session s, String name, double x, double y, double closer) {
        return spawn(p, s, glyph(name), x, y, closer, PIX, 10 - HEIGHT.get(name) / 2.0);
    }

    private void picture(Player p, Session s, String name, double x, double y, double closer) {
        s.page.add(image(p, s, name, x, y, closer));
    }

    private void label(Player p, Session s, String str, double x, double y, double closer, float scale) {
        s.page.add(spawn(p, s, Component.text(str), x, y, closer, scale, 5));
    }

    private void button(Player p, Session s, String img, double x, double y, double w, double h, Runnable action) {
        TextDisplay d = image(p, s, img, x, y, 0.04);
        s.page.add(d);
        s.buttons.add(new Button(img.equals("btn") ? d : null, x, y, w, h, action));
    }

    private void clearPage(Session s) {
        s.page.forEach(Entity::remove);
        s.page.clear();
        s.buttons.clear();
        s.hover = null;
    }

    private void render(Player p, Session s) {
        clearPage(s);
        picture(p, s, "bg", 0, 0, 0);
        picture(p, s, "title", 0, 0.73, 0.03);
        label(p, s, getConfig().getString("title", "寶箱大廳"), 0, 0.73, 0.07, 0.45f);
        button(p, s, "close", 1.14, 0.74, 0.16, 0.16, () -> close(p));

        List<Map<?, ?>> crates = getConfig().getMapList("crates");
        if (crates.isEmpty()) return;
        int size = crates.size();
        s.index = Math.floorMod(s.index, size);
        Map<?, ?> c = crates.get(s.index);

        picture(p, s, "card", 0, 0.02, 0.02);
        picture(p, s, icon(c), 0, 0.2, 0.06);
        label(p, s, value(c, "name"), 0, -0.25, 0.07, 0.38f);
        label(p, s, value(c, "status"), 0, -0.45, 0.07, 0.28f);
        if (size > 1) {
            Map<?, ?> next = crates.get((s.index + 1) % size);
            picture(p, s, icon(next), 0.8, 0.1, 0.04);
            label(p, s, value(next, "name"), 0.8, -0.3, 0.05, 0.25f);
            button(p, s, "left", -1.14, 0, 0.16, 0.24, () -> { s.index--; render(p, s); });
            button(p, s, "right", 1.14, 0, 0.16, 0.24, () -> { s.index++; render(p, s); });
        }
        button(p, s, "btn", -0.36, -0.69, 0.64, 0.18, () -> p.sendMessage(value(c, "reward-info")));
        label(p, s, "查看獎池", -0.36, -0.69, 0.08, 0.32f);
        button(p, s, "btn", 0.36, -0.69, 0.64, 0.18, () -> open(p, c));
        label(p, s, "開啟寶箱", 0.36, -0.69, 0.08, 0.32f);
        label(p, s, (s.index + 1) + " / " + size, 0, -0.83, 0.05, 0.25f);
    }

    private static String value(Map<?, ?> m, String key) {
        Object o = m.get(key);
        return o == null ? "" : o.toString();
    }

    private static String icon(Map<?, ?> m) {
        String i = value(m, "icon");
        return i.startsWith("chest_") && GLYPH.containsKey(i) ? i : "chest_iron";
    }

    private void open(Player p, Map<?, ?> crate) {
        close(p);
        p.playSound(p, Sound.BLOCK_CHEST_OPEN, 1f, 1f);
        if (crate.get("commands") instanceof List<?> list) {
            for (Object cmd : list) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.toString().replace("%player%", p.getName()));
            }
        }
    }

    private void tick() {
        sessions.forEach((id, s) -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null || s.cursor == null) return;
            float yaw = Math.max(-35, Math.min(35, Location.normalizeYaw(p.getYaw())));
            float pitch = Math.max(-25, Math.min(25, p.getPitch()));
            double x = Math.tan(Math.toRadians(yaw)) * DIST;
            double y = -Math.tan(Math.toRadians(pitch)) * DIST;
            // 游標材質的尖端在左上角，所以中心往右下偏
            s.cursor.teleport(at(s, x + 0.08, y - 0.08 - (10 - 8) * 0.025 * PIX, 0.14));

            Button now = null;
            for (Button b : s.buttons) {
                if (Math.abs(x - b.x()) <= b.w() / 2 && Math.abs(y - b.y()) <= b.h() / 2) now = b;
            }
            if (now != s.hover) {
                if (s.hover != null && s.hover.image() != null) s.hover.image().text(glyph("btn"));
                if (now != null) {
                    if (now.image() != null) now.image().text(glyph("btn_hover"));
                    p.playSound(p, Sound.UI_BUTTON_CLICK, 0.3f, 1.8f);
                }
                s.hover = now;
            }
        });
    }

    @EventHandler public void onClick(PlayerAnimationEvent e) {
        Session s = sessions.get(e.getPlayer().getUniqueId());
        if (s == null || e.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        e.setCancelled(true);
        if (s.hover != null) s.hover.action().run();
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
        clearPage(s);
        if (s.cursor != null) s.cursor.remove();
        s.seat.remove();
        if (!p.isDead()) p.teleport(s.back);
    }
}
