package thyron;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class Menu extends Screen {
    private static boolean mobs;
    private final List<Object[]> labels = new ArrayList<>();

    public Menu() { super(Text.literal("ThyronBots")); }

    private void button(int x, int y, int w, String text, Runnable run) {
        addDrawableChild(ButtonWidget.builder(Text.literal(text), b -> run.run()).dimensions(x, y, w, 20).build());
    }
    private void field(int x, int y, int w, String label, String value, Consumer<String> set) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, x, y, w, 18, Text.literal(label));
        f.setMaxLength(200);
        f.setText(value);
        f.setChangedListener(set);
        addDrawableChild(f);
        labels.add(new Object[]{label, x, y - 10});
    }

    private void panel(int x, String name, Thyron.Chest c) {
        button(x, 50, 150, name + ": " + (c.on ? "WŁ" : "WYŁ"), () -> { c.on = !c.on; clearAndInit(); });
        field(x, 84, 46, "X", c.x, v -> c.x = v);
        field(x + 52, 84, 46, "Y", c.y, v -> c.y = v);
        field(x + 104, 84, 46, "Z", c.z, v -> c.z = v);
        button(x, 106, 150, "Użyj mojej pozycji", () -> {
            var p = client.player.getBlockPos();
            c.x = "" + p.getX(); c.y = "" + p.getY(); c.z = "" + p.getZ();
            clearAndInit();
        });
        field(x, 138, 150, "Co ile minut", c.every, v -> c.every = v);
        field(x, 168, 150, "Przedmioty (po przecinku)", c.items, v -> c.items = v);
    }

    @Override
    protected void init() {
        labels.clear();
        Thyron.Profile p = mobs ? Thyron.cfg.mobs : Thyron.cfg.wart;
        int left = width / 2 - 155;
        button(left, 24, 150, (mobs ? "" : "> ") + "Brodawki", () -> { mobs = false; clearAndInit(); });
        button(left + 160, 24, 150, (mobs ? "> " : "") + "Spawner", () -> { mobs = true; clearAndInit(); });
        panel(left, "Magazyn (wkłada)", p.store);
        panel(left + 160, "Zapasy (bierze)", p.supply);
        if (mobs) field(left, 198, 310, "Moby", Thyron.cfg.targets, v -> Thyron.cfg.targets = v);
        else button(left, 192, 310, "Sadzenie: " + (p.plant ? "WŁ" : "WYŁ"), () -> { p.plant = !p.plant; clearAndInit(); });
        String mode = mobs ? "mobs" : "wart";
        button(left, 220, 150, Thyron.mode.equals(mode) ? "STOP" : "START", () -> { Thyron.save(); close(); Thyron.toggle(mode); });
        button(left + 160, 220, 150, "Zapisz", () -> { Thyron.save(); close(); });
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        ctx.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFFFFF);
        for (Object[] l : labels) ctx.drawTextWithShadow(textRenderer, (String) l[0], (int) l[1], (int) l[2], 0xAAAAAA);
    }

    @Override
    public boolean shouldPause() { return false; }
}
