package org.nsider.chatgames.utils.messages;

import me.clip.placeholderapi.PlaceholderAPI;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.nsider.chatgames.ChatGames;
import org.nsider.chatgames.games.round.Round;

import org.nsider.inventorymanager.extras.Nonnull;
import org.nsider.inventorymanager.extras.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A message from messages.yml, ready to send: placeholders, PlaceholderAPI,
 * colours, {@code <center>} and interactive text are handled in one place.
 *
 * <pre>
 *   Msg.of(lines).with("%winner_1%", name).with("%time_1%", "2.31").send(player);
 * </pre>
 *
 * Placeholders are replaced literally (no regex), so values containing "$" or
 * "\" are safe. A Msg is built once and can be sent to many players.
 */
public final class Msg {

    private static final String CENTER = "<center>";

    private final List<String> lines;
    private final Map<String, String> replacements = new LinkedHashMap<>();
    /** Interactive texts by the placeholder they replace; several for one placeholder are shown side by side. */
    private final Map<String, List<Round.ComponentSpec>> components = new LinkedHashMap<>();
    private String separator = " ";

    private Msg(List<String> lines) {
        this.lines = lines;
    }

    @Nonnull
    public static Msg of(@Nullable List<String> lines) {
        return new Msg(lines == null ? Collections.<String>emptyList() : new ArrayList<>(lines));
    }

    @Nonnull
    public static Msg of(@Nullable String line) {
        return new Msg(line == null || line.isEmpty() ? Collections.<String>emptyList() : Collections.singletonList(line));
    }

    @Nonnull
    public Msg with(@Nonnull String placeholder, @Nullable Object value) {
        replacements.put(placeholder, value == null ? "" : String.valueOf(value));
        return this;
    }

    @Nonnull
    public Msg with(@Nonnull Map<String, String> values) {
        replacements.putAll(values);
        return this;
    }

    /** Replaces the spec's placeholder with clickable/hoverable text. */
    @Nonnull
    public Msg component(@Nullable Round.ComponentSpec spec) {
        components.clear();
        if (spec != null) components.computeIfAbsent(spec.getPlaceholder(), k -> new ArrayList<>()).add(spec);
        return this;
    }

    /**
     * Replaces each spec's placeholder with its interactive text. Specs that share a placeholder
     * are shown one after another, with {@code separator} between them (Gift Drop's gifts).
     */
    @Nonnull
    public Msg components(@Nonnull List<Round.ComponentSpec> specs, @Nullable String separator) {
        components.clear();
        for (Round.ComponentSpec spec : specs) {
            components.computeIfAbsent(spec.getPlaceholder(), k -> new ArrayList<>()).add(spec);
        }
        this.separator = separator == null ? " " : separator;
        return this;
    }

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    /**
     * @return the lines with placeholders and colours applied, for the console or logs
     */
    @Nonnull
    public List<String> render(@Nullable CommandSender viewer) {
        List<String> rendered = new ArrayList<>();
        for (String line : lines) {
            rendered.add(MessageUtils.color(papi(prepare(line), viewer)));
        }
        return rendered;
    }

    public void send(@Nonnull CommandSender viewer) {
        for (String line : lines) {
            String text = prepare(line);
            if (viewer instanceof Player && hasComponent(text)) {
                sendWithComponents((Player) viewer, papi(text, viewer));
            } else {
                // Applies PlaceholderAPI, colours and <center> itself
                MessageUtils.sendMessage(viewer, text);
            }
        }
    }

    private String prepare(String line) {
        String text = line;
        for (Map.Entry<String, String> entry : replacements.entrySet()) {
            text = text.replace(entry.getKey(), entry.getValue());
        }
        return text;
    }

    private static String papi(String text, CommandSender viewer) {
        if (viewer instanceof Player && ChatGames.getPlugin(ChatGames.class).isPlaceHolderAPIEnabled()) {
            return PlaceholderAPI.setPlaceholders((Player) viewer, text);
        }
        return text;
    }

    private boolean hasComponent(String text) {
        for (String placeholder : components.keySet()) {
            if (text.contains(placeholder)) return true;
        }
        return false;
    }

    private void sendWithComponents(Player player, String text) {
        boolean centered = text.contains(CENTER);
        text = text.replace(CENTER, "");

        List<BaseComponent> parts = new ArrayList<>();
        StringBuilder visible = new StringBuilder();
        String rest = text;
        while (true) {
            String next = null;
            int at = -1;
            for (String placeholder : components.keySet()) {
                int index = rest.indexOf(placeholder);
                if (index >= 0 && (at < 0 || index < at)) {
                    at = index;
                    next = placeholder;
                }
            }
            if (next == null) break;
            String before = MessageUtils.color(rest.substring(0, at));
            visible.append(before);
            if (!before.isEmpty()) Collections.addAll(parts, TextComponent.fromLegacyText(before));
            List<Round.ComponentSpec> specs = components.get(next);
            for (int i = 0; i < specs.size(); i++) {
                if (i > 0 && !separator.isEmpty()) {
                    String gap = MessageUtils.color(separator);
                    visible.append(gap);
                    Collections.addAll(parts, TextComponent.fromLegacyText(gap));
                }
                parts.add(interactive(player, specs.get(i)));
                visible.append(MessageUtils.color(specs.get(i).getText()));
            }
            rest = rest.substring(at + next.length());
        }
        String after = MessageUtils.color(rest);
        visible.append(after);
        if (!after.isEmpty()) Collections.addAll(parts, TextComponent.fromLegacyText(after));

        if (centered) {
            String padding = CenteredMessageUtils.padding(visible.toString());
            if (!padding.isEmpty()) parts.add(0, new TextComponent(padding));
        }
        player.spigot().sendMessage(parts.toArray(new BaseComponent[0]));
    }

    private TextComponent interactive(Player player, Round.ComponentSpec spec) {
        TextComponent interactive = new TextComponent(TextComponent.fromLegacyText(MessageUtils.color(papi(prepare(spec.getText()), player))));
        String hover = papi(prepare(spec.getHoverText()), player);
        if (!hover.isEmpty()) {
            interactive.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    new ComponentBuilder(MessageUtils.color(hover)).create()));
        }
        if (spec.getClickCommand() != null) {
            interactive.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, spec.getClickCommand()));
        }
        return interactive;
    }
}
