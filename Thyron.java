package thyron;

import com.google.gson.Gson;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.*;
import org.lwjgl.glfw.GLFW;

import java.nio.file.*;
import java.util.*;

public class Thyron implements ClientModInitializer {
    public static class Chest { public boolean on; public String x = "", y = "", z = "", every = "5", items = ""; public transient long next; }
    public static class Profile {
        public boolean plant = true; public Chest store = new Chest(), supply = new Chest();
        Profile() {}
        Profile(String drop) { store.items = drop; supply.items = "bread 32"; supply.every = "10"; }
    }
    public static class Config {
        public Profile wart = new Profile("nether_wart");
        public Profile mobs = new Profile("rotten_flesh, bone, arrow, blaze_rod");
        public String targets = "zombie, skeleton, blaze";
    }
    public static Config cfg = new Config();
    public static String mode = ""; // "", "wart", "mobs"
    static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("thyronbots.json");

    static final MinecraftClient mc = MinecraftClient.getInstance();
    static BlockPos home;
    static Chest trip;          // skrzynia, do której właśnie idziemy
    static boolean taking, returning, opened;
    static long tripStart, tick;
    static int wait;
    static final Map<BlockPos, Long> skip = new HashMap<>();

    public static void save() {
        try { Files.writeString(FILE, new Gson().toJson(cfg)); } catch (Exception e) { say("Nie zapisano ustawień"); }
    }

