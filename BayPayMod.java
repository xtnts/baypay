package dev.baypay;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class BayPayMod implements ClientModInitializer {

    // Default patterns guess at the payment line. Use /baypay last to see the real line
    // and /baypay pattern <regex> to fix it. Group "amt" = number, group "suf" = k/m/b/t.
    private static final String DEFAULT_PATTERNS =
        "(?i)\\byou (?:have )?(?:received|got)\\s+\\$?(?<amt>[\\d,]+(?:\\.\\d+)?)\\s*(?<suf>[kmbt])?\\b"
        + ";;"
        + "(?i)\\b(?:paid|sent|gave) you\\s+\\$?(?<amt>[\\d,]+(?:\\.\\d+)?)\\s*(?<suf>[kmbt])?\\b";

    private static final Map<String, Long> SUFFIX = Map.of(
        "k", 1_000L, "m", 1_000_000L, "b", 1_000_000_000L, "t", 1_000_000_000_000L);

    private static final Deque<String> recent = new ArrayDeque<>();
    private static final List<Pattern> patterns = new ArrayList<>();
    private static String patternsRaw = DEFAULT_PATTERNS;
    private static boolean listenPlayerChat = false; // false = ignore other players' chat (anti-spoof)

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("baypay.properties");
    }

    private static void loadConfig() {
        Properties p = new Properties();
        if (Files.exists(configPath())) {
            try (Reader r = Files.newBufferedReader(configPath())) {
                p.load(r);
            } catch (IOException ignored) {}
        }
        patternsRaw = p.getProperty("patterns", DEFAULT_PATTERNS);
        listenPlayerChat = Boolean.parseBoolean(p.getProperty("listenPlayerChat", "false"));
        PayEffects.tier2 = Long.parseLong(p.getProperty("tier2", "1000000"));
        PayEffects.tier3 = Long.parseLong(p.getProperty("tier3", "10000000"));
        PayEffects.tier4 = Long.parseLong(p.getProperty("tier4", "100000000"));
        PayEffects.volume = Float.parseFloat(p.getProperty("volume", "1.0"));
        compile();
        saveConfig();
    }

    private static void saveConfig() {
        Properties p = new Properties();
        p.setProperty("patterns", patternsRaw);
        p.setProperty("listenPlayerChat", String.valueOf(listenPlayerChat));
        p.setProperty("tier2", String.valueOf(PayEffects.tier2));
        p.setProperty("tier3", String.valueOf(PayEffects.tier3));
        p.setProperty("tier4", String.valueOf(PayEffects.tier4));
        p.setProperty("volume", String.valueOf(PayEffects.volume));
        try (Writer w = Files.newBufferedWriter(configPath())) {
            p.store(w, "Bay Pay Effects. patterns are regexes separated by ;; with named groups amt and suf");
        } catch (IOException ignored) {}
    }

    private static void compile() {
        patterns.clear();
        for (String s : patternsRaw.split(";;")) {
            if (!s.isBlank()) patterns.add(Pattern.compile(s.trim()));
        }
    }

    private static void handle(String text) {
        recent.addFirst(text);
        while (recent.size() > 12) recent.removeLast();
        for (Pattern pat : patterns) {
            Matcher m = pat.matcher(text);
            if (m.find()) {
                long amt = parseAmount(m);
                if (amt > 0) {
                    PayEffects.trigger(amt);
                    return;
                }
            }
        }
    }

    private static long parseAmount(Matcher m) {
        try {
            String num;
            try { num = m.group("amt"); } catch (IllegalArgumentException e) { num = m.group(1); }
            double v = Double.parseDouble(num.replace(",", ""));
            String suf = null;
            try { suf = m.group("suf"); } catch (IllegalArgumentException ignored) {}
            if (suf != null) v *= SUFFIX.getOrDefault(suf.toLowerCase(), 1L);
            return (long) v;
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public void onInitializeClient() {
        loadConfig();

        // Server plugin messages arrive as "game" messages.
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> handle(message.getString()));

        // Player chat is ignored by default so nobody can fake a payment by typing it.
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, ts) -> {
            if (listenPlayerChat) handle(message.getString());
        });

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("baypay", "effects"), PayEffects::render);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) ->
            dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal("baypay")
                .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("test")
                    .then(RequiredArgumentBuilder.<FabricClientCommandSource, Long>argument("amount", LongArgumentType.longArg(1))
                        .executes(c -> {
                            PayEffects.trigger(LongArgumentType.getLong(c, "amount"));
                            return 1;
                        })))
                .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("last")
                    .executes(c -> {
                        c.getSource().sendFeedback(Component.literal("Last messages seen (newest first):"));
                        for (String s : recent) c.getSource().sendFeedback(Component.literal("> " + s));
                        return 1;
                    }))
                .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("pattern")
                    .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("regex", StringArgumentType.greedyString())
                        .executes(c -> {
                            patternsRaw = StringArgumentType.getString(c, "regex");
                            try {
                                compile();
                                saveConfig();
                                c.getSource().sendFeedback(Component.literal("Pattern saved."));
                            } catch (Exception e) {
                                c.getSource().sendFeedback(Component.literal("Bad regex: " + e.getMessage()));
                            }
                            return 1;
                        })))));
    }
}
