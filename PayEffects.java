package dev.baypay;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;

/** All visuals + sounds. Everything is drawn with plain filled rectangles on the HUD. */
public final class PayEffects {

    private record Cue(long atMs, SoundEvent sound, float pitch, int layers) {}

    private static final List<Cue> pending = new ArrayList<>();
    private static long startMs = -1, durMs, amount;
    private static int tier;

    public static long tier2 = 1_000_000L, tier3 = 10_000_000L, tier4 = 100_000_000L;
    public static float volume = 1.0f;

    // ---------- trigger ----------

    public static void trigger(long amt) {
        amount = amt;
        tier = amt >= tier4 ? 4 : amt >= tier3 ? 3 : amt >= tier2 ? 2 : 1;
        pending.clear();
        startMs = System.currentTimeMillis();
        switch (tier) {
            case 1 -> {
                durMs = 2500;
                coinSounds(3, 110);
            }
            case 2 -> {
                durMs = 4500;
                cue(0, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 2);
                coinSounds(10, 90);
            }
            case 3 -> { // "Interstellar"
                durMs = 9000;
                cue(0, SoundEvents.END_PORTAL_SPAWN, 0.5f, 3);
                cue(1500, SoundEvents.ENDER_DRAGON_GROWL, 0.4f, 2);
                cue(4000, SoundEvents.WITHER_SPAWN, 0.5f, 2);
                cue(7000, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 3);
                cue(7500, SoundEvents.LIGHTNING_BOLT_THUNDER, 0.7f, 3);
            }
            default -> { // black hole
                durMs = 13000;
                cue(0, SoundEvents.END_PORTAL_SPAWN, 0.35f, 4);
                cue(1200, SoundEvents.ENDER_DRAGON_GROWL, 0.3f, 3);
                cue(3500, SoundEvents.WITHER_SPAWN, 0.4f, 3);
                cue(6000, SoundEvents.LIGHTNING_BOLT_THUNDER, 0.5f, 3);
                cue(8000, SoundEvents.ENDER_DRAGON_GROWL, 0.25f, 3);
                cue(9500, SoundEvents.WARDEN_SONIC_BOOM, 0.6f, 4);
                cue(11000, SoundEvents.ENDER_DRAGON_DEATH, 0.5f, 3);
                cue(12000, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.5f, 3);
                cue(12000, SoundEvents.LIGHTNING_BOLT_THUNDER, 0.6f, 3);
            }
        }
    }

    private static void cue(long at, SoundEvent s, float pitch, int layers) {
        pending.add(new Cue(at, s, pitch, layers));
    }

    private static void coinSounds(int n, int gap) {
        for (int i = 0; i < n; i++) {
            cue((long) i * gap, SoundEvents.EXPERIENCE_ORB_PICKUP, Math.min(2.0f, 0.8f + i * 0.12f), 1);
        }
    }

    private static void play(Cue c) {
        var mgr = Minecraft.getInstance().getSoundManager();
        for (int i = 0; i < c.layers; i++) {
            mgr.play(SimpleSoundInstance.forUI(c.sound, c.pitch, volume));
        }
    }

    // ---------- render (called every frame by the HUD) ----------

    public static void render(GuiGraphicsExtractor g, DeltaTracker dt) {
        if (startMs < 0) return;
        long el = System.currentTimeMillis() - startMs;
        pending.removeIf(c -> {
            if (el >= c.atMs) { play(c); return true; }
            return false;
        });
        if (el > durMs) { startMs = -1; return; }

        float t = el / (float) durMs;
        int w = g.guiWidth(), h = g.guiHeight();
        float endSpan = tier == 4 ? 0.07f : 0.2f;
        float fade = Math.max(0f, Math.min(1f, Math.min(t / 0.06f, (1f - t) / endSpan)));

        switch (tier) {
            case 1 -> {
                coins(g, w, h, el, 30, fade);
                bigText(g, w, h * 0.30f, 1.6f, fade, 255, 215, 0);
            }
            case 2 -> {
                float pulse = 0.5f + 0.5f * (float) Math.sin(el * 0.012);
                g.fill(0, 0, w, h, argb((int) (90 * fade * pulse), 255, 200, 40));
                coins(g, w, h, el, 90, fade);
                bigText(g, w, h * 0.30f, 2.4f, fade, 255, 240, 120);
            }
            case 3 -> renderInterstellar(g, w, h, el, t, fade);
            default -> renderBlackHole(g, w, h, el, t, fade);
        }
    }