    @Override
    public void onInitializeClient() {
        try { if (Files.exists(FILE)) cfg = new Gson().fromJson(Files.readString(FILE), Config.class); } catch (Exception ignored) {}
        KeyBinding menu = KeyBindingHelper.registerKeyBinding(new KeyBinding("Menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, "ThyronBots"));
        KeyBinding stop = KeyBindingHelper.registerKeyBinding(new KeyBinding("Stop", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "ThyronBots"));
        ClientTickEvents.END_CLIENT_TICK.register(c -> {
            if (c.player == null || c.world == null) { mode = ""; trip = null; return; }
            while (menu.wasPressed()) c.setScreen(new Menu());
            while (stop.wasPressed()) toggle("");
            tick++;
            if (!mode.isEmpty()) run();
        });
    }

    public static void toggle(String m) {
        walk(false);
        mode = mode.equals(m) ? "" : m;
        trip = null; returning = false; skip.clear();
        home = mc.player.getBlockPos();
        cfg.wart.store.next = cfg.wart.supply.next = cfg.mobs.store.next = cfg.mobs.supply.next = 0;
        say(mode.isEmpty() ? "Wyłączone" : "Włączone: " + (mode.equals("wart") ? "Brodawki" : "Spawner"));
    }

    static void say(String s) { if (mc.player != null) mc.player.sendMessage(Text.literal("[ThyronBots] " + s), true); }
    static String id(ItemStack s) { return Registries.ITEM.getId(s.getItem()).getPath(); }

    static void run() {
        boolean container = mc.player.currentScreenHandler instanceof GenericContainerScreenHandler;
        if (mc.currentScreen != null && !(trip != null && container)) { walk(false); return; }
        if (wait > 0) { wait--; return; }
        Profile p = mode.equals("wart") ? cfg.wart : cfg.mobs;
        if (trip != null) { visit(p); return; }
        if (returning) { if (goTo(Vec3d.ofBottomCenter(home), 0.4)) returning = false; return; }
        boolean full = mc.player.getInventory().getEmptySlot() == -1;
        if (due(p.store, full)) start(p.store, false);
        else if (due(p.supply, false) && needs(p.supply)) start(p.supply, true);
        else if (mode.equals("mobs")) fight();
        else if (!full) farm(p);
        else { walk(false); say("Pełny ekwipunek"); }
    }

    static boolean due(Chest c, boolean urgent) {
        if (!c.on) return false;
        if (c == profile().store) {
            boolean has = mc.player.getInventory().main.stream().anyMatch(s -> !s.isEmpty() && wants(c, id(s)) > 0);
            if (!has || (profile() == cfg.wart && profile().plant && !urgent && count("nether_wart") <= 64)) return false;
        }
        return tick >= c.next || (urgent && c.next - tick > 0 && tick - tripStart > 1200);
    }
    static Profile profile() { return mode.equals("wart") ? cfg.wart : cfg.mobs; }

    // pozycje listy: "nazwa" albo "nazwa liczba"
    static int wants(Chest c, String item) {
        for (String line : c.items.split(",")) {
            String[] a = line.trim().replace("minecraft:", "").split("\\s+");
            if (a[0].equals(item)) try { return a.length > 1 ? Integer.parseInt(a[1]) : 9999; } catch (NumberFormatException e) { return 9999; }
        }
        return 0;
    }
    static int count(String item) { return mc.player.getInventory().main.stream().filter(s -> id(s).equals(item)).mapToInt(ItemStack::getCount).sum(); }
    static boolean needs(Chest c) {
        return Arrays.stream(c.items.split(",")).map(l -> l.trim().replace("minecraft:", "").split("\\s+")[0])
            .anyMatch(n -> !n.isEmpty() && count(n) < Math.min(wants(c, n), 64));
    }

    static void start(Chest c, boolean take) { trip = c; taking = take; opened = false; tripStart = tick; }

    static void end(Chest c, String msg) {
        int minutes = 5;
        try { minutes = Math.max(1, Integer.parseInt(c.every.trim())); } catch (NumberFormatException ignored) {}
        c.next = tick + (msg == null ? minutes * 1200L : 1200);
        if (msg != null) say(msg);
        if (mc.player.currentScreenHandler instanceof GenericContainerScreenHandler) mc.player.closeHandledScreen();
        trip = null; walk(false); returning = mode.equals("mobs");
    }

    static void visit(Profile p) {
        Chest c = trip;
        if (tick - tripStart > 600) { end(c, "Nie mogę dojść do skrzyni albo jej otworzyć"); return; }
        if (mc.player.currentScreenHandler instanceof GenericContainerScreenHandler h) {
            walk(false);
            int size = h.getRows() * 9;
            int from = taking ? 0 : size, to = taking ? size : h.slots.size();
            boolean kept = false;
            for (int i = from; i < to; i++) {
                ItemStack s = h.getSlot(i).getStack();
                if (s.isEmpty() || wants(c, id(s)) == 0) continue;
                if (taking && (count(id(s)) >= wants(c, id(s)) || mc.player.getInventory().getEmptySlot() == -1)) continue;
                // przy sadzeniu jeden stack brodawek zostaje
                if (!taking && !kept && p == cfg.wart && p.plant && id(s).equals("nether_wart")) { kept = true; continue; }
                int before = s.getCount();
                mc.interactionManager.clickSlot(h.syncId, i, 0, SlotActionType.QUICK_MOVE, mc.player);
                if (h.getSlot(i).getStack().getCount() != before) { wait = 3; return; }
            }
            end(c, null);
            return;
        }
        BlockPos at;
        try { at = new BlockPos(Integer.parseInt(c.x.trim()), Integer.parseInt(c.y.trim()), Integer.parseInt(c.z.trim())); }
        catch (NumberFormatException e) { end(c, "Wpisz X, Y, Z skrzyni"); return; }
        BlockPos chest = null;
        for (BlockPos b : BlockPos.iterateOutwards(at, 4, 4, 4)) {
            Block block = mc.world.getBlockState(b).getBlock();
            if (block instanceof ChestBlock || block instanceof BarrelBlock) { chest = b.toImmutable(); break; }
        }
        if (!goTo(Vec3d.ofCenter(chest != null ? chest : at), 3)) return;
        if (chest == null) { end(c, "Nie ma skrzyni przy tych kordach"); return; }
        click(chest);
        wait = 15;
    }

    static void click(BlockPos b) {
        look(Vec3d.ofCenter(b));
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, new BlockHitResult(Vec3d.ofCenter(b), Direction.UP, b, false));
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    static void look(Vec3d t) {
        Vec3d d = t.subtract(mc.player.getEyePos());
        mc.player.setYaw((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
        mc.player.setPitch((float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z))));
    }

    static void walk(boolean on) {
        mc.options.forwardKey.setPressed(on);
        mc.options.jumpKey.setPressed(on && mc.player != null && mc.player.horizontalCollision);
    }

    // idzie prosto do celu (bez omijania przeszkód); true = na miejscu
    static boolean goTo(Vec3d t, double range) {
        Vec3d pos = mc.player.getPos();
        if (Math.hypot(t.x - pos.x, t.z - pos.z) <= range) { walk(false); return true; }
        look(new Vec3d(t.x, mc.player.getEyeY(), t.z));
        walk(true);
        return false;
    }

    static void fight() {
        if (mc.player.getAttackCooldownProgress(0) < 1) return;
        List<String> list = Arrays.stream(cfg.targets.split(",")).map(String::trim).toList();
        for (Entity e : mc.world.getEntities()) {
            if (!e.isAlive() || e.distanceTo(mc.player) > 3.5 || !list.contains(Registries.ENTITY_TYPE.getId(e.getType()).getPath())) continue;
            for (int i = 0; i < 9; i++) if (id(mc.player.getInventory().getStack(i)).endsWith("_sword")) { mc.player.getInventory().selectedSlot = i; break; }
            look(e.getBoundingBox().getCenter());
            mc.interactionManager.attackEntity(mc.player, e);
            mc.player.swingHand(Hand.MAIN_HAND);
            return;
        }
    }

    static boolean hold(String item) {
        var inv = mc.player.getInventory();
        for (int i = 0; i < 36; i++) {
            if (!id(inv.getStack(i)).equals(item)) continue;
            if (i < 9) inv.selectedSlot = i;
            else mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, i, inv.selectedSlot, SlotActionType.SWAP, mc.player);
            return true;
        }
        return false;
    }

    static void farm(Profile p) {
        BlockPos target = null;
        boolean ripe = false;
        double best = Double.MAX_VALUE;
        boolean seeds = p.plant && count("nether_wart") > 0;
        for (BlockPos b : BlockPos.iterateOutwards(mc.player.getBlockPos(), 32, 2, 32)) {
            if (skip.getOrDefault(b, 0L) > tick) continue;
            BlockState s = mc.world.getBlockState(b);
            boolean r = s.isOf(Blocks.NETHER_WART) && s.get(NetherWartBlock.AGE) == 3;
            boolean empty = seeds && s.isOf(Blocks.SOUL_SAND) && mc.world.getBlockState(b.up()).isAir();
            if (!r && !empty) continue;
            double d = b.getSquaredDistance(mc.player.getPos());
            if (r && !ripe || r == ripe && d < best) { target = b.toImmutable(); ripe = r; best = d; }
        }
        if (target == null) { walk(false); return; }
        if (!goTo(Vec3d.ofCenter(target), ripe ? 1.2 : 2.5)) return;
        if (ripe) { look(Vec3d.ofCenter(target)); mc.interactionManager.attackBlock(target, Direction.UP); mc.player.swingHand(Hand.MAIN_HAND); }
        else if (hold("nether_wart")) click(target);
        skip.put(target, tick + 40);
        wait = 3;
    }
}