    private static void renderInterstellar(GuiGraphicsExtractor g, int w, int h, long el, float t, float fade) {
        float cx = w / 2f, cy = h / 2f, base = Math.min(w, h);
        float R = base * 0.10f * (0.4f + 0.6f * ease(Math.min(1f, t * 3f)));

        g.fill(0, 0, w, h, argb((int) (170 * fade), 0, 0, 0));
        disc(g, cx, cy, R, el, fade, 7, true);          // back half of the disc
        fillCircle(g, cx, cy, R, argb((int) (255 * fade), 0, 0, 0), w, h);
        ellipse(g, cx, cy, R * 1.12f, R * 1.12f, 3, 0, TWO_PI, argb((int) (255 * fade), 255, 235, 200)); // photon ring
        ellipse(g, cx, cy, R * 1.30f, R * 1.30f, 2, 0, TWO_PI, argb((int) (120 * fade), 255, 190, 110)); // lensing halo
        disc(g, cx, cy, R, el, fade, 7, false);         // front half passes in front
        bigText(g, w, h * 0.80f, 2.6f, fade, 255, 220, 170);
    }

    private static void renderBlackHole(GuiGraphicsExtractor g, int w, int h, long el, float t, float fade) {
        float cx = w / 2f, cy = h / 2f, base = Math.min(w, h), diag = (float) Math.hypot(w, h);

        g.fill(0, 0, w, h, argb((int) (200 * fade), 0, 0, 8));

        // stars spiral inward
        float pull = (float) Math.pow(Math.min(1f, t * 1.25f), 2);
        for (int i = 0; i < 160; i++) {
            float r0 = (0.25f + rnd(i, 1) * 0.9f) * diag * 0.5f;
            float r = r0 * (1f - 0.95f * pull * (0.5f + 0.5f * rnd(i, 3)));
            float ang = rnd(i, 2) * TWO_PI + el * 0.0008f * (1f + 300f / (r + 30f));
            int x = (int) (cx + Math.cos(ang) * r), y = (int) (cy + Math.sin(ang) * r * 0.8f);
            g.fill(x, y, x + 3, y + 3, argb((int) (230 * fade), 200, 220, 255));
        }

        float R = base * 0.08f + base * 0.07f * ease(Math.min(1f, t / 0.6f));
        if (t > 0.7f) {
            float k = (t - 0.7f) / 0.3f;
            R = lerp(base * 0.15f, diag, k * k);   // swallows the screen
        }

        disc(g, cx, cy, R, el, fade, 10, true);
        fillCircle(g, cx, cy, R, argb((int) (255 * fade), 0, 0, 0), w, h);
        ellipse(g, cx, cy, R * 1.10f, R * 1.10f, 3, 0, TWO_PI, argb((int) (255 * fade), 255, 240, 220));
        disc(g, cx, cy, R, el, fade, 10, false);

        // white flash after it swallows everything
        if (t > 0.88f) {
            float f = t < 0.93f ? (t - 0.88f) / 0.05f : (1f - t) / 0.07f;
            f = Math.max(0f, Math.min(1f, f));
            g.fill(0, 0, w, h, argb((int) (255 * f), 255, 255, 255));
        }
        if (t < 0.85f) bigText(g, w, h * 0.85f, 3.0f, fade, 255, 120, 60);
    }

    // ---------- drawing helpers ----------

    private static final float TWO_PI = (float) (Math.PI * 2);

    /** Accretion disc: thin flat ellipses. back=true draws the upper half, false the lower (front) half. */
    private static void disc(GuiGraphicsExtractor g, float cx, float cy, float R, long el, float fade, int rings, boolean back) {
        float a0 = back ? (float) Math.PI : 0f, a1 = back ? TWO_PI : (float) Math.PI;
        for (int k = 0; k < rings; k++) {
            float rx = R * (1.5f + k * 0.28f), ry = R * (0.10f + k * 0.035f);
            float flicker = 0.6f + 0.4f * (float) Math.sin(el * 0.005 + k * 1.3);
            float heat = 1f - k / (float) rings;
            int a = (int) (230 * fade * heat * flicker);
            ellipse(g, cx, cy, rx, ry, 2, a0, a1, argb(a, 255, (int) (140 + 110 * heat), (int) (40 + 150 * heat * heat)));
        }
    }

    private static void ellipse(GuiGraphicsExtractor g, float cx, float cy, float rx, float ry, int th, float a0, float a1, int color) {
        int steps = Math.max(120, Math.min(900, (int) (Math.max(rx, ry) * 2.2f)));
        for (int i = 0; i <= steps; i++) {
            float a = a0 + (a1 - a0) * i / steps;
            int x = (int) (cx + Math.cos(a) * rx), y = (int) (cy + Math.sin(a) * ry);
            g.fill(x, y, x + th, y + th, color);
        }
    }

    private static void fillCircle(GuiGraphicsExtractor g, float cx, float cy, float r, int color, int w, int h) {
        int y0 = Math.max(0, (int) (cy - r)), y1 = Math.min(h, (int) (cy + r));
        for (int y = y0; y < y1; y++) {
            float dy = y - cy;
            float half = (float) Math.sqrt(Math.max(0f, r * r - dy * dy));
            int xa = Math.max(0, (int) (cx - half)), xb = Math.min(w, (int) (cx + half));
            if (xb > xa) g.fill(xa, y, xb, y + 1, color);
        }
    }

    private static void coins(GuiGraphicsExtractor g, int w, int h, long el, int n, float fade) {
        int a = (int) (255 * fade);
        for (int i = 0; i < n; i++) {
            int x = (int) (rnd(i, 1) * w);
            float speed = 0.12f + rnd(i, 2) * 0.25f;
            int y = (int) (((el * speed) + rnd(i, 3) * h) % (h + 20)) - 10;
            g.fill(x, y, x + 6, y + 6, argb(a, 255, 200, 40));
            g.fill(x + 1, y + 1, x + 4, y + 4, argb(a, 255, 240, 140));
        }
    }

    /** If this method fails to compile on a different Minecraft build, it is the only text call. */
    private static void bigText(GuiGraphicsExtractor g, int w, float y, float scale, float fade, int r, int gr, int b) {
        var font = Minecraft.getInstance().font;
        String s = "+$" + String.format("%,d", amount);
        g.pose().pushMatrix();
        g.pose().translate(w / 2f, y);
        g.pose().scale(scale, scale);
        g.text(font, s, -font.width(s) / 2, 0, argb((int) (255 * fade), r, gr, b));
        g.pose().popMatrix();
    }

    private static int argb(int a, int r, int g, int b) {
        a = Math.max(0, Math.min(255, a));
        return (a << 24) | ((r & 255) << 16) | ((g & 255) << 8) | (b & 255);
    }

    private static float ease(float x) { return x * x * (3f - 2f * x); }
    private static float lerp(float a, float b, float k) { return a + (b - a) * k; }

    private static float rnd(int i, int salt) {
        double x = Math.sin(i * 12.9898 + salt * 78.233) * 43758.5453;
        return (float) (x - Math.floor(x));
    }
}
